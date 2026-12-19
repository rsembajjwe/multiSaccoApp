CREATE TABLE tenant_share_settings (
    tenant_id VARCHAR(80) PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    unit_price NUMERIC(18, 2) NOT NULL CHECK (unit_price > 0)
);

ALTER TABLE financial_transactions ADD COLUMN share_purchase_day DATE;
ALTER TABLE mobile_money_payment_requests ADD COLUMN share_purchase_day DATE;

CREATE UNIQUE INDEX uq_active_member_share_purchase_day
    ON financial_transactions (tenant_id, member_id, share_purchase_day)
    WHERE share_purchase_day IS NOT NULL AND status IN ('pending_approval', 'posted');

CREATE INDEX idx_member_mobile_share_purchase_day
    ON mobile_money_payment_requests (tenant_id, member_id, share_purchase_day)
    WHERE share_purchase_day IS NOT NULL;
