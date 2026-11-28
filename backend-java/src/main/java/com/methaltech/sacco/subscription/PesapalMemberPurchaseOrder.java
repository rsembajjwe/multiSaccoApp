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
@Table(name = "pesapal_member_purchase_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PesapalMemberPurchaseOrder {
    @Id private String id;
    @Column(name = "idempotency_key") private String idempotencyKey;
    @Column(name = "merchant_reference") private String merchantReference;
    @Column(name = "order_tracking_id") private String orderTrackingId;
    @Column(name = "tenant_id") private String tenantId;
    @Column(name = "beneficiary_member_id") private String beneficiaryMemberId;
    @Column(name = "member_subscription_id") private String memberSubscriptionId;
    @Column(name = "purchase_type") private String purchaseType;
    @Column(name = "sms_count") private Integer smsCount;
    private BigDecimal amount;
    private String currency;
    @Column(name = "redirect_url") private String redirectUrl;
    private String status;
    @Column(name = "status_message") private String statusMessage;
    @Column(name = "payment_method") private String paymentMethod;
    @Column(name = "confirmation_code") private String confirmationCode;
    @Column(name = "purchaser_type") private String purchaserType;
    @Column(name = "purchaser_id") private String purchaserId;
    @Column(name = "created_at") private Instant createdAt;
    @Column(name = "updated_at") private Instant updatedAt;
    @Column(name = "completed_at") private Instant completedAt;
    @Version private long version;

    PesapalMemberPurchaseOrder(String id, String idempotencyKey, String merchantReference,
            String tenantId, String beneficiaryMemberId, String memberSubscriptionId,
            String purchaseType, Integer smsCount, BigDecimal amount,
            String purchaserType, String purchaserId) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.merchantReference = merchantReference;
        this.tenantId = tenantId;
        this.beneficiaryMemberId = beneficiaryMemberId;
        this.memberSubscriptionId = memberSubscriptionId;
        this.purchaseType = purchaseType;
        this.smsCount = smsCount;
        this.amount = Money.normalize(amount);
        this.currency = "UGX";
        this.status = "creating";
        this.statusMessage = "Creating Pesapal checkout.";
        this.purchaserType = purchaserType;
        this.purchaserId = purchaserId;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void submitted(String trackingId, String redirectUrl) {
        this.orderTrackingId = trackingId;
        this.redirectUrl = redirectUrl;
        this.status = "pending";
        this.statusMessage = "Waiting for payment through Pesapal.";
        this.updatedAt = Instant.now();
    }

    void providerStatus(String status, String method, String confirmation, String message) {
        this.status = status;
        this.paymentMethod = blank(method);
        this.confirmationCode = blank(confirmation);
        this.statusMessage = blank(message);
        this.updatedAt = Instant.now();
        if (!"pending".equals(status)) this.completedAt = updatedAt;
    }

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
