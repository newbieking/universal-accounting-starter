-- Pack 2 Incremental Migration: Separate commercial discounts (COUPON/PROMO) from writeoff allocations

CREATE TABLE acc_bill_discount (
    id            BIGSERIAL    PRIMARY KEY,
    tenant_id     VARCHAR(64)  NOT NULL,
    bill_id       BIGINT       NOT NULL REFERENCES acc_bill(id),
    bill_line_id  BIGINT       NULL REFERENCES acc_bill_line(id),
    discount_type VARCHAR(24)  NOT NULL DEFAULT 'COUPON',
    discount_code VARCHAR(64)  NOT NULL,
    bearer        VARCHAR(24)  NOT NULL DEFAULT 'MERCHANT'
                  CHECK (bearer IN ('MERCHANT', 'PLATFORM')),
    currency      CHAR(3)      NOT NULL DEFAULT 'CNY',
    amount_minor  BIGINT       NOT NULL CHECK (amount_minor > 0),
    biz_meta      JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_acc_bill_discount_bill ON acc_bill_discount (tenant_id, bill_id, id);
CREATE TRIGGER trg_acc_bill_discount_append_only
    BEFORE UPDATE OR DELETE ON acc_bill_discount
    FOR EACH ROW EXECUTE FUNCTION fn_acc_append_only_guard();
