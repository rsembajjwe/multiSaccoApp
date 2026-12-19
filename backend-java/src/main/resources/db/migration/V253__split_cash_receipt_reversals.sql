ALTER TABLE sacco_split_cash_receipts
    ADD COLUMN created_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX ix_financial_transactions_tenant_reference
    ON financial_transactions(tenant_id, reference);

CREATE INDEX ix_treasury_cash_entry_receipt_reference
    ON treasury_cash_entries(tenant_id, member_id, reference, purpose);

UPDATE sacco_split_cash_receipts receipt
SET created_at = COALESCE(
    (SELECT MIN(financial.created_at)
     FROM financial_transactions financial
     WHERE financial.tenant_id = receipt.tenant_id
       AND financial.reference LIKE receipt.reference || '-%'),
    CURRENT_TIMESTAMP);

ALTER TABLE sacco_split_cash_receipts
    ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP,
    ALTER COLUMN created_at SET NOT NULL,
    ADD COLUMN reversed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN reversed_by VARCHAR(80),
    ADD COLUMN reversal_reason VARCHAR(240),
    ADD CONSTRAINT ck_split_cash_receipt_reversal_complete CHECK (
        (reversed_at IS NULL AND reversed_by IS NULL AND reversal_reason IS NULL)
        OR (reversed_at IS NOT NULL AND reversed_by IS NOT NULL AND reversal_reason IS NOT NULL)
    );

ALTER TABLE sacco_prepaid_share_slots
    ADD COLUMN reversed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN reversed_by VARCHAR(80),
    ADD COLUMN reversal_reason VARCHAR(240),
    ADD CONSTRAINT ck_prepaid_share_slot_reversal_complete CHECK (
        (reversed_at IS NULL AND reversed_by IS NULL AND reversal_reason IS NULL)
        OR (reversed_at IS NOT NULL AND reversed_by IS NOT NULL AND reversal_reason IS NOT NULL)
    );

DROP INDEX IF EXISTS ix_prepaid_shares_due;
CREATE INDEX ix_prepaid_shares_due
    ON sacco_prepaid_share_slots(purchase_day)
    WHERE posted_transaction_id IS NULL AND reversed_at IS NULL;

CREATE INDEX ix_split_cash_receipts_member_created
    ON sacco_split_cash_receipts(tenant_id, member_id, created_at DESC);
