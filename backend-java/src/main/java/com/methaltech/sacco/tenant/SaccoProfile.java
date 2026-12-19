package com.methaltech.sacco.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "sacco_profiles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class SaccoProfile {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "legal_name")
    private String legalName;

    private String tin;

    @Column(name = "umra_license_no")
    private String umraLicenseNo;

    @Column(name = "cooperative_registration_no")
    private String cooperativeRegistrationNo;

    private String address;
    private String email;
    private String phone;
    private String website;

    @Column(name = "expected_member_count")
    private Integer expectedMemberCount;

    @Column(name = "membership_dues_period")
    private String membershipDuesPeriod;

    @Column(name = "membership_calendar_start_month")
    private Integer membershipCalendarStartMonth;

    @Column(name = "membership_calendar_start_day")
    private Integer membershipCalendarStartDay;

    @Column(name = "membership_subscription_amount")
    private BigDecimal membershipSubscriptionAmount;

    @Column(name = "savings_cycle_period")
    private String savingsCyclePeriod;

    @Column(name = "savings_cycle_start_month")
    private Integer savingsCycleStartMonth;

    @Column(name = "savings_cycle_start_day")
    private Integer savingsCycleStartDay;

    @Column(name = "savings_withdrawal_window_days")
    private Integer savingsWithdrawalWindowDays;

    @Column(name = "loan_interest_rate")
    private BigDecimal loanInterestRate;

    @Column(name = "loan_max_dsr_percent")
    private Integer loanMaxDsrPercent;

    @Column(name = "loan_approval_single_max")
    private BigDecimal loanApprovalSingleMax;

    @Column(name = "loan_approval_dual_max")
    private BigDecimal loanApprovalDualMax;

    @Column(name = "loan_interest_method")
    private String loanInterestMethod;

    @Column(name = "loan_penalty_rate")
    private BigDecimal loanPenaltyRate;

    @Column(name = "logo_data_url")
    private String logoDataUrl;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    SaccoProfile(
            String id,
            String tenantId,
            String legalName,
            String tin,
            String umraLicenseNo,
            String cooperativeRegistrationNo,
            String address,
            String email,
            String phone,
            String website) {
        this.id = id;
        this.tenantId = tenantId;
        this.legalName = legalName;
        this.tin = tin;
        this.umraLicenseNo = umraLicenseNo;
        this.cooperativeRegistrationNo = cooperativeRegistrationNo;
        this.address = address;
        this.email = email;
        this.phone = phone;
        this.website = website;
        this.membershipDuesPeriod = "annual";
        this.membershipCalendarStartMonth = 1;
        this.membershipCalendarStartDay = 1;
        this.membershipSubscriptionAmount = BigDecimal.valueOf(5000);
        this.savingsCyclePeriod = "continuous";
        this.savingsCycleStartMonth = 1;
        this.savingsCycleStartDay = 1;
        this.savingsWithdrawalWindowDays = 30;
        this.loanInterestRate = BigDecimal.valueOf(1.5000);
        this.loanMaxDsrPercent = 100;
        this.loanApprovalSingleMax = BigDecimal.valueOf(500000);
        this.loanApprovalDualMax = BigDecimal.valueOf(5000000);
        this.loanInterestMethod = "flat";
        this.loanPenaltyRate = BigDecimal.ZERO;
        this.logoDataUrl = "";
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void update(
            String legalName,
            String tin,
            String umraLicenseNo,
            String cooperativeRegistrationNo,
            String address,
            String email,
            String phone,
            String website) {
        this.legalName = legalName;
        this.tin = tin;
        this.umraLicenseNo = umraLicenseNo;
        this.cooperativeRegistrationNo = cooperativeRegistrationNo;
        this.address = address;
        this.email = email;
        this.phone = phone;
        this.website = website;
        this.updatedAt = Instant.now();
    }

    void updateExpectedMemberCount(Integer expectedMemberCount) {
        this.expectedMemberCount = expectedMemberCount;
        this.updatedAt = Instant.now();
    }

    void updateMembershipCalendar(String period, Integer startMonth, Integer startDay, BigDecimal amount) {
        this.membershipDuesPeriod = period;
        this.membershipCalendarStartMonth = startMonth;
        this.membershipCalendarStartDay = startDay;
        this.membershipSubscriptionAmount = amount == null || amount.signum() <= 0 ? BigDecimal.valueOf(5000) : amount;
        this.updatedAt = Instant.now();
    }

    void updateLoanInterestRate(BigDecimal loanInterestRate) {
        this.loanInterestRate = loanInterestRate == null ? BigDecimal.valueOf(1.5000) : loanInterestRate;
        this.updatedAt = Instant.now();
    }

    void updateLoanCreditPolicy(
            Integer maxDsrPercent,
            BigDecimal singleApprovalMax,
            BigDecimal dualApprovalMax,
            String interestMethod,
            BigDecimal penaltyRate) {
        this.loanMaxDsrPercent = maxDsrPercent;
        this.loanApprovalSingleMax = singleApprovalMax;
        this.loanApprovalDualMax = dualApprovalMax;
        this.loanInterestMethod = interestMethod;
        this.loanPenaltyRate = penaltyRate;
        this.updatedAt = Instant.now();
    }

    void updateSavingsCycle(String period, Integer startMonth, Integer startDay, Integer withdrawalWindowDays) {
        this.savingsCyclePeriod = period;
        this.savingsCycleStartMonth = startMonth;
        this.savingsCycleStartDay = startDay;
        this.savingsWithdrawalWindowDays = withdrawalWindowDays;
        this.updatedAt = Instant.now();
    }

    void updateBranding(String logoDataUrl) {
        this.logoDataUrl = logoDataUrl == null ? "" : logoDataUrl;
        this.updatedAt = Instant.now();
    }
}
