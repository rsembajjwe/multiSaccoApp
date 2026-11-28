package com.methaltech.sacco.subscription;

import com.methaltech.sacco.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "pesapal_payment_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PesapalPaymentOrder {

    @Id
    private String id;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "merchant_reference")
    private String merchantReference;

    @Column(name = "order_tracking_id")
    private String orderTrackingId;

    @Column(name = "subscription_id")
    private String subscriptionId;

    @Column(name = "tenant_id")
    private String tenantId;

    private BigDecimal amount;
    private String currency;

    @Column(name = "redirect_url")
    private String redirectUrl;

    private String status;

    @Column(name = "payment_method")
    private String paymentMethod;

    @Column(name = "confirmation_code")
    private String confirmationCode;

    @Column(name = "status_message")
    private String statusMessage;

    @Column(name = "created_by_user_id")
    private String createdByUserId;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    private long version;

    PesapalPaymentOrder(
            String id,
            String idempotencyKey,
            String merchantReference,
            String subscriptionId,
            String tenantId,
            BigDecimal amount,
            String currency,
            String createdByUserId) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.merchantReference = merchantReference;
        this.subscriptionId = subscriptionId;
        this.tenantId = tenantId;
        this.amount = Money.normalize(amount);
        this.currency = currency;
        this.status = "creating";
        this.statusMessage = "Creating Pesapal checkout.";
        this.createdByUserId = createdByUserId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void submitted(String trackingId, String redirectUrl) {
        this.orderTrackingId = trackingId;
        this.redirectUrl = redirectUrl;
        this.status = "pending";
        this.statusMessage = "Waiting for payment through Pesapal.";
        this.updatedAt = Instant.now();
    }

    void updateProviderStatus(String status, String paymentMethod, String confirmationCode, String message) {
        this.status = status;
        this.paymentMethod = blankToNull(paymentMethod);
        this.confirmationCode = blankToNull(confirmationCode);
        this.statusMessage = blankToNull(message);
        this.updatedAt = Instant.now();
        if ("completed".equals(status) || "failed".equals(status) || "invalid".equals(status) || "reversed".equals(status)) {
            this.completedAt = this.updatedAt;
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
