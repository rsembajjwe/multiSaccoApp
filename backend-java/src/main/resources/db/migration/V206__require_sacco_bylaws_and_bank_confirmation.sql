ALTER TABLE tenant_kyc_documents
    DROP CONSTRAINT ck_tenant_kyc_document_type;

UPDATE tenant_kyc_documents
SET document_type = 'bylaws',
    updated_at = CURRENT_TIMESTAMP
WHERE document_type = 'constitution';

ALTER TABLE tenant_kyc_documents
    ADD CONSTRAINT ck_tenant_kyc_document_type CHECK (
        document_type IN ('registration_certificate', 'bylaws', 'local_authority_letter', 'constitution')
    );

CREATE INDEX idx_tenant_kyc_required_documents
    ON tenant_kyc_documents (tenant_id, document_type, verification_status);
