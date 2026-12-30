-- Pack 3: General Ledger (Chart of Accounts, Double-Entry Vouchers, Append-Only Entries, Period Close)

CREATE TABLE acc_gl_account (
    id           BIGSERIAL   PRIMARY KEY,
    tenant_id    VARCHAR(64) NOT NULL,
    account_code VARCHAR(32) NOT NULL,
    account_name VARCHAR(128) NOT NULL,
    category     VARCHAR(16) NOT NULL CHECK (category IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_side  VARCHAR(8)  NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    is_control   BOOLEAN     NOT NULL DEFAULT false, -- 统驭科目保护：禁止手工凭证直接记账
    active       BOOLEAN     NOT NULL DEFAULT true,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_gl_account UNIQUE (tenant_id, account_code)
);

CREATE TABLE acc_period_close (
    tenant_id  VARCHAR(64) NOT NULL,
    period_ym  CHAR(7)     NOT NULL, -- YYYY-MM
    status     VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    closed_by  VARCHAR(64) NULL,
    closed_at  TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, period_ym)
);

CREATE TABLE acc_gl_voucher (
    id                  BIGSERIAL    PRIMARY KEY,
    tenant_id           VARCHAR(64)  NOT NULL,
    voucher_no          VARCHAR(64)  NOT NULL,
    biz_date            DATE         NOT NULL,
    period_ym           CHAR(7)      NOT NULL,
    currency            CHAR(3)      NOT NULL DEFAULT 'CNY',
    source_type         VARCHAR(16)  NOT NULL CHECK (source_type IN ('AUTO', 'MANUAL', 'REVERSAL')),
    source_event_id     VARCHAR(64)  NULL,
    reversed_voucher_id BIGINT       NULL REFERENCES acc_gl_voucher(id),
    total_debit_minor   BIGINT       NOT NULL CHECK (total_debit_minor > 0),
    total_credit_minor  BIGINT       NOT NULL CHECK (total_credit_minor > 0),
    memo                VARCHAR(255) NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_gl_voucher_no    UNIQUE (tenant_id, voucher_no),
    CONSTRAINT uk_acc_gl_voucher_event UNIQUE (tenant_id, source_event_id),
    CONSTRAINT ck_acc_gl_balanced      CHECK (total_debit_minor = total_credit_minor)
);
CREATE INDEX idx_acc_gl_voucher_period ON acc_gl_voucher (tenant_id, period_ym, id DESC);

CREATE TABLE acc_gl_entry (
    id           BIGSERIAL    PRIMARY KEY,
    tenant_id    VARCHAR(64)  NOT NULL,
    voucher_id   BIGINT       NOT NULL REFERENCES acc_gl_voucher(id),
    line_no      INT          NOT NULL,
    account_code VARCHAR(32)  NOT NULL,
    side         VARCHAR(8)   NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    currency     CHAR(3)      NOT NULL DEFAULT 'CNY',
    amount_minor BIGINT       NOT NULL CHECK (amount_minor > 0),
    summary      VARCHAR(255) NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_gl_entry_line    UNIQUE (voucher_id, line_no),
    CONSTRAINT fk_acc_gl_entry_account FOREIGN KEY (tenant_id, account_code)
        REFERENCES acc_gl_account (tenant_id, account_code)
);
CREATE INDEX idx_acc_gl_entry_acct ON acc_gl_entry (tenant_id, account_code, id DESC);
CREATE TRIGGER trg_acc_gl_entry_append_only
    BEFORE UPDATE OR DELETE ON acc_gl_entry
    FOR EACH ROW EXECUTE FUNCTION fn_acc_append_only_guard();
