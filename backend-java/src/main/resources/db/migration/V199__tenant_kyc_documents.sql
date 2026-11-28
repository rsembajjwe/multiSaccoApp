CREATE TABLE tenant_kyc_documents (
    id VARCHAR(64) PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    document_type VARCHAR(48) NOT NULL,
    storage_key VARCHAR(500) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    verification_status VARCHAR(32) NOT NULL DEFAULT 'pending_review',
    submitted_by_user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_by_user_id VARCHAR(64) REFERENCES users(id),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_reason VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_tenant_kyc_document_type CHECK (
        document_type IN ('registration_certificate', 'constitution', 'local_authority_letter')
    ),
    CONSTRAINT ck_tenant_kyc_verification_status CHECK (
        verification_status IN ('pending_review', 'verified', 'rejected')
    )
);

CREATE INDEX idx_tenant_kyc_documents_review
    ON tenant_kyc_documents (tenant_id, verification_status, document_type);
