package com.methaltech.sacco.subscription;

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

@Entity
@Table(name = "subscriptions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Subscription {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "package_id")
    private String packageId;

    private String status;
    private String invoice;
    private BigDecimal amount;
    private BigDecimal paid;

    @Column(name = "member_count")
    private int memberCount;

    @Column(name = "billable_members")
    private int billableMembers;

    @Column(name = "unit_price")
    private BigDecimal unitPrice;

    @Column(name = "tier_id")
    private String tierId;

    @Column(name = "tier_label")
    private String tierLabel;

    @Column(name = "billing_description")
    private String billingDescription;

    private LocalDate expiry;

    @Column(name = "last_reminder_on")
    private LocalDate lastReminderOn;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public Subscription(
            String id,
            String tenantId,
            String packageId,
            String status,
            String invoice,
            BigDecimal amount,
            BigDecimal paid,
            int memberCount,
            int billableMembers,
            BigDecimal unitPrice,
            String tierId,
            String tierLabel,
            String billingDescription,
            LocalDate expiry) {
        this.id = id;
        this.tenantId = tenantId;
        this.packageId = packageId;
        this.status = status;
        this.invoice = invoice;
        this.amount = amount;
        this.paid = paid;
        this.memberCount = memberCount;
        this.billableMembers = billableMembers;
        this.unitPrice = unitPrice;
        this.tierId = tierId;
        this.tierLabel = tierLabel;
        this.billingDescription = billingDescription;
        this.expiry = expiry;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void refreshBilling(SubscriptionBilling billing) {
        this.memberCount = billing.memberCount();
        this.billableMembers = billing.billableMembers();
        this.unitPrice = billing.unitPrice();
        this.tierId = billing.tierId();
        this.tierLabel = billing.tierLabel();
        this.billingDescription = billing.billingDescription();
        this.amount = billing.amount();
        if (this.paid.compareTo(this.amount) > 0) this.paid = this.amount;
        if ("active".equals(this.status)
                && this.paid.compareTo(this.amount) < 0
                && paidMemberCapacity() < SubscriptionService.MINIMUM_ACTIVE_MEMBER_COVERAGE) {
            this.status = "pending_payment";
        }
        this.updatedAt = Instant.now();
    }

    void upgradePackage(String packageId) {
        this.packageId = packageId;
        this.updatedAt = Instant.now();
    }

    public void recordPayment(BigDecimal paymentAmount, LocalDate activeExpiry) {
        this.paid = this.paid.add(paymentAmount).min(this.amount);
        if (this.paid.compareTo(this.amount) >= 0 || paidMemberCapacity() >= SubscriptionService.MINIMUM_ACTIVE_MEMBER_COVERAGE) {
            this.status = "active";
        } else if (!"trial".equals(this.status)) {
            this.status = "pending_payment";
        }
        if ("active".equals(this.status)) {
            this.expiry = activeExpiry;
            this.lastReminderOn = null;
        }
        this.updatedAt = Instant.now();
    }

    public int paidMemberCapacity() {
        if (this.unitPrice == null || this.unitPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return this.paid.compareTo(this.amount) >= 0 ? this.billableMembers : 0;
        }
        return this.paid.divideToIntegralValue(this.unitPrice).intValue();
    }

    void activateFromTrial(LocalDate activeExpiry) {
        this.status = "active";
        this.expiry = activeExpiry;
        this.lastReminderOn = null;
        this.updatedAt = Instant.now();
    }

    public void extendTrial(int days) {
        LocalDate base = expiry == null || expiry.isBefore(LocalDate.now()) ? LocalDate.now() : expiry;
        this.status = "trial";
        this.expiry = base.plusDays(days);
        this.lastReminderOn = null;
        this.updatedAt = Instant.now();
    }

    public void grantComplimentaryAccess(int days) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("Complimentary access must be between 1 and 365 days.");
        }
        LocalDate base = expiry == null || expiry.isBefore(LocalDate.now()) ? LocalDate.now() : expiry;
        if (!"active".equals(this.status)) {
            this.status = "trial";
        }
        this.expiry = base.plusDays(days);
        this.lastReminderOn = null;
        this.updatedAt = Instant.now();
    }

    /** Marks the subscription expired once it has lapsed past its grace window. */
    void markExpired() {
        this.status = "expired";
        this.updatedAt = Instant.now();
    }

    /** Records that a renewal reminder was sent on the given day (deduplicates daily reminders). */
    void markReminded(LocalDate on) {
        this.lastReminderOn = on;
        this.updatedAt = Instant.now();
    }
}
