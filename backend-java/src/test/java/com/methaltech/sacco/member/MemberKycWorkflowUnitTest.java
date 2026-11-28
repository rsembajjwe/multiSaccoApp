package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class MemberKycWorkflowUnitTest {

    @Test
    void recordsKycDecisionMetadataAndResetsAfterIdentityChange() {
        Member member = member();
        member.recordCreatedBy("user_maker");
        LocalDate reviewDueAt = LocalDate.of(2027, 11, 21);

        member.recordKycDecision(
                "verified", "Identity evidence reviewed.", reviewDueAt, "user_checker", true,
                "manual", "in_person", true, true, true, true);

        assertEquals("verified", member.getKycStatus());
        assertEquals("active", member.getStatus());
        assertEquals("user_maker", member.getCreatedByUserId());
        assertEquals("user_checker", member.getKycReviewedByUserId());
        assertEquals(reviewDueAt, member.getKycReviewDueAt());
        assertEquals("Identity evidence reviewed.", member.getKycDecisionReason());
        assertTrue(member.isKycIndependentReviewConfirmed());
        assertTrue(member.hasCompleteManualKycAttestation());
        assertNotNull(member.getKycReviewedAt());
        assertTrue(member.hasCurrentVerifiedKyc(LocalDate.of(2026, 11, 21)));
        assertFalse(member.hasCurrentVerifiedKyc(LocalDate.of(2027, 11, 22)));

        member.resetKycForIdentityChange("Identity changed.");

        assertEquals("pending_verification", member.getKycStatus());
        assertEquals("Identity changed.", member.getKycDecisionReason());
        assertNull(member.getKycReviewedByUserId());
        assertNull(member.getKycReviewedAt());
        assertNull(member.getKycReviewDueAt());
        assertFalse(member.hasCurrentVerifiedKyc(LocalDate.of(2026, 11, 21)));
    }

    @Test
    void suspendsAnActiveMemberWhenKycIsRejectedOrExpires() {
        Member member = member();
        member.recordKycDecision(
                "verified", "Evidence reviewed.", LocalDate.of(2027, 11, 21), "user_checker", true,
                "manual", "video", true, true, true, true);
        member.updateStatus("active");

        member.recordKycDecision(
                "expired", "Identity document expired.", null, "user_checker", false,
                "", "", false, false, false, false);

        assertEquals("suspended", member.getStatus());
        assertFalse(member.hasCurrentVerifiedKyc(LocalDate.of(2026, 11, 21)));
    }

    @Test
    void doesNotReactivateSuspendedMembershipDuringKycVerification() {
        Member member = member();
        member.updateStatus("suspended");

        member.recordKycDecision(
                "verified", "Identity reviewed.", LocalDate.of(2027, 11, 21), "user_checker", true,
                "manual", "in_person", true, true, true, true);

        assertEquals("verified", member.getKycStatus());
        assertEquals("suspended", member.getStatus());
    }

    @Test
    void recordsIndependentDocumentVerificationMetadata() {
        MemberDocument document = new MemberDocument(
                "document_1",
                "tenant_1",
                "member_1",
                "national_id",
                "tenants/tenant_1/members/member_1/national-id.pdf",
                "pending_verification",
                "user_maker");

        document.recordVerification(
                "verified",
                "National ID matched.",
                "user_checker",
                "manual",
                "in_person",
                true,
                true,
                true,
                true);

        assertEquals("verified", document.getVerificationStatus());
        assertEquals("National ID matched.", document.getVerificationReason());
        assertEquals("user_checker", document.getVerifiedByUserId());
        assertNotNull(document.getVerifiedAt());
        assertTrue(document.hasCompleteManualVerification());
    }

    @Test
    void refusesToPresentIncompleteManualVerificationAsVerified() {
        MemberDocument document = new MemberDocument(
                "document_incomplete",
                "tenant_1",
                "member_1",
                "national_id",
                "tenants/tenant_1/members/member_1/national-id.pdf",
                "pending_verification",
                "user_maker");

        document.recordVerification(
                "verified",
                "Photo was not checked.",
                "user_checker",
                "manual",
                "in_person",
                true,
                true,
                true,
                false);

        assertEquals("pending_verification", document.getVerificationStatus());
        assertFalse(document.hasCompleteManualVerification());
    }

    @Test
    void legacyVerifiedFlagsRemainStoredButRequireEvidenceBackedReview() {
        Member member = member();
        member.updateKycStatus("verified");
        MemberDocument document = new MemberDocument(
                "document_legacy",
                "tenant_1",
                "member_1",
                "national_id",
                "tenants/tenant_1/members/member_1/legacy-national-id.pdf",
                "verified",
                "legacy_import");

        assertEquals("pending_verification", member.getKycStatus());
        assertEquals("pending_verification", document.getVerificationStatus());
    }

    private Member member() {
        return new Member(
                "member_1",
                "tenant_1",
                "branch_1",
                "SACC-0001",
                "KYC Member",
                "individual",
                "+256700000001",
                "member@example.com",
                "Kampala",
                "CMKYC000001",
                "hash",
                "salt",
                "pending_approval",
                "pending_verification",
                LocalDate.of(2026, 11, 21));
    }
}
