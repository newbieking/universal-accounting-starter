-- Pack 2 Incremental Migration: Optional Tax-Exclusive Fields, Red Reservation, and Writeoff Record Header

ALTER TABLE acc_bill      ADD COLUMN IF NOT EXISTS tax_minor          BIGINT NOT NULL DEFAULT 0 CHECK (tax_minor >= 0);
ALTER TABLE acc_bill      ADD COLUMN IF NOT EXISTS red_reserved_minor BIGINT NOT NULL DEFAULT 0 CHECK (red_reserved_minor >= 0);
ALTER TABLE acc_bill_line ADD COLUMN IF NOT EXISTS tax_minor          BIGINT NOT NULL DEFAULT 0 CHECK (tax_minor >= 0);

CREATE TABLE acc_writeoff_record (
    id             BIGSERIAL    PRIMARY KEY,
    tenant_id      VARCHAR(64)  NOT NULL,
    writeoff_no    VARCHAR(64)  NOT NULL,
    source_mode    VARCHAR(16)  NOT NULL CHECK (source_mode IN ('APPLY', 'REVERSAL')),
    reversal_of_id BIGINT       NULL REFERENCES acc_writeoff_record(id),
    bill_id        BIGINT       NOT NULL REFERENCES acc_bill(id),
    amount_minor   BIGINT       NOT NULL CHECK (amount_minor > 0),
    currency       CHAR(3)      NOT NULL DEFAULT 'CNY',
    biz_date       DATE         NOT NULL DEFAULT CURRENT_DATE,
    status         VARCHAR(16)  NOT NULL DEFAULT 'POSTED' CHECK (status IN ('POSTED', 'REVERSED')),
    memo           VARCHAR(255) NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_acc_wo_record_no UNIQUE (tenant_id, writeoff_no),
    CONSTRAINT ck_acc_wo_reversal  CHECK (
        (source_mode = 'APPLY'    AND reversal_of_id IS NULL)
     OR (source_mode = 'REVERSAL' AND reversal_of_id IS NOT NULL)
    )
);
CREATE INDEX idx_acc_wo_record_bill ON acc_writeoff_record (tenant_id, bill_id, id DESC);

ALTER TABLE acc_writeoff_allocation
    ADD COLUMN IF NOT EXISTS writeoff_record_id BIGINT NULL REFERENCES acc_writeoff_record(id);
CREATE INDEX IF NOT EXISTS idx_acc_wa_record
    ON acc_writeoff_allocation (writeoff_record_id) WHERE writeoff_record_id IS NOT NULL;
