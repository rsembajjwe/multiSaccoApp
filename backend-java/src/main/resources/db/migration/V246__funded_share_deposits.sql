CREATE TABLE sacco_share_deposit_receipts (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    reference VARCHAR(120) NOT NULL,
    member_id VARCHAR(80) NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    purpose VARCHAR(100) NOT NULL,
    amount NUMERIC(18, 2) NOT NULL CHECK (amount > 0),
    unit_price NUMERIC(18, 2) NOT NULL CHECK (unit_price > 0),
    share_units INTEGER NOT NULL CHECK (share_units BETWEEN 1 AND 3660),
    first_purchase_day DATE NOT NULL,
    last_purchase_day DATE NOT NULL,
    channel VARCHAR(40) NOT NULL CHECK (channel IN ('cash', 'mobile_money')),
    payment_request_id VARCHAR(80) REFERENCES mobile_money_payment_requests(id) ON DELETE SET NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, reference),
    CHECK (last_purchase_day >= first_purchase_day)
);

ALTER TABLE mobile_money_payment_requests
    ADD COLUMN share_unit_price NUMERIC(18, 2) CHECK (share_unit_price > 0),
    ADD COLUMN share_units INTEGER CHECK (share_units BETWEEN 1 AND 3660),
    ADD CHECK ((share_unit_price IS NULL AND share_units IS NULL)
        OR (share_unit_price IS NOT NULL AND share_units IS NOT NULL));

-- Funded share slots can originate from a split cash receipt, a direct share
-- receipt, or a provider-confirmed mobile-money request. Keep the source
-- reference for reconciliation without forcing every source into the legacy
-- split-cash table.
ALTER TABLE sacco_prepaid_share_slots
    ALTER COLUMN receipt_reference TYPE VARCHAR(120);

ALTER TABLE sacco_prepaid_share_slots
    DROP CONSTRAINT IF EXISTS sacco_prepaid_share_slots_tenant_id_receipt_reference_fkey;

ALTER TABLE sacco_prepaid_share_slots
    ADD COLUMN source_channel VARCHAR(40) NOT NULL DEFAULT 'cash'
        CHECK (source_channel IN ('cash', 'mobile_money')),
    ADD COLUMN source_payment_request_id VARCHAR(80)
        REFERENCES mobile_money_payment_requests(id) ON DELETE SET NULL;

CREATE INDEX ix_share_deposit_receipts_member
    ON sacco_share_deposit_receipts (tenant_id, member_id, created_at DESC);
