ALTER TABLE tenant_kyc_documents
    DROP CONSTRAINT ck_tenant_kyc_verification_status;

ALTER TABLE tenant_kyc_documents
    ADD COLUMN certificate_number VARCHAR(120),
    ADD COLUMN issuing_authority VARCHAR(180),
    ADD COLUMN issue_date DATE,
    ADD COLUMN expiry_date DATE,
    ADD COLUMN content_sha256 VARCHAR(64),
    ADD COLUMN superseded_by_document_id VARCHAR(80),
    ADD CONSTRAINT ck_tenant_kyc_verification_status CHECK (
        verification_status IN ('pending_review', 'verified', 'rejected', 'superseded')
    ),
    ADD CONSTRAINT fk_tenant_kyc_superseded_by
        FOREIGN KEY (superseded_by_document_id) REFERENCES tenant_kyc_documents (id);

CREATE INDEX idx_tenant_kyc_document_versions
    ON tenant_kyc_documents (tenant_id, document_type, created_at DESC);

CREATE INDEX idx_tenant_kyc_document_expiry
    ON tenant_kyc_documents (tenant_id, expiry_date)
    WHERE verification_status = 'verified' AND expiry_date IS NOT NULL;

CREATE UNIQUE INDEX uq_tenant_kyc_document_content
    ON tenant_kyc_documents (tenant_id, document_type, content_sha256)
    WHERE content_sha256 IS NOT NULL;
