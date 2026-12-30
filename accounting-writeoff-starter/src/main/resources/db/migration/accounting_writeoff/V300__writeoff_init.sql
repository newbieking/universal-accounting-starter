-- Pack 2: De-businessed Bills, Multi-Pocket Source Accounts, Append-Only Writeoff Allocations & Zero-Drift Views

CREATE TABLE acc_bill (
    id               BIGSERIAL    PRIMARY KEY,
    tenant_id        VARCHAR(64)  NOT NULL,
    bill_no          VARCHAR(64)  NOT NULL,
    party_id         VARCHAR(64)  NOT NULL,
    biz_type         VARCHAR(48)  NOT NULL,
    biz_order_no     VARCHAR(64)  NULL,
    unique_biz_key   VARCHAR(128) NULL,
    entry_type       VARCHAR(8)   NOT NULL CHECK (entry_type IN ('BLUE', 'RED')),
    original_bill_id BIGINT       NULL REFERENCES acc_bill(id),
    currency         CHAR(3)      NOT NULL DEFAULT 'CNY',
    subtotal_minor   BIGINT       NOT NULL CHECK (subtotal_minor >= 0),
    discount_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (discount_minor >= 0),
    total_minor      BIGINT       NOT NULL CHECK (total_minor >= 0),
    settled_minor    BIGINT       NOT NULL DEFAULT 0 CHECK (settled_minor >= 0),
    refunded_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0),
    status           VARCHAR(20)  NOT NULL DEFAULT 'OPEN'
                     CHECK (status IN ('DRAFT','OPEN','PARTIAL','PAID','PARTIAL_REFUND','REFUNDED','VOID')),
    discount_label   VARCHAR(64)  NULL,
    period_start     DATE         NULL,
    period_end       DATE         NULL,
    memo             VARCHAR(255) NULL,
    biz_meta         JSONB        NOT NULL DEFAULT '{}'::jsonb,
    biz_date         DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    paid_at          TIMESTAMPTZ  NULL,

    CONSTRAINT uk_acc_bill_no       UNIQUE (tenant_id, bill_no),
    CONSTRAINT ck_acc_bill_total    CHECK (total_minor = subtotal_minor - discount_minor),
    CONSTRAINT ck_acc_bill_settled  CHECK (settled_minor <= total_minor),
    CONSTRAINT ck_acc_bill_refunded CHECK (refunded_minor <= total_minor),
    CONSTRAINT ck_acc_bill_red_ref  CHECK (
        (entry_type = 'BLUE' AND original_bill_id IS NULL)
     OR (entry_type = 'RED'  AND original_bill_id IS NOT NULL)
    )
);
CREATE UNIQUE INDEX uk_acc_bill_biz_key
    ON acc_bill (tenant_id, biz_type, unique_biz_key)
    WHERE unique_biz_key IS NOT NULL AND entry_type = 'BLUE' AND status <> 'VOID';
CREATE INDEX idx_acc_bill_party    ON acc_bill (tenant_id, party_id, id DESC);
CREATE INDEX idx_acc_bill_original ON acc_bill (original_bill_id) WHERE original_bill_id IS NOT NULL;
CREATE INDEX idx_acc_bill_biz_date ON acc_bill (tenant_id, biz_date);
CREATE INDEX idx_acc_bill_updated  ON acc_bill (tenant_id, updated_at) WHERE entry_type = 'BLUE';

CREATE TABLE acc_bill_line (
    id               BIGSERIAL    PRIMARY KEY,
    bill_id          BIGINT       NOT NULL REFERENCES acc_bill(id),
    line_no          INT          NOT NULL,
    original_line_id BIGINT       NULL REFERENCES acc_bill_line(id),
    item_type        VARCHAR(32)  NOT NULL,
    item_code        VARCHAR(64)  NOT NULL,
    item_name        VARCHAR(128) NOT NULL,
    quantity         INT          NOT NULL DEFAULT 1 CHECK (quantity > 0),
    unit_price_minor BIGINT       NOT NULL,
    amount_minor     BIGINT       NOT NULL,
    discount_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (discount_minor >= 0),
    net_minor        BIGINT       NOT NULL,
    refunded_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0),
    biz_meta         JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_bill_line_no UNIQUE (bill_id, line_no),
    CONSTRAINT ck_acc_line_net     CHECK (net_minor = amount_minor - discount_minor),
    CONSTRAINT ck_acc_line_refund  CHECK (net_minor < 0 OR refunded_minor <= net_minor)
);
CREATE INDEX idx_acc_bill_line_bill ON acc_bill_line (bill_id, line_no);

CREATE TABLE acc_source_account (
    id              BIGSERIAL   PRIMARY KEY,
    tenant_id       VARCHAR(64) NOT NULL,
    party_id        VARCHAR(64) NOT NULL,
    account_type    VARCHAR(32) NOT NULL,
    currency        CHAR(3)     NOT NULL DEFAULT 'CNY',
    available_minor BIGINT      NOT NULL DEFAULT 0 CHECK (available_minor >= 0),
    frozen_minor    BIGINT      NOT NULL DEFAULT 0 CHECK (frozen_minor >= 0),
    withdrawable    BOOLEAN     NOT NULL,
    version         INT         NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_source_account UNIQUE (tenant_id, party_id, account_type, currency),
    CONSTRAINT ck_acc_bonus_no_cash  CHECK (account_type <> 'BONUS' OR withdrawable = false)
);
CREATE INDEX idx_acc_source_updated ON acc_source_account (tenant_id, updated_at);

CREATE TABLE acc_account_transaction (
    id                  BIGSERIAL    PRIMARY KEY,
    tenant_id           VARCHAR(64)  NOT NULL,
    account_id          BIGINT       NOT NULL REFERENCES acc_source_account(id),
    party_id            VARCHAR(64)  NOT NULL,
    account_type        VARCHAR(32)  NOT NULL,
    currency            CHAR(3)      NOT NULL DEFAULT 'CNY',
    direction           VARCHAR(8)   NOT NULL CHECK (direction IN ('CREDIT', 'DEBIT')),
    amount_minor        BIGINT       NOT NULL CHECK (amount_minor > 0),
    balance_after_minor BIGINT       NOT NULL CHECK (balance_after_minor >= 0),
    ref_type            VARCHAR(32)  NOT NULL,
    ref_id              VARCHAR(64)  NOT NULL,
    memo                VARCHAR(255) NULL,
    biz_date            DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_acc_acctx_account  ON acc_account_transaction (account_id, id DESC);
CREATE INDEX idx_acc_acctx_biz_date ON acc_account_transaction (tenant_id, biz_date);
CREATE TRIGGER trg_acc_acctx_append_only
    BEFORE UPDATE OR DELETE ON acc_account_transaction
    FOR EACH ROW EXECUTE FUNCTION fn_acc_append_only_guard();

CREATE TABLE acc_writeoff_allocation (
    id           BIGSERIAL    PRIMARY KEY,
    tenant_id    VARCHAR(64)  NOT NULL,
    bill_id      BIGINT       NOT NULL REFERENCES acc_bill(id),
    red_bill_id  BIGINT       NULL REFERENCES acc_bill(id),
    source_type  VARCHAR(20)  NOT NULL CHECK (source_type IN ('PAYMENT', 'ACCOUNT', 'COUPON')),
    source_id    BIGINT       NULL,
    source_label VARCHAR(64)  NOT NULL,
    direction    VARCHAR(10)  NOT NULL CHECK (direction IN ('APPLY', 'REVERSAL')),
    currency     CHAR(3)      NOT NULL DEFAULT 'CNY',
    amount_minor BIGINT       NOT NULL CHECK (amount_minor > 0),
    memo         VARCHAR(255) NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_acc_wa_bill ON acc_writeoff_allocation (bill_id, id);
CREATE TRIGGER trg_acc_wa_append_only
    BEFORE UPDATE OR DELETE ON acc_writeoff_allocation
    FOR EACH ROW EXECUTE FUNCTION fn_acc_append_only_guard();

CREATE VIEW v_acc_bill_projection_check AS
SELECT b.tenant_id, b.id AS bill_id, b.bill_no,
       b.settled_minor AS actual_settled,
       COALESCE(a.expected_settled, 0) AS expected_settled
  FROM acc_bill b
  LEFT JOIN (
      SELECT bill_id,
             SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) AS expected_settled
        FROM acc_writeoff_allocation
       WHERE source_type IN ('PAYMENT', 'ACCOUNT')
       GROUP BY bill_id
  ) a ON a.bill_id = b.id
 WHERE b.entry_type = 'BLUE'
   AND b.settled_minor <> COALESCE(a.expected_settled, 0);

CREATE VIEW v_acc_account_projection_check AS
SELECT s.tenant_id, s.id AS account_id, s.account_type, s.currency,
       s.available_minor AS actual_balance,
       COALESCE(t.expected_balance, 0) AS expected_balance
  FROM acc_source_account s
  LEFT JOIN (
      SELECT account_id,
             SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE -amount_minor END) AS expected_balance
        FROM acc_account_transaction
       GROUP BY account_id
  ) t ON t.account_id = s.id
 WHERE s.available_minor <> COALESCE(t.expected_balance, 0);

CREATE VIEW v_acc_t1_finance_summary AS
SELECT tenant_id,
       biz_date,
       currency,
       'PAYMENT_NET' AS accounting_item,
       channel AS dimension,
       SUM(CASE WHEN txn_type = 'PAY' THEN amount_minor ELSE -amount_minor END) AS net_minor
  FROM acc_payment_receipt
 WHERE status = 'SUCCESS'
 GROUP BY 1, 2, 3, 4, 5
UNION ALL
SELECT tenant_id,
       biz_date,
       currency,
       'ACCOUNT_NET' AS accounting_item,
       account_type AS dimension,
       SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE -amount_minor END) AS net_minor
  FROM acc_account_transaction
 GROUP BY 1, 2, 3, 4, 5
UNION ALL
SELECT tenant_id,
       biz_date,
       currency,
       'BILL_NET_REVENUE' AS accounting_item,
       biz_type AS dimension,
       SUM(CASE WHEN entry_type = 'BLUE' THEN total_minor ELSE -total_minor END) AS net_minor
  FROM acc_bill
 WHERE status <> 'VOID'
 GROUP BY 1, 2, 3, 4, 5;
