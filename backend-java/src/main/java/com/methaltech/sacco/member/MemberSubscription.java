package com.methaltech.sacco.member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A member's annual mobile-app access subscription. Its expiry follows the SACCO staff-app subscription
 * cycle, regardless of the member's payment date.
 */
@Entity
@Table(name = "member_subscriptions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberSubscription {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "member_id")
    private String memberId;

    @Column(name = "plan_name")
    private String planName;

    private BigDecimal amount;
    private BigDecimal paid;
    private String status;

    @Column(name = "billing_period")
    private String billingPeriod;

    @Column(name = "start_date")
    private LocalDate startDate;

    private LocalDate expiry;

    @Column(name = "last_reminder_on")
    private LocalDate lastReminderOn;

    @Column(name = "complimentary_access_until")
    private LocalDate complimentaryAccessUntil;

    @Column(name = "complimentary_reason")
    private String complimentaryReason;

    @Column(name = "complimentary_granted_by")
    private String complimentaryGrantedBy;

    @Column(name = "complimentary_granted_at")
    private Instant complimentaryGrantedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public MemberSubscription(
            String id,
            String tenantId,
            String memberId,
            String planName,
            BigDecimal amount,
            String billingPeriod,
            LocalDate startDate,
            LocalDate expiry) {
        this.id = id;
        this.tenantId = tenantId;
        this.memberId = memberId;
        this.planName = planName;
        this.amount = amount;
        this.paid = BigDecimal.ZERO;
        this.status = "pending_payment";
        this.billingPeriod = billingPeriod;
        this.startDate = startDate;
        this.expiry = expiry;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    boolean isFullyPaid() {
        return this.paid != null && this.amount != null && this.paid.compareTo(this.amount) >= 0;
    }

    /** Applies an app-access payment and activates access through the supplied SACCO cycle expiry. */
    void recordPayment(BigDecimal paymentAmount, LocalDate activeExpiry) {
        this.paid = this.paid.add(paymentAmount).min(this.amount);
        this.status = this.paid.compareTo(this.amount) >= 0 ? "active" : "pending_payment";
        if ("active".equals(this.status)) {
            this.expiry = activeExpiry;
            this.lastReminderOn = null;
        }
        this.updatedAt = Instant.now();
    }

    void markExpired() {
        this.status = "expired";
        this.updatedAt = Instant.now();
    }

    void resetForRenewal() {
        this.paid = BigDecimal.ZERO;
        this.status = "pending_payment";
        this.updatedAt = Instant.now();
    }

    void alignToSaccoCycle(BigDecimal annualFee, LocalDate cycleExpiry) {
        boolean cycleChanged = this.expiry == null || !this.expiry.equals(cycleExpiry);
        if (cycleChanged) {
            this.paid = BigDecimal.ZERO;
            this.status = "pending_payment";
        }
        this.planName = "Member app annual access";
        this.amount = annualFee;
        this.billingPeriod = "annual";
        this.expiry = cycleExpiry;
        if (this.paid.compareTo(this.amount) > 0) {
            this.paid = this.amount;
        }
        this.updatedAt = Instant.now();
    }

    void markReminded(LocalDate on) {
        this.lastReminderOn = on;
        this.updatedAt = Instant.now();
    }

    public void grantComplimentaryAccess(int days, String reason, String grantedBy) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("Complimentary access must be between 1 and 365 days.");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A complimentary access reason is required.");
        }
        LocalDate today = LocalDate.now();
        LocalDate base = complimentaryAccessUntil == null || complimentaryAccessUntil.isBefore(today)
                ? today
                : complimentaryAccessUntil;
        this.complimentaryAccessUntil = base.plusDays(days);
        this.complimentaryReason = reason.trim();
        this.complimentaryGrantedBy = grantedBy;
        this.complimentaryGrantedAt = Instant.now();
        this.updatedAt = this.complimentaryGrantedAt;
    }

    public boolean hasComplimentaryAccess(LocalDate on) {
        return complimentaryAccessUntil != null && !complimentaryAccessUntil.isBefore(on);
    }
}
