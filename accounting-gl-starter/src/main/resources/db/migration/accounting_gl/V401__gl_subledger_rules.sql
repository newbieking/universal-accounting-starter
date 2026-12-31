-- Pack 3 Incremental Migration: Auxiliary Subledger Keys, Configurable Posting Rules, Trial Balance & Subledger Tie-Out

ALTER TABLE acc_gl_entry ADD COLUMN IF NOT EXISTS party_id VARCHAR(64) NULL;
ALTER TABLE acc_gl_entry ADD COLUMN IF NOT EXISTS bill_id  BIGINT      NULL;
CREATE INDEX IF NOT EXISTS idx_acc_gl_entry_bill ON acc_gl_entry (tenant_id, bill_id) WHERE bill_id IS NOT NULL;

CREATE TABLE acc_posting_rule (
    tenant_id   VARCHAR(64)  NOT NULL,
    rule_key    VARCHAR(64)  NOT NULL,
    description VARCHAR(255) NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, rule_key)
);

CREATE TABLE acc_posting_rule_line (
    tenant_id     VARCHAR(64) NOT NULL,
    rule_key      VARCHAR(64) NOT NULL,
    line_no       INT         NOT NULL,
    side          VARCHAR(8)  NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    account_code  VARCHAR(32) NOT NULL,
    amount_source VARCHAR(16) NOT NULL CHECK (amount_source IN ('GROSS', 'NET', 'TAX', 'DISCOUNT')),
    PRIMARY KEY (tenant_id, rule_key, line_no),
    CONSTRAINT fk_acc_prl_rule FOREIGN KEY (tenant_id, rule_key)
        REFERENCES acc_posting_rule (tenant_id, rule_key) ON DELETE CASCADE,
    CONSTRAINT fk_acc_prl_account FOREIGN KEY (tenant_id, account_code)
        REFERENCES acc_gl_account (tenant_id, account_code)
);

CREATE OR REPLACE VIEW v_acc_gl_trial_balance AS
SELECT e.tenant_id,
       e.account_code,
       a.account_name,
       a.category,
       a.normal_side,
       e.currency,
       SUM(CASE WHEN e.side = 'DEBIT'  THEN e.amount_minor ELSE 0 END) AS debit_total_minor,
       SUM(CASE WHEN e.side = 'CREDIT' THEN e.amount_minor ELSE 0 END) AS credit_total_minor,
       SUM(CASE WHEN a.normal_side = 'DEBIT'
                THEN CASE WHEN e.side = 'DEBIT' THEN e.amount_minor ELSE -e.amount_minor END
                ELSE CASE WHEN e.side = 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END
           END) AS balance_minor
  FROM acc_gl_entry e
  JOIN acc_gl_account a ON a.tenant_id = e.tenant_id AND a.account_code = e.account_code
 GROUP BY e.tenant_id, e.account_code, a.account_name, a.category, a.normal_side, e.currency;

-- Create GL-to-Subledger tie-out view when Pack 2 (acc_bill) is present in the same database
DO $$
BEGIN
    IF to_regclass('acc_bill') IS NOT NULL THEN
        EXECUTE $view$
            CREATE OR REPLACE VIEW v_acc_gl_subledger_check AS
            SELECT COALESCE(g.tenant_id, s.tenant_id) AS tenant_id,
                   COALESCE(g.currency, s.currency)   AS currency,
                   COALESCE(g.gl_ar_minor, 0)         AS gl_ar_minor,
                   COALESCE(s.subledger_open_minor, 0) AS subledger_open_minor,
                   COALESCE(g.gl_ar_minor, 0) - COALESCE(s.subledger_open_minor, 0) AS difference_minor
              FROM (
                  SELECT tenant_id, currency, SUM(balance_minor) AS gl_ar_minor
                    FROM v_acc_gl_trial_balance
                   WHERE account_code = '1122'
                   GROUP BY tenant_id, currency
              ) g
              FULL JOIN (
                  SELECT tenant_id, currency,
                         SUM(total_minor - settled_minor - refunded_minor) AS subledger_open_minor
                    FROM acc_bill
                   WHERE entry_type = 'BLUE' AND status <> 'VOID'
                   GROUP BY tenant_id, currency
              ) s ON s.tenant_id = g.tenant_id AND s.currency = g.currency
        $view$;
    END IF;
END $$;
