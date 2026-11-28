ALTER TABLE members ADD COLUMN created_by_user_id VARCHAR(64);
ALTER TABLE members ADD COLUMN kyc_reviewed_by_user_id VARCHAR(64);
ALTER TABLE members ADD COLUMN kyc_reviewed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE members ADD COLUMN kyc_review_due_at DATE;
ALTER TABLE members ADD COLUMN kyc_decision_reason VARCHAR(500);
ALTER TABLE members ADD COLUMN kyc_evidence_backed BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE member_documents ADD COLUMN verification_reason VARCHAR(500);
ALTER TABLE member_documents ADD COLUMN verified_by_user_id VARCHAR(64);
ALTER TABLE member_documents ADD COLUMN verified_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE members
    ADD CONSTRAINT fk_members_created_by_user FOREIGN KEY (created_by_user_id) REFERENCES users(id);
ALTER TABLE members
    ADD CONSTRAINT fk_members_kyc_reviewed_by_user FOREIGN KEY (kyc_reviewed_by_user_id) REFERENCES users(id);
ALTER TABLE member_documents
    ADD CONSTRAINT fk_member_documents_verified_by_user FOREIGN KEY (verified_by_user_id) REFERENCES users(id);

CREATE INDEX idx_members_kyc_review_due
    ON members (tenant_id, kyc_status, kyc_review_due_at);
