ALTER TABLE sacco_annual_deposit_policies
    ADD COLUMN prepaid_share_price NUMERIC(18, 2) CHECK (prepaid_share_price > 0),
    ADD COLUMN daily_share_limit INTEGER CHECK (daily_share_limit BETWEEN 1 AND 100),
    ADD COLUMN overflow_savings_purpose VARCHAR(100),
    ADD CHECK ((prepaid_share_price IS NULL AND daily_share_limit IS NULL AND overflow_savings_purpose IS NULL)
        OR (prepaid_share_price IS NOT NULL AND daily_share_limit IS NOT NULL AND overflow_savings_purpose IS NOT NULL));

ALTER TABLE financial_transactions ADD COLUMN share_purchase_slot INTEGER NOT NULL DEFAULT 1 CHECK (share_purchase_slot > 0);
DROP INDEX uq_active_member_share_purchase_day;
CREATE UNIQUE INDEX uq_active_member_share_purchase_slot
    ON financial_transactions (tenant_id, member_id, share_purchase_day, share_purchase_slot)
    WHERE share_purchase_day IS NOT NULL AND status IN ('pending_approval', 'posted');

CREATE TABLE sacco_prepaid_share_slots (
    tenant_id VARCHAR(80) NOT NULL,
    receipt_reference VARCHAR(50) NOT NULL,
    member_id VARCHAR(80) NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    purchase_day DATE NOT NULL,
    slot INTEGER NOT NULL CHECK (slot BETWEEN 1 AND 100),
    purpose VARCHAR(100) NOT NULL,
    amount NUMERIC(18, 2) NOT NULL CHECK (amount > 0),
    transaction_reference VARCHAR(80) NOT NULL,
    received_by VARCHAR(80) NOT NULL,
    posted_transaction_id VARCHAR(80),
    PRIMARY KEY (tenant_id, member_id, purchase_day, slot),
    UNIQUE (tenant_id, transaction_reference),
    FOREIGN KEY (tenant_id, receipt_reference) REFERENCES sacco_split_cash_receipts(tenant_id, reference) ON DELETE CASCADE
);
CREATE INDEX ix_prepaid_shares_due ON sacco_prepaid_share_slots(purchase_day) WHERE posted_transaction_id IS NULL;
