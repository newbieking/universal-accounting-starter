-- Pack 0 Incremental Migration: Immutable Audit Events, ISO 4217 Currency Definitions, Outbox Error Tracking

CREATE TABLE acc_audit_event (
    id          BIGSERIAL    PRIMARY KEY,
    tenant_id   VARCHAR(64)  NOT NULL,
    entity_type VARCHAR(32)  NOT NULL,
    entity_id   VARCHAR(64)  NOT NULL,
    action      VARCHAR(32)  NOT NULL,
    from_status VARCHAR(24)  NULL,
    to_status   VARCHAR(24)  NULL,
    actor_id    VARCHAR(64)  NULL,
    trace_id    VARCHAR(64)  NULL,
    payload     JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_acc_audit_entity ON acc_audit_event (tenant_id, entity_type, entity_id, id DESC);
CREATE INDEX idx_acc_audit_tenant ON acc_audit_event (tenant_id, id DESC);
CREATE TRIGGER trg_acc_audit_append_only
    BEFORE UPDATE OR DELETE ON acc_audit_event
    FOR EACH ROW EXECUTE FUNCTION fn_acc_append_only_guard();

CREATE TABLE acc_currency_def (
    code          CHAR(3)      PRIMARY KEY CHECK (code ~ '^[A-Z]{3}$'),
    minor_units   SMALLINT     NOT NULL CHECK (minor_units BETWEEN 0 AND 4),
    rounding_mode VARCHAR(16)  NOT NULL DEFAULT 'HALF_UP'
                  CHECK (rounding_mode IN ('HALF_UP', 'HALF_EVEN')),
    name          VARCHAR(64)  NOT NULL
);

INSERT INTO acc_currency_def (code, minor_units, rounding_mode, name) VALUES
    ('CNY', 2, 'HALF_UP', 'Chinese Yuan'),
    ('USD', 2, 'HALF_UP', 'US Dollar'),
    ('EUR', 2, 'HALF_UP', 'Euro'),
    ('GBP', 2, 'HALF_UP', 'British Pound'),
    ('HKD', 2, 'HALF_UP', 'Hong Kong Dollar'),
    ('JPY', 0, 'HALF_UP', 'Japanese Yen'),
    ('KRW', 0, 'HALF_UP', 'South Korean Won'),
    ('VND', 0, 'HALF_UP', 'Vietnamese Dong'),
    ('KWD', 3, 'HALF_UP', 'Kuwaiti Dinar'),
    ('BHD', 3, 'HALF_UP', 'Bahraini Dinar')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE acc_outbox_event ADD COLUMN IF NOT EXISTS last_error VARCHAR(500) NULL;
