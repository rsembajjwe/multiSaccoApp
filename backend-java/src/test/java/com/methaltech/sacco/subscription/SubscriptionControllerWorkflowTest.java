package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.config.IdempotencyGuard;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.tenant.SaccoContact;
import com.methaltech.sacco.tenant.SaccoContactLookup;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class SubscriptionControllerWorkflowTest {
    private static final String TOKEN = "Bearer platform";
    private static final String TENANT_ID = "tenant-one";

    private final SubscriptionPackageRepository packages = mock(SubscriptionPackageRepository.class);
    private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    private final SubscriptionPaymentRepository payments = mock(SubscriptionPaymentRepository.class);
    private final SubscriptionService service = mock(SubscriptionService.class);
    private final AccountingPeriodService periods = mock(AccountingPeriodService.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final SaccoContactLookup contacts = mock(SaccoContactLookup.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final IdempotencyGuard idempotency = mock(IdempotencyGuard.class);
    private final SubscriptionController controller = new SubscriptionController(
            packages, subscriptions, payments, service, periods, auth, audit, tenants, contacts,
            notifications, idempotency);
    private final User user = mock(User.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getId()).thenReturn("platform-user");
        when(user.getTenantId()).thenReturn("tenant_platform");
        when(auth.isPlatform(user)).thenReturn(true);
        when(auth.hasPermission(user, "subscriptions:view")).thenReturn(true);
        when(auth.hasPermission(user, "subscriptions:manage")).thenReturn(true);
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(auth.permissionRequired(anyString())).thenReturn(ResponseEntity.status(403).build());
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(service.refreshBilling(any(Subscription.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(subscriptions.save(any(Subscription.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(payments.save(any(SubscriptionPayment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(packages.save(any(SubscriptionPackage.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(idempotency.reserve(eq("subscription-payment"), anyString())).thenReturn(true);
    }

    @Test
    void listsAndUpdatesPackagesWithStrictPricingAndLimitValidation() {
        SubscriptionPackage subscriptionPackage = packageMock("growth", "Growth", 100, "active");
        when(packages.findByStatusOrderByMemberLimitAsc("active")).thenReturn(List.of(subscriptionPackage));
        when(packages.findAllByOrderByMemberLimitAsc()).thenReturn(List.of(subscriptionPackage));
        when(packages.findById("growth")).thenReturn(Optional.of(subscriptionPackage));

        assertThat(controller.listPackages(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.listAllPackages(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);

        List<SubscriptionController.UpdateSubscriptionPackageRequest> invalid = List.of(
                packageUpdate(new BigDecimal("-1"), "annual", 0, 100, 2, 1, "active"),
                packageUpdate(BigDecimal.ZERO, "annual", 0, 100, 2, 1, "active"),
                packageUpdate(new BigDecimal("1"), "annual", -1, 100, 2, 1, "active"),
                packageUpdate(new BigDecimal("1"), "annual", 100, 99, 2, 1, "active"),
                packageUpdate(new BigDecimal("1"), "annual", 0, 100, 0, 1, "active"),
                packageUpdate(new BigDecimal("1"), "annual", 0, 100, 2, 0, "active"),
                packageUpdate(new BigDecimal("1"), "weekly", 0, 100, 2, 1, "active"),
                packageUpdate(new BigDecimal("1"), "annual", 0, 100, 2, 1, "retired"));
        for (var body : invalid) {
            assertThat(controller.updatePackage(TOKEN, "growth", body, request).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }

        when(packages.findById("missing")).thenReturn(Optional.empty());
        assertThat(controller.updatePackage(TOKEN, "missing",
                packageUpdate(new BigDecimal("50000"), "monthly", 0, 100, 2, 1, "active"), request)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(controller.updatePackage(TOKEN, "growth",
                packageUpdate(new BigDecimal("50000"), "monthly", 0, 100, 2, 1, "active"), request)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(subscriptionPackage).update("Growth updated", new BigDecimal("50000"), "monthly",
                0, 100, "Growth", 2, 1, "all", "active");
    }

    @Test
    void packageAdministrationRequiresPlatformPermissionAndAuthentication() {
        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.listPackages(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.isPlatform(user)).thenReturn(false);
        assertThat(controller.listAllPackages(TOKEN).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.updatePackage(TOKEN, "growth",
                packageUpdate(BigDecimal.ONE, "annual", 0, 1, 1, 1, "active"), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void extendsOnlyTrialOrExpiredSubscriptionsAndReopensSuspendedTenantReview() {
        Subscription subscription = subscription("trial", BigDecimal.ZERO);
        Tenant tenant = mock(Tenant.class);
        when(tenant.getStatus()).thenReturn("suspended");
        when(subscriptions.findById("subscription-1")).thenReturn(Optional.of(subscription));
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));

        assertThat(controller.extendTrial(TOKEN, "subscription-1",
                new SubscriptionController.ExtendTrialRequest(0, "Too short"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.extendTrial(TOKEN, "subscription-1",
                new SubscriptionController.ExtendTrialRequest(32, "Too long"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(controller.extendTrial(TOKEN, "missing",
                new SubscriptionController.ExtendTrialRequest(7, "Support"), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        Subscription active = subscription("active", new BigDecimal("100000"));
        when(subscriptions.findById("active")).thenReturn(Optional.of(active));
        assertThat(controller.extendTrial(TOKEN, "active",
                new SubscriptionController.ExtendTrialRequest(7, "Support"), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(controller.extendTrial(TOKEN, "subscription-1",
                new SubscriptionController.ExtendTrialRequest(7, " Support case "), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(tenant).updateStatus("pending_review");
        verify(tenants).save(tenant);
    }

    @Test
    void upgradesOnlyToAHigherActivePackageAndSynchronizesTheTenant() {
        Subscription subscription = subscription("active", new BigDecimal("100000"));
        SubscriptionPackage starter = packageMock("starter", "Starter", 50, "active");
        SubscriptionPackage growth = packageMock("growth", "Growth", 100, "active");
        SubscriptionPackage inactive = packageMock("inactive", "Inactive", 200, "inactive");
        Tenant tenant = mock(Tenant.class);
        when(subscriptions.findById("subscription-1")).thenReturn(Optional.of(subscription));
        when(packages.findById("starter")).thenReturn(Optional.of(starter));
        when(packages.findById("growth")).thenReturn(Optional.of(growth));
        when(packages.findById("inactive")).thenReturn(Optional.of(inactive));
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));

        assertThat(controller.upgradePackage(TOKEN, "missing",
                new SubscriptionController.UpgradeSubscriptionRequest("growth"), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.upgradePackage(TOKEN, "subscription-1",
                new SubscriptionController.UpgradeSubscriptionRequest("missing"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.upgradePackage(TOKEN, "subscription-1",
                new SubscriptionController.UpgradeSubscriptionRequest("inactive"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        SubscriptionPackage sameLimit = packageMock("same", "Same", 50, "active");
        when(packages.findById("same")).thenReturn(Optional.of(sameLimit));
        assertThat(controller.upgradePackage(TOKEN, "subscription-1",
                new SubscriptionController.UpgradeSubscriptionRequest("same"), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(controller.upgradePackage(TOKEN, "subscription-1",
                new SubscriptionController.UpgradeSubscriptionRequest("growth"), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(subscription.getPackageId()).isEqualTo("growth");
        verify(tenant).updatePackage("growth");
    }

    @Test
    void recordsPaymentsWithAmountChannelReferenceAndAccountingControls() {
        Subscription subscription = subscription("pending_payment", BigDecimal.ZERO);
        when(subscriptions.findById("subscription-1")).thenReturn(Optional.of(subscription));
        SubscriptionPackage starter = packageMock("starter", "Starter", 50, "annual");
        when(packages.findById("starter")).thenReturn(Optional.of(starter));

        assertThat(controller.recordPayment(TOKEN, "missing",
                payment(BigDecimal.TEN, "cash", "missing", null), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(BigDecimal.ZERO, "cash", "zero", null), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(service.requiresFullPayment(subscription)).thenReturn(true);
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("50000"), "cash", "partial", null), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        when(service.requiresFullPayment(subscription)).thenReturn(false);

        Instant receivedAt = Instant.parse("2026-12-01T10:00:00Z");
        when(periods.isClosed(TENANT_ID, receivedAt)).thenReturn(true);
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "closed", receivedAt), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        when(periods.isClosed(TENANT_ID, receivedAt)).thenReturn(false);
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "crypto", "bad-channel", receivedAt), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        SubscriptionPayment existing = new SubscriptionPayment("payment-1", "other-subscription", TENANT_ID,
                new BigDecimal("100000"), "cash", "existing", receivedAt, "platform-user");
        when(payments.findByExternalReferenceIgnoreCase("existing")).thenReturn(Optional.of(existing));
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "existing", receivedAt), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        SubscriptionPayment matching = new SubscriptionPayment("payment-2", "subscription-1", TENANT_ID,
                new BigDecimal("100000"), "cash", "matching", receivedAt, "platform-user");
        when(payments.findByExternalReferenceIgnoreCase("matching")).thenReturn(Optional.of(matching));
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "matching", receivedAt), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        when(idempotency.reserve("subscription-payment", "processing")).thenReturn(false);
        when(payments.findByExternalReferenceIgnoreCase("processing")).thenReturn(Optional.empty());
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "processing", receivedAt), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        Subscription fresh = subscription("pending_payment", BigDecimal.ZERO);
        when(subscriptions.findById("subscription-1")).thenReturn(Optional.of(fresh));
        when(contacts.findByTenantId(TENANT_ID))
                .thenReturn(Optional.of(new SaccoContact("One SACCO", "+256700000001", "one@example.com")));
        assertThat(controller.recordPayment(TOKEN, "subscription-1",
                new SubscriptionController.RecordSubscriptionPaymentRequest(null, null, "per_member", 20,
                        null, receivedAt), request).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(notifications).notifySaccoContact(eq(TENANT_ID), eq("subscription_payment_confirmed"),
                eq("Subscription payment confirmed"), anyString(), eq("subscription"), eq("subscription-1"),
                eq("+256700000001"), eq("one@example.com"));
    }

    @Test
    void tenantSelfPaymentEnforcesTenantOwnershipAndManagementPermission() {
        Subscription subscription = subscription("pending_payment", BigDecimal.ZERO);
        when(subscriptions.findById("subscription-1")).thenReturn(Optional.of(subscription));
        when(auth.isPlatform(user)).thenReturn(false);
        when(user.getTenantId()).thenReturn("tenant-other");
        assertThat(controller.paySubscriptionSelf(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "self-1", null), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(user.getTenantId()).thenReturn(TENANT_ID);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(false);
        assertThat(controller.paySubscriptionSelf(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "self-2", null), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.hasPermission(user, "tenants:manage")).thenReturn(true);
        assertThat(controller.paySubscriptionSelf(TOKEN, "subscription-1",
                payment(new BigDecimal("100000"), "cash", "self-3", null), request).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(controller.paySubscriptionSelf(TOKEN, "missing",
                payment(new BigDecimal("100000"), "cash", "self-4", null), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void callbackIsIdempotentAndAppliesFinancialAndTenantStateRules() {
        var body = callback(TENANT_ID, new BigDecimal("100000"), "callback-1", "mtn");
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.empty());
        assertThat(controller.receiveSubscriptionCallback(body, request).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        Tenant tenant = mock(Tenant.class);
        when(tenant.getStatus()).thenReturn("pending_self_registration");
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(Optional.empty());
        assertThat(controller.receiveSubscriptionCallback(body, request).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        Subscription subscription = subscription("pending_payment", BigDecimal.ZERO);
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(Optional.of(subscription));
        SubscriptionPayment existing = new SubscriptionPayment("payment-existing", "subscription-1", TENANT_ID,
                new BigDecimal("100000"), "mobile_money:mtn", "duplicate", Instant.now(), "system");
        when(payments.findByExternalReferenceIgnoreCase("duplicate")).thenReturn(Optional.of(existing));
        assertThat(controller.receiveSubscriptionCallback(
                callback(TENANT_ID, new BigDecimal("100000"), "duplicate", "mtn"), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(controller.receiveSubscriptionCallback(
                callback(TENANT_ID, BigDecimal.ZERO, "zero-callback", null), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(service.requiresFullPayment(subscription)).thenReturn(true);
        assertThat(controller.receiveSubscriptionCallback(
                callback(TENANT_ID, new BigDecimal("50000"), "partial-callback", "airtel"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        when(service.requiresFullPayment(subscription)).thenReturn(false);

        Instant callbackTime = Instant.parse("2026-12-05T10:00:00Z");
        when(periods.isClosed(TENANT_ID, callbackTime)).thenReturn(true);
        var closed = new SubscriptionController.SubscriptionPaymentCallbackRequest(
                TENANT_ID, new BigDecimal("100000"), "closed-callback", "mtn", callbackTime);
        assertThat(controller.receiveSubscriptionCallback(closed, request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(periods.isClosed(TENANT_ID, callbackTime)).thenReturn(false);
        when(contacts.findByTenantId(TENANT_ID)).thenReturn(Optional.empty());
        assertThat(controller.receiveSubscriptionCallback(new SubscriptionController.SubscriptionPaymentCallbackRequest(
                TENANT_ID, new BigDecimal("100000"), "success-callback", " ", callbackTime), request).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        verify(tenant).updateStatus("pending_review");
    }

    @Test
    void listsSubscriptionsAndPaymentsWithinTenantScope() {
        Subscription subscription = subscription("active", new BigDecimal("100000"));
        SubscriptionPayment payment = new SubscriptionPayment("payment-1", "subscription-1", TENANT_ID,
                new BigDecimal("100000"), "bank", "BANK-1", Instant.now(), "platform-user");
        when(subscriptions.findAllByOrderByTenantIdAscCreatedAtDesc()).thenReturn(List.of(subscription));
        when(payments.findAllByOrderByTenantIdAscReceivedAtDesc()).thenReturn(List.of(payment));
        assertThat(controller.listSubscriptions(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.listSubscriptionPayments(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        when(auth.isPlatform(user)).thenReturn(false);
        when(user.getTenantId()).thenReturn(TENANT_ID);
        when(subscriptions.findByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(List.of(subscription));
        when(payments.findByTenantIdOrderByReceivedAtDesc(TENANT_ID)).thenReturn(List.of(payment));
        assertThat(controller.listSubscriptions(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.listSubscriptionPayments(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(controller.listSubscriptions(TOKEN, "tenant-other").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.listSubscriptionPayments(TOKEN, "tenant-other").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private static Subscription subscription(String status, BigDecimal paid) {
        return new Subscription("subscription-1", TENANT_ID, "starter", status, "INV-1",
                new BigDecimal("100000"), paid, 20, 20, new BigDecimal("5000"),
                "starter", "Starter", "20 members", LocalDate.now().plusDays(10));
    }

    private static SubscriptionPackage packageMock(String id, String name, int memberLimit, String statusOrPeriod) {
        SubscriptionPackage value = mock(SubscriptionPackage.class);
        when(value.getId()).thenReturn(id);
        when(value.getName()).thenReturn(name);
        when(value.getPrice()).thenReturn(new BigDecimal("50000"));
        when(value.getBillingPeriod()).thenReturn("monthly".equals(statusOrPeriod) || "annual".equals(statusOrPeriod)
                ? statusOrPeriod : "annual");
        when(value.getMinMembers()).thenReturn(0);
        when(value.getMemberLimit()).thenReturn(memberLimit);
        when(value.getTierLabel()).thenReturn(name);
        when(value.getUserLimit()).thenReturn(4);
        when(value.getBranchLimit()).thenReturn(1);
        when(value.getModules()).thenReturn("all");
        when(value.getStatus()).thenReturn("inactive".equals(statusOrPeriod) ? "inactive" : "active");
        return value;
    }

    private static SubscriptionController.UpdateSubscriptionPackageRequest packageUpdate(
            BigDecimal price, String period, Integer minMembers, Integer memberLimit,
            Integer userLimit, Integer branchLimit, String status) {
        return new SubscriptionController.UpdateSubscriptionPackageRequest(
                "Growth updated", price, period, minMembers, memberLimit, "Growth",
                userLimit, branchLimit, "all", status);
    }

    private static SubscriptionController.RecordSubscriptionPaymentRequest payment(
            BigDecimal amount, String channel, String reference, Instant receivedAt) {
        return new SubscriptionController.RecordSubscriptionPaymentRequest(
                amount, channel, "group", null, reference, receivedAt);
    }

    private static SubscriptionController.SubscriptionPaymentCallbackRequest callback(
            String tenantId, BigDecimal amount, String reference, String provider) {
        return new SubscriptionController.SubscriptionPaymentCallbackRequest(
                tenantId, amount, reference, provider, null);
    }
}
