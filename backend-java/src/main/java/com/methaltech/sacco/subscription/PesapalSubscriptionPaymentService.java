package com.methaltech.sacco.subscription;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.tenant.SaccoContact;
import com.methaltech.sacco.tenant.SaccoContactLookup;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class PesapalSubscriptionPaymentService {

    private static final String SYSTEM_USER_ID = "user_platform_admin";

    private final PesapalPaymentOrderRepository orderRepository;
    private final PesapalGatewayClient gatewayClient;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPaymentRepository paymentRepository;
    private final SubscriptionPackageRepository packageRepository;
    private final SubscriptionService subscriptionService;
    private final AccountingPeriodService periodService;
    private final TenantService tenantService;
    private final TenantRepository tenantRepository;
    private final SaccoContactLookup saccoContactLookup;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    PesapalSubscriptionPaymentService(
            PesapalPaymentOrderRepository orderRepository,
            PesapalGatewayClient gatewayClient,
            SubscriptionRepository subscriptionRepository,
            SubscriptionPaymentRepository paymentRepository,
            SubscriptionPackageRepository packageRepository,
            SubscriptionService subscriptionService,
            AccountingPeriodService periodService,
            TenantService tenantService,
            TenantRepository tenantRepository,
            SaccoContactLookup saccoContactLookup,
            NotificationService notificationService,
            AuditService auditService,
            TransactionTemplate transactionTemplate) {
        this.orderRepository = orderRepository;
        this.gatewayClient = gatewayClient;
        this.subscriptionRepository = subscriptionRepository;
        this.paymentRepository = paymentRepository;
        this.packageRepository = packageRepository;
        this.subscriptionService = subscriptionService;
        this.periodService = periodService;
        this.tenantService = tenantService;
        this.tenantRepository = tenantRepository;
        this.saccoContactLookup = saccoContactLookup;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    CheckoutResponse createCheckout(
            Subscription subscription,
            CheckoutRequest request,
            String idempotencyKey,
            User user) {
        if (idempotencyKey.length() > 160) {
            throw new IllegalArgumentException("Idempotency key must not exceed 160 characters.");
        }
        PesapalPaymentOrder existing = orderRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            if (!existing.getSubscriptionId().equals(subscription.getId())
                    || !existing.getTenantId().equals(subscription.getTenantId())) {
                throw new IllegalArgumentException("Idempotency key is already assigned to another payment order.");
            }
            return response(existing);
        }

        subscriptionService.refreshBilling(subscription);
        subscriptionRepository.save(subscription);
        BigDecimal due = Money.normalize(subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO));
        BigDecimal amount = checkoutAmount(subscription, request, due);
        if (amount.signum() <= 0) throw new IllegalArgumentException("Subscription balance is already settled.");
        if (amount.compareTo(due) > 0) {
            throw new IllegalArgumentException("Payment amount cannot exceed the outstanding subscription balance.");
        }
        if (subscriptionService.requiresFullPayment(subscription) && amount.compareTo(due) != 0) {
            throw new IllegalArgumentException("Fixed annual packages must be paid in one full payment of " + due + ".");
        }
        TenantResponse tenant = tenantService.findById(subscription.getTenantId())
                .orElseThrow(() -> new IllegalArgumentException("SACCO not found for this subscription."));
        String email = safe(request.email(), user.getEmail());
        String phone = safe(request.phone(), user.getPhone());
        if (email.isBlank() && phone.isBlank()) {
            throw new IllegalArgumentException("A payer email address or telephone number is required by Pesapal.");
        }
        String merchantReference = "TPS-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        PesapalPaymentOrder order = orderRepository.save(new PesapalPaymentOrder(
                "pesapal_order_" + UUID.randomUUID(),
                idempotencyKey,
                merchantReference,
                subscription.getId(),
                subscription.getTenantId(),
                amount,
                "UGX",
                user.getId()));
        String[] names = names(user.getFullName());
        try {
            var submitted = gatewayClient.submitOrder(new PesapalGatewayClient.SubmitOrder(
                    merchantReference,
                    amount,
                    "UGX",
                    description(tenant.name(), subscription.getInvoice()),
                    email,
                    phone,
                    countryCode(tenant.country()),
                    names[0],
                    names[1]));
            order.submitted(submitted.orderTrackingId(), submitted.redirectUrl());
            orderRepository.save(order);
            auditService.record(
                    subscription.getTenantId(),
                    user,
                    "Created Pesapal checkout " + merchantReference,
                    "pesapal_payment_order",
                    order.getId(),
                    null);
            return response(order);
        } catch (RuntimeException exception) {
            order.updateProviderStatus("failed", null, null, exception.getMessage());
            orderRepository.save(order);
            throw exception;
        }
    }

    CheckoutResponse refresh(String orderId, User user, boolean platform) {
        PesapalPaymentOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Pesapal payment order not found."));
        if (!platform && !order.getTenantId().equals(user.getTenantId())) {
            throw new SecurityException("Cannot access another SACCO's Pesapal payment order.");
        }
        if ("pending".equals(order.getStatus())) {
            processProviderStatus(order.getMerchantReference(), order.getOrderTrackingId());
            order = orderRepository.findById(orderId).orElseThrow();
        }
        return response(order);
    }

    IpnResult processIpn(String notificationType, String trackingId, String merchantReference) {
        if (!"IPNCHANGE".equalsIgnoreCase(notificationType)) {
            throw new IllegalArgumentException("Unsupported Pesapal notification type.");
        }
        processProviderStatus(merchantReference, trackingId);
        return new IpnResult("IPNCHANGE", trackingId, merchantReference, 200);
    }

    private void processProviderStatus(String merchantReference, String trackingId) {
        PesapalPaymentOrder order = orderRepository.findByMerchantReference(merchantReference)
                .orElseThrow(() -> new IllegalArgumentException("Unknown Pesapal merchant reference."));
        if (order.getOrderTrackingId() == null || !order.getOrderTrackingId().equals(trackingId)) {
            throw new IllegalArgumentException("Pesapal tracking ID does not match the payment order.");
        }
        var providerStatus = gatewayClient.transactionStatus(trackingId);
        if (!merchantReference.equals(providerStatus.merchantReference())) {
            throw new IllegalArgumentException("Pesapal status merchant reference does not match.");
        }
        transactionTemplate.executeWithoutResult(status -> finalizeStatus(merchantReference, providerStatus));
    }

    private void finalizeStatus(String merchantReference, PesapalGatewayClient.TransactionStatus providerStatus) {
        PesapalPaymentOrder order = orderRepository.findByMerchantReferenceForUpdate(merchantReference)
                .orElseThrow(() -> new IllegalArgumentException("Unknown Pesapal merchant reference."));
        String normalized = providerStatus.status().toLowerCase(Locale.ROOT);
        if ("completed".equals(normalized)) {
            validateCompleted(order, providerStatus);
            postSubscriptionPayment(order, providerStatus);
        }
        order.updateProviderStatus(
                normalized,
                providerStatus.paymentMethod(),
                providerStatus.confirmationCode(),
                providerStatus.description());
        orderRepository.save(order);
    }

    private void validateCompleted(PesapalPaymentOrder order, PesapalGatewayClient.TransactionStatus status) {
        if (Money.normalize(status.amount()).compareTo(order.getAmount()) != 0) {
            throw new IllegalArgumentException("Pesapal completed amount does not match the checkout order.");
        }
        if (!order.getCurrency().equalsIgnoreCase(status.currency())) {
            throw new IllegalArgumentException("Pesapal completed currency does not match the checkout order.");
        }
    }

    private void postSubscriptionPayment(PesapalPaymentOrder order, PesapalGatewayClient.TransactionStatus status) {
        if (paymentRepository.findByExternalReferenceIgnoreCase(order.getMerchantReference()).isPresent()) return;
        Subscription subscription = subscriptionRepository.findById(order.getSubscriptionId())
                .orElseThrow(() -> new IllegalArgumentException("Subscription no longer exists."));
        Instant receivedAt = Instant.now();
        if (periodService.isClosed(order.getTenantId(), receivedAt)) {
            throw new IllegalStateException("Cannot post the Pesapal payment into a closed accounting period.");
        }
        BigDecimal due = Money.normalize(subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO));
        if (order.getAmount().compareTo(due) > 0) {
            throw new IllegalStateException("Pesapal payment exceeds the current subscription balance and requires reconciliation.");
        }
        SubscriptionPayment payment = paymentRepository.save(new SubscriptionPayment(
                "subscription_payment_" + UUID.randomUUID(),
                subscription.getId(),
                order.getTenantId(),
                order.getAmount(),
                "pesapal:" + safe(status.paymentMethod(), "online").toLowerCase(Locale.ROOT),
                order.getMerchantReference(),
                receivedAt,
                SYSTEM_USER_ID));
        subscription.recordPayment(order.getAmount(), renewalExpiry(subscription));
        Subscription saved = subscriptionRepository.save(subscription);
        tenantRepository.findById(order.getTenantId())
                .filter(tenant -> "active".equals(saved.getStatus()) && "pending_self_registration".equals(tenant.getStatus()))
                .ifPresent(tenant -> {
                    tenant.updateStatus("pending_review");
                    tenantRepository.save(tenant);
                });
        notifyPayment(saved, payment);
        auditService.record(
                order.getTenantId(),
                null,
                "Posted verified Pesapal subscription payment " + order.getMerchantReference(),
                "subscription_payment",
                payment.getId(),
                null);
    }

    private void notifyPayment(Subscription subscription, SubscriptionPayment payment) {
        SaccoContact contact = saccoContactLookup.findByTenantId(subscription.getTenantId()).orElse(null);
        if (contact == null) return;
        notificationService.notifySaccoContact(
                subscription.getTenantId(),
                "subscription_payment_confirmed",
                "Subscription payment confirmed",
                "Tereka Online verified Pesapal payment " + payment.getExternalReference()
                        + ". Subscription access is " + subscription.getStatus().replace('_', ' ') + ".",
                "subscription",
                subscription.getId(),
                contact.phone(),
                contact.email());
    }

    private BigDecimal checkoutAmount(Subscription subscription, CheckoutRequest request, BigDecimal due) {
        if (request != null && request.memberSlots() != null && request.memberSlots() > 0 && subscription.getUnitPrice() != null) {
            return Money.normalize(subscription.getUnitPrice()
                    .multiply(BigDecimal.valueOf(request.memberSlots()))
                    .min(due));
        }
        if (request != null && request.amount() != null) return Money.normalize(request.amount());
        return due;
    }

    private LocalDate renewalExpiry(Subscription subscription) {
        String period = packageRepository.findById(subscription.getPackageId())
                .map(SubscriptionPackage::getBillingPeriod)
                .orElse("annual");
        LocalDate today = LocalDate.now();
        LocalDate base = subscription.getExpiry() != null && subscription.getExpiry().isAfter(today)
                ? subscription.getExpiry()
                : today;
        return "monthly".equalsIgnoreCase(period) ? base.plusMonths(1) : base.plusYears(1);
    }

    private CheckoutResponse response(PesapalPaymentOrder order) {
        return new CheckoutResponse(
                order.getId(),
                order.getSubscriptionId(),
                order.getTenantId(),
                order.getMerchantReference(),
                order.getOrderTrackingId(),
                order.getAmount(),
                order.getCurrency(),
                order.getRedirectUrl(),
                order.getStatus(),
                order.getStatusMessage(),
                order.getPaymentMethod(),
                order.getConfirmationCode(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getCompletedAt());
    }

    private String safe(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) return preferred.trim();
        return fallback == null ? "" : fallback.trim();
    }

    private String[] names(String fullName) {
        String normalized = fullName == null ? "" : fullName.trim().replaceAll("\\s+", " ");
        int separator = normalized.indexOf(' ');
        return separator < 0
                ? new String[] {normalized, ""}
                : new String[] {normalized.substring(0, separator), normalized.substring(separator + 1)};
    }

    private String countryCode(String country) {
        if (country == null || country.isBlank() || "Uganda".equalsIgnoreCase(country) || "UG".equalsIgnoreCase(country)) {
            return "UG";
        }
        throw new IllegalArgumentException("Pesapal checkout currently supports Ugandan billing addresses only.");
    }

    private String description(String tenantName, String invoice) {
        String value = "Tereka subscription " + invoice + " - " + tenantName;
        return value.length() <= 100 ? value : value.substring(0, 100);
    }

    record CheckoutRequest(BigDecimal amount, Integer memberSlots, String email, String phone) {
    }

    record CheckoutResponse(
            String id,
            String subscriptionId,
            String tenantId,
            String merchantReference,
            String orderTrackingId,
            BigDecimal amount,
            String currency,
            String redirectUrl,
            String status,
            String statusMessage,
            String paymentMethod,
            String confirmationCode,
            Instant createdAt,
            Instant updatedAt,
            Instant completedAt) {
    }

    record IpnResult(String orderNotificationType, String orderTrackingId, String orderMerchantReference, int status) {
    }
}
