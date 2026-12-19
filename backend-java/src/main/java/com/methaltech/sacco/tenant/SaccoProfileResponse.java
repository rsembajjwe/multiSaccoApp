package com.methaltech.sacco.tenant;

import java.time.Instant;
import java.math.BigDecimal;

record SaccoProfileResponse(
        String id,
        String tenantId,
        String legalName,
        String tin,
        String umraLicenseNo,
        String cooperativeRegistrationNo,
        String address,
        String email,
        String phone,
        String website,
        Integer expectedMemberCount,
        String membershipDuesPeriod,
        Integer membershipCalendarStartMonth,
        Integer membershipCalendarStartDay,
        BigDecimal membershipSubscriptionAmount,
        String savingsCyclePeriod,
        Integer savingsCycleStartMonth,
        Integer savingsCycleStartDay,
        Integer savingsWithdrawalWindowDays,
        BigDecimal loanInterestRate,
        Integer loanMaxDsrPercent,
        BigDecimal loanApprovalSingleMax,
        BigDecimal loanApprovalDualMax,
        String loanInterestMethod,
        BigDecimal loanPenaltyRate,
        String logoDataUrl,
        Instant createdAt,
        Instant updatedAt) {

    static SaccoProfileResponse from(SaccoProfile profile) {
        return new SaccoProfileResponse(
                profile.getId(),
                profile.getTenantId(),
                profile.getLegalName(),
                profile.getTin(),
                profile.getUmraLicenseNo(),
                profile.getCooperativeRegistrationNo(),
                profile.getAddress(),
                profile.getEmail(),
                profile.getPhone(),
                profile.getWebsite(),
                profile.getExpectedMemberCount(),
                profile.getMembershipDuesPeriod(),
                profile.getMembershipCalendarStartMonth(),
                profile.getMembershipCalendarStartDay(),
                profile.getMembershipSubscriptionAmount(),
                profile.getSavingsCyclePeriod(),
                profile.getSavingsCycleStartMonth(),
                profile.getSavingsCycleStartDay(),
                profile.getSavingsWithdrawalWindowDays(),
                profile.getLoanInterestRate(),
                profile.getLoanMaxDsrPercent(),
                profile.getLoanApprovalSingleMax(),
                profile.getLoanApprovalDualMax(),
                profile.getLoanInterestMethod(),
                profile.getLoanPenaltyRate(),
                profile.getLogoDataUrl(),
                profile.getCreatedAt(),
                profile.getUpdatedAt());
    }
}
