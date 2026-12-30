-- Pack 1: External Payment Receipts (De-businessed, Multi-Tenant, Multi-Currency)

CREATE TABLE acc_payment_receipt (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         VARCHAR(64)  NOT NULL,
    receipt_no        VARCHAR(64)  NOT NULL,
    party_id          VARCHAR(64)  NOT NULL,
    biz_type          VARCHAR(48)  NOT NULL,
    biz_order_no      VARCHAR(64)  NULL,
    channel           VARCHAR(32)  NOT NULL,
    channel_txn_id    VARCHAR(128) NULL,
    txn_type          VARCHAR(12)  NOT NULL CHECK (txn_type IN ('PAY', 'REFUND')),
    origin_receipt_id BIGINT       NULL REFERENCES acc_payment_receipt(id),
    currency          CHAR(3)      NOT NULL DEFAULT 'CNY',
    amount_minor      BIGINT       NOT NULL CHECK (amount_minor > 0),
    settled_minor     BIGINT       NOT NULL DEFAULT 0 CHECK (settled_minor >= 0),
    refunded_minor    BIGINT       NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0),
    status            VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS'
                      CHECK (status IN ('INIT', 'SUCCESS', 'FAILED')),
    memo              VARCHAR(255) NULL,
    biz_meta          JSONB        NOT NULL DEFAULT '{}'::jsonb,
    biz_date          DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_receipt_no      UNIQUE (tenant_id, receipt_no),
    CONSTRAINT uk_acc_receipt_ch_txn  UNIQUE (tenant_id, channel, channel_txn_id),
    CONSTRAINT ck_acc_receipt_settled CHECK (settled_minor <= amount_minor),
    CONSTRAINT ck_acc_receipt_refund  CHECK (refunded_minor <= amount_minor),
    CONSTRAINT ck_acc_receipt_origin  CHECK (
        (txn_type = 'PAY'    AND origin_receipt_id IS NULL)
     OR (txn_type = 'REFUND' AND origin_receipt_id IS NOT NULL)
    )
);
CREATE INDEX idx_acc_receipt_party    ON acc_payment_receipt (tenant_id, party_id, id DESC);
CREATE INDEX idx_acc_receipt_biz      ON acc_payment_receipt (tenant_id, biz_type, biz_order_no);
CREATE INDEX idx_acc_receipt_biz_date ON acc_payment_receipt (tenant_id, biz_date);
