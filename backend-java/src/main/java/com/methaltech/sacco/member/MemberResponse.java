package com.methaltech.sacco.member;

import com.methaltech.sacco.loan.LoanGuaranteeRegisterService.GuaranteeExposure;
import com.methaltech.sacco.loan.LoanGuaranteeRegisterService.GuaranteeSummary;
import com.methaltech.sacco.privacy.PiiMasker;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

record MemberResponse(
        String id,
        String tenantId,
        String branchId,
        String membershipNo,
        String fullName,
        String memberType,
        String gender,
        String phone,
        String whatsapp,
        String email,
        String address,
        String nationalId,
        String status,
        String kycStatus,
        String kycReviewedByUserId,
        Instant kycReviewedAt,
        LocalDate kycReviewDueAt,
        String kycDecisionReason,
        boolean kycIndependentReviewConfirmed,
        String kycVerificationMethod,
        String kycPresenceMethod,
        boolean kycConsentConfirmed,
        boolean kycOriginalDocumentSeen,
        boolean kycIdentityDetailsMatch,
        boolean kycPhotoMatch,
        String linkedUserId,
        LocalDate joiningDate,
        BigDecimal savingsBalance,
        BigDecimal sharesBalance,
        BigDecimal welfareBalance,
        BigDecimal loanBalance,
        String loanStatus,
        Integer guaranteeCount,
        BigDecimal guaranteeExposureAmount,
        BigDecimal guaranteeDemandedAmount,
        List<GuaranteeExposure> guarantees,
        String privacyScope,
        ConsentPreferences consentPreferences,
        Instant createdAt,
        Instant updatedAt) {

    static MemberResponse from(Member member) {
        return from(member, false, null, null, true);
    }

    static MemberResponse fromSummary(Member member) {
        return from(member, true, null, null, false);
    }

    /** Summary with an outstanding loan balance, gated: when [financialsVisible] is false the member's
     *  savings/shares/welfare/loan figures are withheld (null) so only authorised roles see them. */
    static MemberResponse fromSummary(
            Member member, BigDecimal loanBalance, String loanStatus, boolean financialsVisible) {
        return from(member, true, loanBalance, loanStatus, financialsVisible, null);
    }

    static MemberResponse fromSummary(
            Member member,
            BigDecimal loanBalance,
            String loanStatus,
            boolean financialsVisible,
            GuaranteeSummary guaranteeSummary) {
        return from(member, true, loanBalance, loanStatus, financialsVisible, guaranteeSummary);
    }

    static MemberResponse from(Member member, BigDecimal loanBalance, String loanStatus) {
        return from(member, false, loanBalance, loanStatus, true);
    }

    private static MemberResponse from(
            Member member,
            boolean maskSensitiveFields,
            BigDecimal loanBalance,
            String loanStatus,
            boolean financialsVisible) {
        return from(member, maskSensitiveFields, loanBalance, loanStatus, financialsVisible, null);
    }

    private static MemberResponse from(
            Member member,
            boolean maskSensitiveFields,
            BigDecimal loanBalance,
            String loanStatus,
            boolean financialsVisible,
            GuaranteeSummary guaranteeSummary) {
        return new MemberResponse(
                member.getId(),
                member.getTenantId(),
                member.getBranchId(),
                member.getMembershipNo(),
                member.getFullName(),
                member.getMemberType(),
                member.getGender(),
                maskSensitiveFields ? PiiMasker.phone(member.getPhone()) : member.getPhone(),
                maskSensitiveFields ? PiiMasker.phone(member.getWhatsapp()) : member.getWhatsapp(),
                maskSensitiveFields ? PiiMasker.email(member.getEmail()) : member.getEmail(),
                member.getAddress(),
                maskSensitiveFields ? PiiMasker.nationalId(member.getNationalId()) : member.getNationalId(),
                member.getStatus(),
                member.getKycStatus(),
                member.getKycReviewedByUserId(),
                member.getKycReviewedAt(),
                member.getKycReviewDueAt(),
                member.getKycDecisionReason(),
                member.isKycIndependentReviewConfirmed(),
                member.getKycVerificationMethod(),
                member.getKycPresenceMethod(),
                member.isKycConsentConfirmed(),
                member.isKycOriginalDocumentSeen(),
                member.isKycIdentityDetailsMatch(),
                member.isKycPhotoMatch(),
                member.getLinkedUserId(),
                member.getJoiningDate(),
                financialsVisible ? member.getSavingsBalance() : null,
                financialsVisible ? member.getSharesBalance() : null,
                financialsVisible ? member.getWelfareBalance() : null,
                financialsVisible ? loanBalance : null,
                financialsVisible ? loanStatus : null,
                financialsVisible && guaranteeSummary != null ? guaranteeSummary.guaranteeCount() : null,
                financialsVisible && guaranteeSummary != null ? guaranteeSummary.guaranteeExposureAmount() : null,
                financialsVisible && guaranteeSummary != null ? guaranteeSummary.guaranteeDemandedAmount() : null,
                financialsVisible && guaranteeSummary != null ? guaranteeSummary.guarantees() : null,
                maskSensitiveFields ? "summary_masked" : "detail_full",
                ConsentPreferences.from(member),
                member.getCreatedAt(),
                member.getUpdatedAt());
    }

    record ConsentPreferences(
            boolean privacyNoticeAccepted,
            Instant privacyNoticeAcceptedAt,
            boolean smsConsent,
            boolean emailConsent,
            boolean mobileMoneyConsent,
            boolean providerDataSharingConsent,
            Instant consentUpdatedAt) {

        static ConsentPreferences from(Member member) {
            return new ConsentPreferences(
                    member.getPrivacyNoticeAcceptedAt() != null,
                    member.getPrivacyNoticeAcceptedAt(),
                    member.isSmsConsent(),
                    member.isEmailConsent(),
                    member.isMobileMoneyConsent(),
                    member.isProviderDataSharingConsent(),
                    member.getConsentUpdatedAt());
        }
    }
}
