ALTER TABLE financial_transactions
    ADD COLUMN external_payment_reference VARCHAR(120);

-- Existing provider-originated rows used the provider reference as their transaction reference.
-- Preserve that evidence explicitly while keeping the existing internal reference stable.
UPDATE financial_transactions
SET external_payment_reference = reference
WHERE channel = 'mobile_money' AND external_payment_reference IS NULL;

CREATE UNIQUE INDEX ux_financial_transaction_bank_slip
    ON financial_transactions (tenant_id, UPPER(external_payment_reference))
    WHERE channel = 'bank' AND external_payment_reference IS NOT NULL;
