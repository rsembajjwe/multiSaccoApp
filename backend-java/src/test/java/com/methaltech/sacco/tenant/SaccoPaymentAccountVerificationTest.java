package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SaccoPaymentAccountVerificationTest {

    @Test
    void bankDocumentRequiresProprietorReviewAndDetailChangesInvalidateConfirmation() {
        SaccoPaymentAccount account = new SaccoPaymentAccount(
                "account-1", "tenant-1", "bank", null, "One SACCO", "001", "Bank", "Main", null, null);

        assertEquals("not_submitted", account.getVerificationStatus());

        account.submitBankDocument(
                "tenants/tenant-1/kyc/bank-account/account-1/evidence.pdf",
                "evidence.pdf",
                "staff-1");
        assertEquals("pending_review", account.getVerificationStatus());
        assertNotNull(account.getSubmittedAt());
        assertTrue(account.wasSubmittedBy("staff-1"));
        assertFalse(account.wasSubmittedBy("proprietor-1"));

        account.reviewBankDocument("confirmed", "Ownership confirmed.", "proprietor-1");
        assertEquals("confirmed", account.getVerificationStatus());
        assertNotNull(account.getReviewedAt());

        account.update(null, "One SACCO", "002", "Bank", "Main", null, null, true);
        assertEquals("pending_review", account.getVerificationStatus());
        assertNull(account.getReviewedByUserId());
    }
}
