package com.methaltech.sacco.subscription;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.config.IdempotencyGuard;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.tenant.SaccoContact;
import com.methaltech.sacco.tenant.SaccoContactLookup;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class SubscriptionController {

    private static final Set<String> PAYMENT_CHANNELS = Set.of("manual", "cash", "bank", "mobile_money");
    private static final String SYSTEM_USER_ID = "user_platform_admin";

    private final SubscriptionPackageRepository packageRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPaymentRepository paymentRepository;
    private final SubscriptionService subscriptionService;
    private final AccountingPeriodService periodService;
    private final AuthService authService;
    private final AuditService auditService;
    private final TenantRepository tenantRepository;
    private final SaccoContactLookup saccoContactLookup;
    private final NotificationService notificationService;
    private final IdempotencyGuard idempotencyGuard;

    @GetMapping("/api/v1/subscription-packages")
    ResponseEntity<?> listPackages(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return ResponseEntity.ok(ApiResponse.of(packageRepository.findByStatusOrderByMemberLimitAsc("active")
                .stream()
                .map(SubscriptionPackageResponse::from)
                .toList()));
    }

    @GetMapping("/api/v1/subscription-packages/admin")
    ResponseEntity<?> listAllPackages(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                || !authService.hasPermission(currentSession.user(), "subscriptions:view")) {
            return authService.permissionRequired("subscriptions:view");
        }
        return ResponseEntity.ok(ApiResponse.of(packageRepository.findAllByOrderByMemberLimitAsc().stream()
                .map(SubscriptionPackageResponse::from)
                .toList()));
    }

    @PatchMapping("/api/v1/subscription-packages/{packageId}")
    ResponseEntity<?> updatePackage(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String packageId,
            @Valid @RequestBody UpdateSubscriptionPackageRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                || !authService.hasPermission(currentSession.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        if (body.price() == null || body.price().signum() < 0
                || ("active".equals(body.status()) && body.price().signum() <= 0) || body.minMembers() == null
                || body.memberLimit() == null || body.minMembers() < 0 || body.memberLimit() < body.minMembers()
                || body.userLimit() == null || body.userLimit() < 1 || body.branchLimit() == null
                || body.branchLimit() < 1 || !Set.of("annual", "monthly").contains(body.billingPeriod())
                || !Set.of("active", "inactive").contains(body.status())) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_SUBSCRIPTION_PACKAGE", "Enter valid package pricing, limits, period and status."));
        }
        SubscriptionPackage subscriptionPackage = packageRepository.findById(packageId).orElse(null);
        if (subscriptionPackage == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SUBSCRIPTION_PACKAGE_NOT_FOUND", "Subscription package not found."));
        }
        subscriptionPackage.update(body.name(), body.price(), body.billingPeriod(), body.minMembers(),
                body.memberLimit(), body.tierLabel(), body.userLimit(), body.branchLimit(), body.modules(), body.status());
        SubscriptionPackage saved = packageRepository.save(subscriptionPackage);
        auditService.record("tenant_platform", currentSession.user(), "Updated subscription package " + saved.getName(),
                "subscription_package", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(SubscriptionPackageResponse.from(saved)));
    }

    @GetMapping("/api/v1/subscriptions")
    ResponseEntity<?> listSubscriptions(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();

        List<Subscription> subscriptions = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? subscriptionRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : subscriptionRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        return ResponseEntity.ok(ApiResponse.of(subscriptions.stream()
                .map(subscriptionService::refreshBilling)
                .map(subscriptionRepository::save)
                .map(SubscriptionResponse::from)
                .toList()));
    }

    @GetMapping("/api/v1/subscription-payments")
    ResponseEntity<?> listSubscriptionPayments(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "subscriptions:view")) {
            return authService.permissionRequired("subscriptions:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();
        List<SubscriptionPayment> payments = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? paymentRepository.findAllByOrderByTenantIdAscReceivedAtDesc()
                : paymentRepository.findByTenantIdOrderByReceivedAtDesc(tenantId);
        return ResponseEntity.ok(ApiResponse.of(payments.stream().map(SubscriptionPaymentResponse::from).toList()));
    }

    @PostMapping("/api/v1/subscriptions/{subscriptionId}/payments")
    ResponseEntity<?> recordPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String subscriptionId,
            @Valid @RequestBody RecordSubscriptionPaymentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "PLATFORM_ADMIN_REQUIRED", "Only platform administrators can record subscription payments."));
        }
        if (!authService.hasPermission(currentSession.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }

        return subscriptionRepository.findById(subscriptionId)
                .<ResponseEntity<?>>map(subscription -> createPayment(subscription, body, currentSession, request))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "Subscription not found.")));
    }

    @PostMapping("/api/v1/subscriptions/{subscriptionId}/trial-extension")
        ResponseEntity<?> extendTrial(
                        @RequestHeader(name = "Authorization", required = false) String authorization,
                        @PathVariable String subscriptionId,
                        @Valid @RequestBody ExtendTrialRequest body,
                        HttpServletRequest request) {
                AuthService.CurrentSession currentSession = authService.currentSession(authorization);
                if (currentSession == null) return authService.authRequired();
                if (!authService.isPlatform(currentSession.user()) || !authService.hasPermission(currentSession.user(), "subscriptions:manage")) {
                        return authService.permissionRequired("subscriptions:manage");
                }
                if (body.days() < 1 || body.days() > 31) {
                        return ResponseEntity.badRequest()
                                        .body(ApiErrorResponse.of(400, "INVALID_TRIAL_EXTENSION", "Trial extension must be between 1 and 31 days."));
                }

                Subscription subscription = subscriptionRepository.findById(subscriptionId).orElse(null);
                if (subscription == null) {
                        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                                        .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "Subscription not found."));
                }
                if (!"trial".equals(subscription.getStatus()) && !"expired".equals(subscription.getStatus())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                        .body(ApiErrorResponse.of(409, "TRIAL_EXTENSION_NOT_ALLOWED", "Only trial or expired trial subscriptions can be extended."));
                }

                subscription.extendTrial(body.days());
                Subscription saved = subscriptionRepository.save(subscription);
                tenantRepository.findById(saved.getTenantId())
                                .filter(tenant -> "suspended".equalsIgnoreCase(tenant.getStatus()))
                                .ifPresent(tenant -> {
                                        tenant.updateStatus("pending_review");
                                        tenantRepository.save(tenant);
                                });
                auditService.record(
                                saved.getTenantId(),
                                currentSession.user(),
                                "Extended SACCO trial by " + body.days() + " day(s): " + body.reason().trim(),
                                "subscription_trial_extension",
                                saved.getId(),
                                request.getRemoteAddr());
                return ResponseEntity.ok(ApiResponse.of(SubscriptionResponse.from(saved)));
        }

    @PostMapping("/api/v1/subscriptions/{subscriptionId}/upgrade")
    @Transactional
    ResponseEntity<?> upgradePackage(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String subscriptionId,
            @Valid @RequestBody UpgradeSubscriptionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "PLATFORM_ADMIN_REQUIRED", "Only platform administrators can upgrade SACCO packages."));
        }
        if (!authService.hasPermission(currentSession.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }

        Subscription subscription = subscriptionRepository.findById(subscriptionId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "Subscription not found."));
        }
        SubscriptionPackage currentPackage = packageRepository.findById(subscription.getPackageId()).orElse(null);
        SubscriptionPackage targetPackage = packageRepository.findById(body.packageId().trim()).orElse(null);
        if (targetPackage == null || !"active".equalsIgnoreCase(targetPackage.getStatus())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_SUBSCRIPTION_PACKAGE", "Select an active subscription package."));
        }
        if (currentPackage != null && targetPackage.getMemberLimit() <= currentPackage.getMemberLimit()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PACKAGE_UPGRADE_REQUIRED", "The selected package must have a higher member limit."));
        }

        subscription.upgradePackage(targetPackage.getId());
        Subscription saved = subscriptionRepository.save(subscriptionService.refreshBilling(subscription));
        tenantRepository.findById(saved.getTenantId()).ifPresent(tenant -> {
            tenant.updatePackage(targetPackage.getId());
            tenantRepository.save(tenant);
        });
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                "Upgraded staff-app package from " + (currentPackage == null ? "unassigned" : currentPackage.getName())
                        + " to " + targetPackage.getName(),
                "subscription_package_upgrade",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(SubscriptionResponse.from(saved)));
    }

    /**
     * Tenant-facing subscription payment. Lets a SACCO administrator pay their own subscription
     * balance by mobile money without needing a platform administrator. Reuses
     * the same payment application logic as the platform recording endpoint. The caller must own
     * the subscription's tenant and hold tenants:manage (platform admins may act for any tenant).
     */
    ResponseEntity<?> paySubscriptionSelf(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String subscriptionId,
            @Valid @RequestBody RecordSubscriptionPaymentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return subscriptionRepository.findById(subscriptionId)
                .<ResponseEntity<?>>map(subscription -> {
                    boolean platform = authService.isPlatform(currentSession.user());
                    if (!platform && !subscription.getTenantId().equals(currentSession.user().getTenantId())) {
                        return tenantAccessDenied();
                    }
                    if (!platform && !authService.hasPermission(currentSession.user(), "tenants:manage")) {
                        return authService.permissionRequired("tenants:manage");
                    }
                    return createPayment(subscription, body, currentSession, request);
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "Subscription not found.")));
    }

    ResponseEntity<?> receiveSubscriptionCallback(
            @Valid @RequestBody SubscriptionPaymentCallbackRequest body,
            HttpServletRequest request) {
        String tenantId = body.tenantId().trim();
        String externalReference = body.externalReference().trim();
        Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "TENANT_NOT_FOUND", "SACCO was not found for this subscription payment callback."));
        }

        Subscription subscription = subscriptionRepository.findFirstByTenantIdOrderByCreatedAtDesc(tenantId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "No subscription exists for this SACCO."));
        }
        SubscriptionPayment existing = paymentRepository.findByExternalReferenceIgnoreCase(externalReference).orElse(null);
        if (existing != null) {
            return ResponseEntity.ok(ApiResponse.of(new SubscriptionPaymentResult(
                    SubscriptionResponse.from(subscription),
                    SubscriptionPaymentResponse.from(existing),
                    true)));
        }

        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_AMOUNT", "Subscription callback amount must be greater than zero."));
        }
        subscriptionService.refreshBilling(subscription);
        BigDecimal due = Money.normalize(subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO));
        if (subscriptionService.requiresFullPayment(subscription) && amount.compareTo(due) != 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FULL_PAYMENT_REQUIRED", "Fixed annual packages must be paid in one full payment of the outstanding balance."));
        }
        Instant receivedAt = body.receivedAt() == null ? Instant.now() : body.receivedAt();
        if (periodService.isClosed(tenantId, receivedAt)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Cannot post subscription payment callback into a closed accounting period."));
        }
        ResponseEntity<?> idempotencyConflict = reserveSubscriptionReference(subscription, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        SubscriptionPayment payment = paymentRepository.save(new SubscriptionPayment(
                "subscription_payment_" + UUID.randomUUID(),
                subscription.getId(),
                tenantId,
                amount,
                body.provider() == null || body.provider().isBlank() ? "mobile_money" : "mobile_money:" + body.provider().trim(),
                externalReference,
                receivedAt,
                SYSTEM_USER_ID));
        subscription.recordPayment(amount, renewalExpiry(subscription));
        Subscription savedSubscription = subscriptionRepository.save(subscription);
        if ("active".equals(savedSubscription.getStatus()) && "pending_self_registration".equals(tenant.getStatus())) {
            tenant.updateStatus("pending_review");
            tenantRepository.save(tenant);
        }
        notifySubscriptionPayment(savedSubscription, payment);
        auditService.record(
                tenantId,
                null,
                "Posted mobile-money subscription callback " + externalReference,
                "subscription",
                savedSubscription.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new SubscriptionPaymentResult(
                SubscriptionResponse.from(savedSubscription),
                SubscriptionPaymentResponse.from(payment),
                false)));
    }

    private ResponseEntity<?> createPayment(
            Subscription subscription,
            RecordSubscriptionPaymentRequest body,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        subscriptionService.refreshBilling(subscription);
        BigDecimal due = Money.normalize(subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO));
        BigDecimal amount = paymentAmountFor(subscription, body, due);
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_AMOUNT", "Payment amount must be greater than zero."));
        }
        if (subscriptionService.requiresFullPayment(subscription) && amount.compareTo(due) != 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FULL_PAYMENT_REQUIRED", "Fixed annual packages must be paid in one full payment of the outstanding balance."));
        }

        Instant receivedAt = body.receivedAt() == null ? Instant.now() : body.receivedAt();
        if (periodService.isClosed(subscription.getTenantId(), receivedAt)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Cannot record subscription payments in a closed accounting period."));
        }

        String channel = body.channel() == null || body.channel().isBlank() ? "manual" : body.channel().trim();
        if (!PAYMENT_CHANNELS.contains(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_CHANNEL", "Unsupported subscription payment channel."));
        }

        String externalReference = body.externalReference() == null || body.externalReference().isBlank()
                ? "SUB-" + UUID.randomUUID()
                : body.externalReference().trim();
        SubscriptionPayment existing = paymentRepository.findByExternalReferenceIgnoreCase(externalReference).orElse(null);
        if (existing != null) {
            if (!subscription.getId().equals(existing.getSubscriptionId())
                    || !subscription.getTenantId().equals(existing.getTenantId())
                    || amount.compareTo(existing.getAmount()) != 0 || !channel.equals(existing.getChannel())) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                        409, "SUBSCRIPTION_PAYMENT_REFERENCE_EXISTS", "That receipt reference belongs to a different payment."));
            }
            return ResponseEntity.ok(ApiResponse.of(new SubscriptionPaymentResult(
                    SubscriptionResponse.from(subscription),
                    SubscriptionPaymentResponse.from(existing),
                    true)));
        }
        ResponseEntity<?> idempotencyConflict = reserveSubscriptionReference(subscription, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        SubscriptionPayment payment = paymentRepository.save(new SubscriptionPayment(
                "subscription_payment_" + UUID.randomUUID(),
                subscription.getId(),
                subscription.getTenantId(),
                amount,
                channel,
                externalReference,
                receivedAt,
                currentSession.user().getId()));
        subscription.recordPayment(amount, renewalExpiry(subscription));
        Subscription savedSubscription = subscriptionRepository.save(subscription);
        notifySubscriptionPayment(savedSubscription, payment);
        auditService.record(
                savedSubscription.getTenantId(),
                currentSession.user(),
                "Recorded subscription payment " + payment.getExternalReference(),
                "subscription",
                savedSubscription.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new SubscriptionPaymentResult(
                SubscriptionResponse.from(savedSubscription),
                SubscriptionPaymentResponse.from(payment),
                false)));
    }

    record ExtendTrialRequest(@NotNull Integer days, @NotBlank String reason) {
    }

    record UpgradeSubscriptionRequest(@NotBlank String packageId) {
    }

    record UpdateSubscriptionPackageRequest(
            @NotBlank String name,
            @NotNull BigDecimal price,
            @NotBlank String billingPeriod,
            @NotNull Integer minMembers,
            @NotNull Integer memberLimit,
            @NotBlank String tierLabel,
            @NotNull Integer userLimit,
            @NotNull Integer branchLimit,
            @NotBlank String modules,
            @NotBlank String status) {
    }

    private BigDecimal paymentAmountFor(Subscription subscription, RecordSubscriptionPaymentRequest body, BigDecimal due) {
        String paymentMode = body.paymentMode() == null || body.paymentMode().isBlank()
                ? "group"
                : body.paymentMode().trim();
        if ("per_member".equals(paymentMode) && subscription.getUnitPrice() != null) {
            int memberSlots = body.memberSlots() == null ? 1 : Math.max(1, body.memberSlots());
            return Money.normalize(subscription.getUnitPrice().multiply(BigDecimal.valueOf(memberSlots)).min(due));
        }
        return body.amount() == null ? due : Money.normalize(body.amount());
    }

    /**
     * Computes the new expiry on renewal from the package billing period (monthly vs annual). Renewing
     * while still active stacks onto the remaining term; renewing after lapse starts from today.
     */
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

    private ResponseEntity<?> reserveSubscriptionReference(Subscription subscription, String externalReference) {
        boolean reserved = idempotencyGuard.reserve("subscription-payment", externalReference);
        if (reserved) {
            return null;
        }
        SubscriptionPayment existing = paymentRepository.findByExternalReferenceIgnoreCase(externalReference).orElse(null);
        if (existing != null) {
            return ResponseEntity.ok(ApiResponse.of(new SubscriptionPaymentResult(
                    SubscriptionResponse.from(subscription),
                    SubscriptionPaymentResponse.from(existing),
                    true)));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "PAYMENT_ALREADY_PROCESSING",
                        "A subscription payment with that reference is already being processed."));
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user()) && (requestedTenantId == null || requestedTenantId.isBlank())) {
            return null;
        }
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!authService.isPlatform(currentSession.user()) && !tenantId.equals(currentSession.user().getTenantId())) return null;
        return tenantId;
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access subscriptions for another tenant."));
    }

    private void notifySubscriptionPayment(Subscription subscription, SubscriptionPayment payment) {
        SaccoContact contact = saccoContactLookup.findByTenantId(subscription.getTenantId()).orElse(null);
        if (contact == null) return;
        String saccoName = contact.legalName();
        notificationService.notifySaccoContact(
                subscription.getTenantId(),
                "subscription_payment_confirmed",
                "Subscription payment confirmed",
                "Tereka Online received subscription payment " + payment.getExternalReference()
                        + " for " + saccoName + ". Access is " + subscription.getStatus().replace('_', ' ') + ".",
                "subscription",
                subscription.getId(),
                contact.phone(),
                contact.email());
    }

    record RecordSubscriptionPaymentRequest(
            BigDecimal amount,
            String channel,
            String paymentMode,
            Integer memberSlots,
            String externalReference,
            Instant receivedAt) {
    }

    record SubscriptionPaymentCallbackRequest(
            @NotBlank String tenantId,
            @NotNull BigDecimal amount,
            @NotBlank String externalReference,
            String provider,
            Instant receivedAt) {
    }
}
