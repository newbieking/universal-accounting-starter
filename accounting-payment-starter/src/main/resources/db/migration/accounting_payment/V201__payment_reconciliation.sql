-- Pack 1 Incremental Migration: External Payment Channel Reconciliation

CREATE TABLE acc_reconciliation_batch (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         VARCHAR(64)  NOT NULL,
    channel           VARCHAR(32)  NOT NULL,
    biz_date          DATE         NOT NULL,
    currency          CHAR(3)      NOT NULL DEFAULT 'CNY',
    status            VARCHAR(16)  NOT NULL CHECK (status IN ('BALANCED', 'DISCREPANCY')),
    local_count       INT          NOT NULL DEFAULT 0,
    channel_count     INT          NOT NULL DEFAULT 0,
    local_net_minor   BIGINT       NOT NULL DEFAULT 0,
    channel_net_minor BIGINT       NOT NULL DEFAULT 0,
    diff_count        INT          NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_recon_batch UNIQUE (tenant_id, channel, biz_date)
);
CREATE INDEX idx_acc_recon_batch_date ON acc_reconciliation_batch (tenant_id, biz_date DESC);

CREATE TABLE acc_reconciliation_diff (
    id                   BIGSERIAL    PRIMARY KEY,
    batch_id             BIGINT       NOT NULL REFERENCES acc_reconciliation_batch(id),
    tenant_id            VARCHAR(64)  NOT NULL,
    channel              VARCHAR(32)  NOT NULL,
    channel_txn_id       VARCHAR(128) NULL,
    receipt_id           BIGINT       NULL REFERENCES acc_payment_receipt(id),
    diff_type            VARCHAR(24)  NOT NULL
                         CHECK (diff_type IN ('MISSING_LOCAL', 'MISSING_CHANNEL', 'AMOUNT_MISMATCH', 'STATUS_MISMATCH')),
    local_amount_minor   BIGINT       NULL,
    channel_amount_minor BIGINT       NULL,
    resolution_status    VARCHAR(16)  NOT NULL DEFAULT 'OPEN'
                         CHECK (resolution_status IN ('OPEN', 'RESOLVED', 'IGNORED')),
    resolution_note      VARCHAR(255) NULL,
    resolved_by          VARCHAR(64)  NULL,
    resolved_at          TIMESTAMPTZ  NULL,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_acc_recon_diff_batch ON acc_reconciliation_diff (batch_id, resolution_status);
