ALTER TABLE sacco_payment_accounts
    ADD COLUMN verification_status VARCHAR(32) NOT NULL DEFAULT 'not_submitted',
    ADD COLUMN bank_document_storage_key VARCHAR(500),
    ADD COLUMN bank_document_original_name VARCHAR(255),
    ADD COLUMN submitted_by_user_id VARCHAR(80),
    ADD COLUMN submitted_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN reviewed_by_user_id VARCHAR(80),
    ADD COLUMN reviewed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN review_reason VARCHAR(500);

ALTER TABLE sacco_payment_accounts
    ADD CONSTRAINT ck_sacco_bank_verification_status
        CHECK (verification_status IN ('not_submitted', 'pending_review', 'confirmed', 'rejected')),
    ADD CONSTRAINT fk_sacco_bank_submitted_by
        FOREIGN KEY (submitted_by_user_id) REFERENCES users(id),
    ADD CONSTRAINT fk_sacco_bank_reviewed_by
        FOREIGN KEY (reviewed_by_user_id) REFERENCES users(id);

CREATE INDEX idx_sacco_payment_accounts_verification
    ON sacco_payment_accounts (tenant_id, channel, verification_status);
