-- Pack 0: Governance Base (Idempotency + Append-Only Guard + Transactional Outbox)

CREATE OR REPLACE FUNCTION fn_acc_append_only_guard() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'APPEND_ONLY: accounting fact table % forbids UPDATE or DELETE; append a reversal record instead', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TABLE acc_idempotency_record (
    tenant_id       VARCHAR(64)  NOT NULL,
    scope           VARCHAR(64)  NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_json   JSONB        NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, scope, idempotency_key)
);

CREATE TABLE acc_outbox_event (
    id             BIGSERIAL    PRIMARY KEY,
    event_id       VARCHAR(64)  NOT NULL UNIQUE,
    tenant_id      VARCHAR(64)  NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    aggregate_type VARCHAR(32)  NOT NULL,
    aggregate_id   VARCHAR(64)  NOT NULL,
    currency       CHAR(3)      NOT NULL DEFAULT 'CNY',
    payload        JSONB        NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING'
                   CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    retry_count    INT          NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at   TIMESTAMPTZ  NULL
);
CREATE INDEX idx_acc_outbox_pending ON acc_outbox_event (status, id) WHERE status = 'PENDING';
