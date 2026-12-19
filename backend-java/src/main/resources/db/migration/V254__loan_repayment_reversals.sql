-- Loan repayments are financial records and must be corrected with immutable linked entries.
-- The original repayment remains posted; a reversal row carries the same positive amount and
-- is interpreted as a negative movement because it points to the original repayment.

ALTER TABLE loan_repayments
    ADD COLUMN original_repayment_id VARCHAR(64);

ALTER TABLE loan_repayments
    ADD COLUMN reversal_reason VARCHAR(240);

ALTER TABLE loan_repayments
    ADD COLUMN source_financial_transaction_id VARCHAR(64);

-- NULL means a historical repayment whose collateral movement predates this audit field. New
-- repayments always record the exact released amount, including zero, so reversal never guesses.
ALTER TABLE loan_repayments
    ADD COLUMN security_release_amount DECIMAL(18, 2);

ALTER TABLE loan_repayments
    ADD CONSTRAINT fk_loan_repayments_original
        FOREIGN KEY (original_repayment_id) REFERENCES loan_repayments(id);

ALTER TABLE loan_repayments
    ADD CONSTRAINT fk_loan_repayments_source_transaction
        FOREIGN KEY (source_financial_transaction_id) REFERENCES financial_transactions(id);

-- Backfill child repayments produced by an existing financial transaction. They must be reversed
-- through their parent receipt so the member fund ledger and all allocations remain consistent.
UPDATE loan_repayments repayment
SET source_financial_transaction_id = (
    SELECT MIN(source_transaction.id)
    FROM financial_transactions source_transaction
    WHERE source_transaction.tenant_id = repayment.tenant_id
      AND repayment.reference LIKE source_transaction.reference || '-LR%'
)
WHERE EXISTS (
    SELECT 1
    FROM financial_transactions source_transaction
    WHERE source_transaction.tenant_id = repayment.tenant_id
      AND repayment.reference LIKE source_transaction.reference || '-LR%'
);

-- Financial-receipt child repayments did not independently release loan security.
UPDATE loan_repayments
SET security_release_amount = 0
WHERE source_financial_transaction_id IS NOT NULL;

ALTER TABLE loan_repayments
    ADD CONSTRAINT ck_loan_repayments_security_release_nonnegative
        CHECK (security_release_amount IS NULL OR security_release_amount >= 0),
    ADD CONSTRAINT ck_loan_repayments_reversal_reason
        CHECK (original_repayment_id IS NULL OR (
            reversal_reason IS NOT NULL
            AND CHAR_LENGTH(TRIM(reversal_reason)) BETWEEN 8 AND 240
        ));

CREATE UNIQUE INDEX uq_loan_repayments_single_reversal
    ON loan_repayments (original_repayment_id)
    WHERE original_repayment_id IS NOT NULL;

CREATE INDEX idx_loan_repayments_original
    ON loan_repayments (original_repayment_id);

CREATE INDEX idx_loan_repayments_source_transaction
    ON loan_repayments (source_financial_transaction_id);
