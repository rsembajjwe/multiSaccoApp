package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TenantKycDocumentTest {

    @Test
    void recordsSubmissionAndIndependentReviewMetadata() {
        TenantKycDocument document = new TenantKycDocument(
                "document_1", "tenant_1", "bylaws",
                "tenants/tenant_1/kyc/organization/document_1/file.pdf",
                "bylaws.pdf", "application/pdf", "tenant_admin", null, null,
                null, null, "hash");

        assertEquals("pending_review", document.getVerificationStatus());
        assertTrue(document.wasSubmittedBy("tenant_admin"));

        document.review("verified", "Document is valid.", "platform_reviewer");

        assertEquals("verified", document.getVerificationStatus());
        assertEquals("platform_reviewer", document.getReviewedByUserId());
        assertNotNull(document.getReviewedAt());
    }

    @Test
    void replacementSupersedesPreviouslyVerifiedEvidence() {
        TenantKycDocument document = new TenantKycDocument(
                "document_1", "tenant_1", "bylaws", "key", "bylaws.pdf", "application/pdf",
                "tenant_admin", null, null, null, null, "hash");
        document.review("verified", "", "platform_reviewer");

        document.supersede("document_2");

        assertEquals("superseded", document.getVerificationStatus());
        assertEquals("document_2", document.getSupersededByDocumentId());
    }
}
