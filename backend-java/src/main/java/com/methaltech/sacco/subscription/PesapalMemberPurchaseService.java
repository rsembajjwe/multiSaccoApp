package com.methaltech.sacco.subscription;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberSubscription;
import com.methaltech.sacco.member.MemberSubscriptionRepository;
import com.methaltech.sacco.member.MemberSubscriptionService;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.MemberSmsWalletService;
import com.methaltech.sacco.notification.SmsWalletService;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class PesapalMemberPurchaseService {
    private static final Set<String> TYPES = Set.of("member_subscription", "member_sms", "sacco_sms");

    private final PesapalMemberPurchaseOrderRepository orders;
    private final PesapalGatewayClient gateway;
    private final MemberSubscriptionService subscriptions;
    private final MemberSubscriptionRepository subscriptionRepository;
    private final MemberSmsWalletService memberSmsWallet;
    private final SmsWalletService saccoSmsWallet;
    private final TransactionTemplate transactions;
    private final TenantService tenants;

    PesapalMemberPurchaseService(PesapalMemberPurchaseOrderRepository orders, PesapalGatewayClient gateway,
            MemberSubscriptionService subscriptions, MemberSubscriptionRepository subscriptionRepository,
            MemberSmsWalletService memberSmsWallet, SmsWalletService saccoSmsWallet,
            TransactionTemplate transactions, TenantService tenants) {
        this.orders = orders;
        this.gateway = gateway;
        this.subscriptions = subscriptions;
        this.subscriptionRepository = subscriptionRepository;
        this.memberSmsWallet = memberSmsWallet;
        this.saccoSmsWallet = saccoSmsWallet;
        this.transactions = transactions;
        this.tenants = tenants;
    }

    PurchaseResponse create(Member beneficiary, String tenantId, PurchaseRequest request,
            String key, String purchaserType, String purchaserId,
            String payerName, String payerEmail, String payerPhone) {
        String checkoutPhone = com.methaltech.sacco.security.PhoneNumberNormalizer.checkoutPhone(request.phone(), payerPhone);
        if (key == null || key.isBlank() || key.length() > 160) {
            throw new IllegalArgumentException("A valid Idempotency-Key is required.");
        }
        String type = request.purchaseType() == null ? "" : request.purchaseType().trim().toLowerCase(Locale.ROOT);
        if (!TYPES.contains(type)) throw new IllegalArgumentException("Unsupported Pesapal purchase type.");
        if (!"sacco_sms".equals(type) && beneficiary == null) {
            throw new IllegalArgumentException("Select the SACCO member who will receive this purchase.");
        }
        PesapalMemberPurchaseOrder existing = orders.findByIdempotencyKey(key).orElse(null);
        if (existing != null) {
            if (!existing.getPurchaserId().equals(purchaserId) || !existing.getTenantId().equals(tenantId)) {
                throw new IllegalArgumentException("Idempotency key is already assigned to another purchaser.");
            }
            return response(existing);
        }

        MemberSubscription subscription = null;
        Integer smsCount = null;
        BigDecimal amount;
        if ("member_subscription".equals(type)) {
            subscription = subscriptions.ensureMandatorySubscription(beneficiary);
            amount = Money.normalize(subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO));
            if (amount.signum() <= 0) throw new IllegalStateException("The selected member subscription is already paid.");
        } else {
            smsCount = request.smsCount() == null ? 0 : request.smsCount();
            if (smsCount <= 0) throw new IllegalArgumentException("Enter the number of SMS credits to purchase.");
            amount = "member_sms".equals(type)
                    ? memberSmsWallet.amountFor(smsCount)
                    : saccoSmsWallet.amountFor(smsCount);
            if (amount.signum() <= 0) throw new IllegalStateException("The proprietor SMS selling rate is not configured.");
        }

        String saccoId = tenants.findById(tenantId).orElseThrow(
                () -> new IllegalArgumentException("SACCO account not found.")).abbreviation();
        String memberId = beneficiary == null ? null : beneficiary.getMembershipNo();
        String reference = PesapalPaymentNarration.reference("TPM", saccoId, memberId);
        PesapalMemberPurchaseOrder order = orders.save(new PesapalMemberPurchaseOrder(
                "pesapal_member_order_" + UUID.randomUUID(), key, reference, tenantId,
                beneficiary == null ? null : beneficiary.getId(), subscription == null ? null : subscription.getId(),
                type, smsCount, amount, purchaserType, purchaserId));
        String[] names = names(payerName);
        try {
            var submitted = gateway.submitOrder(new PesapalGatewayClient.SubmitOrder(
                    reference, amount, "UGX", PesapalPaymentNarration.description(saccoId, memberId, purpose(type, smsCount)),
                    payerEmail, checkoutPhone, "UG", names[0], names[1]));
            order.submitted(submitted.orderTrackingId(), submitted.redirectUrl());
            return response(orders.save(order));
        } catch (RuntimeException exception) {
            order.providerStatus("failed", null, null, exception.getMessage());
            orders.save(order);
            throw exception;
        }
    }

    PurchaseResponse refresh(String id, String tenantId, String actorId, boolean platform) {
        PesapalMemberPurchaseOrder order = orders.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Pesapal purchase order not found."));
        if (!platform && (!order.getTenantId().equals(tenantId)
                || (!order.getPurchaserId().equals(actorId) && !actorId.equals(order.getBeneficiaryMemberId())))) {
            throw new SecurityException("Cannot access this Pesapal purchase order.");
        }
        if ("pending".equals(order.getStatus())) processIpn(order.getOrderTrackingId(), order.getMerchantReference());
        return response(orders.findById(id).orElseThrow());
    }

    void processIpn(String trackingId, String merchantReference) {
        PesapalMemberPurchaseOrder order = orders.findByMerchantReference(merchantReference)
                .orElseThrow(() -> new IllegalArgumentException("Unknown Pesapal purchase reference."));
        if (!trackingId.equals(order.getOrderTrackingId())) throw new IllegalArgumentException("Pesapal tracking ID does not match.");
        var status = gateway.transactionStatus(trackingId);
        if (!merchantReference.equals(status.merchantReference())) throw new IllegalArgumentException("Pesapal merchant reference does not match.");
        transactions.executeWithoutResult(ignored -> finalizeOrder(merchantReference, status));
    }

    private void finalizeOrder(String reference, PesapalGatewayClient.TransactionStatus provider) {
        PesapalMemberPurchaseOrder order = orders.findByMerchantReferenceForUpdate(reference).orElseThrow();
        if ("completed".equals(order.getStatus())) return;
        String status = provider.status().toLowerCase(Locale.ROOT);
        if ("completed".equals(status)) {
            if (Money.normalize(provider.amount()).compareTo(order.getAmount()) != 0
                    || !order.getCurrency().equalsIgnoreCase(provider.currency())) {
                throw new IllegalArgumentException("Pesapal completed amount or currency does not match the purchase order.");
            }
            if ("member_subscription".equals(order.getPurchaseType())) {
                MemberSubscription subscription = subscriptionRepository.findById(order.getMemberSubscriptionId()).orElseThrow();
                subscriptions.recordPayment(subscription, order.getAmount());
            } else if ("member_sms".equals(order.getPurchaseType())) {
                memberSmsWallet.creditFromPayment(order.getTenantId(), order.getBeneficiaryMemberId(),
                        order.getAmount(), reference, "Pesapal member SMS credit purchase");
            } else {
                saccoSmsWallet.creditFromPayment(order.getTenantId(), order.getAmount(), reference,
                        "Pesapal SACCO SMS credit purchase");
            }
        }
        order.providerStatus(status, provider.paymentMethod(), provider.confirmationCode(), provider.description());
        orders.save(order);
    }

    private PurchaseResponse response(PesapalMemberPurchaseOrder order) {
        return new PurchaseResponse(order.getId(), order.getPurchaseType(), order.getTenantId(),
                order.getBeneficiaryMemberId(), order.getSmsCount(), order.getAmount(), order.getCurrency(),
                order.getMerchantReference(), order.getRedirectUrl(), order.getStatus(), order.getStatusMessage(),
                order.getCreatedAt(), order.getCompletedAt());
    }

    private String purpose(String type, Integer smsCount) {
        return switch (type) {
            case "member_subscription" -> "Member sub";
            case "member_sms" -> "SMS " + smsCount;
            default -> "SACCO SMS " + smsCount;
        };
    }

    private String[] names(String fullName) {
        String value = fullName == null ? "" : fullName.trim().replaceAll("\\s+", " ");
        int split = value.indexOf(' ');
        return split < 0 ? new String[] {value, ""} : new String[] {value.substring(0, split), value.substring(split + 1)};
    }

    record PurchaseRequest(String purchaseType, Integer smsCount, String beneficiaryMembershipNo,
            String beneficiaryMemberId, String tenantId, String phone) {
        PurchaseRequest(String purchaseType, Integer smsCount, String beneficiaryMembershipNo,
                String beneficiaryMemberId, String tenantId) {
            this(purchaseType, smsCount, beneficiaryMembershipNo, beneficiaryMemberId, tenantId, null);
        }
    }
    record PurchaseResponse(String id, String purchaseType, String tenantId, String beneficiaryMemberId,
            Integer smsCount, BigDecimal amount, String currency, String merchantReference,
            String redirectUrl, String status, String statusMessage, Instant createdAt, Instant completedAt) {}
}
