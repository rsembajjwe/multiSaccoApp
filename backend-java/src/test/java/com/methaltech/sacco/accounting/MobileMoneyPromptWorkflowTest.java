package com.methaltech.sacco.accounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberAuthService;
import com.methaltech.sacco.member.MemberSubscription;
import com.methaltech.sacco.member.MemberSubscriptionRepository;
import com.methaltech.sacco.member.MemberSubscriptionService;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.notification.SmsWalletService;
import com.methaltech.sacco.notification.MemberSmsWalletService;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.subscription.SubscriptionService;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MobileMoneyPromptWorkflowTest {
    private static final String STAFF_TOKEN = "Bearer staff";
    private static final String MEMBER_TOKEN = "Bearer member";
    private static final String TENANT_ID = "tenant-one";

    @Mock private AuthService auth;
    @Mock private MemberAuthService memberAuth;
    @Mock private User user;
    @Mock private Member member;
    @Mock private MemberRepository members;
    @Mock private TenantService tenants;
    @Mock private TenantResponse tenant;
    @Mock private MobileMoneyProviderRouter router;
    @Mock private MobileMoneyProvider provider;
    @Mock private MobileMoneyPaymentRequestRepository requests;
    @Mock private MemberSubscriptionRepository memberSubscriptions;
    @Mock private MemberSubscriptionService memberSubscriptionService;
    @Mock private SubscriptionAccessService depositAccess;
    @Mock private FinancialProductSetupService setup;
    @Mock private SubscriptionRepository subscriptions;
    @Mock private SubscriptionService subscriptionService;
    @Mock private SmsWalletService smsWallet;
    @Mock private MemberSmsWalletService memberSmsWallet;
    @Mock private AuditService audit;
    @Mock private ObjectMapper objectMapper;
    @Mock private HttpServletRequest servletRequest;
    @InjectMocks private MobileMoneyController controller;

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(controller, "mobileMoneyPaymentsEnabled", true);
        when(auth.currentSession(STAFF_TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(memberAuth.currentSession(MEMBER_TOKEN)).thenReturn(new MemberAuthService.CurrentMemberSession(null, member));
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(memberAuth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(auth.permissionRequired(anyString())).thenReturn(ResponseEntity.status(403).build());
        when(user.getId()).thenReturn("staff-1");
        when(user.getTenantId()).thenReturn(TENANT_ID);
        when(member.getId()).thenReturn("member-1");
        when(member.getTenantId()).thenReturn(TENANT_ID);
        when(member.getMembershipNo()).thenReturn("ONE-0001");
        when(member.getFullName()).thenReturn("Member One");
        when(member.getPhone()).thenReturn("+256772123456");
        when(member.getStatus()).thenReturn("active");
        when(router.recognizesNetwork("mtn")).thenReturn(true);
        when(router.resolve("mtn")).thenReturn(provider);
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);
        when(tenant.currencyCode()).thenReturn("UGX");
        when(tenant.abbreviation()).thenReturn("ONE");
        when(requests.save(any(MobileMoneyPaymentRequestEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        when(servletRequest.getRemoteAddr()).thenReturn("127.0.0.1");
    }

    @Test
    void staffMemberPromptValidatesPurposePermissionMemberScopeAndPaymentState() {
        var invalidPurpose = staffMember("member-1", null, "loan_repayment", BigDecimal.TEN,
                "+256772123456", "STAFF-001", "mtn");
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, invalidPurpose, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        var savings = staffMember("member-1", null, "savings_deposit", new BigDecimal("5000"),
                "+256772123456", "STAFF-002", "mtn");
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.hasPermission(user, "transactions:create")).thenReturn(true);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN,
                staffMember("member-1", null, "savings_deposit", BigDecimal.TEN,
                        "+256772123456", "STAFF-003", ""), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN,
                staffMember("member-1", null, "savings_deposit", BigDecimal.TEN,
                        "+256772123456", "STAFF-004", "airtel"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(members.findById("member-1")).thenReturn(Optional.empty());
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(members.findById("member-1")).thenReturn(Optional.of(member));
        when(member.getTenantId()).thenReturn("tenant-other");
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        when(member.getTenantId()).thenReturn(TENANT_ID);

        when(member.getStatus()).thenReturn("pending_approval");
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        when(member.getStatus()).thenReturn("active");

        when(setup.isConfirmed(TENANT_ID)).thenReturn(false);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(setup.isConfirmed(TENANT_ID)).thenReturn(true);
        when(depositAccess.memberDepositAccess(member)).thenReturn(
                new SubscriptionAccessService.MemberDepositAccess(false, "SUBSCRIPTION_REQUIRED", "Renew first", 0, 1));
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, savings, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void staffMemberPromptHandlesMembershipBalancePhoneCollectionReferenceAndProvider() {
        when(auth.hasPermission(user, "member-subscription:prompt")).thenReturn(true);
        when(members.findById("member-1")).thenReturn(Optional.of(member));
        MemberSubscription membership = new MemberSubscription(
                "membership-1", TENANT_ID, "member-1", "Annual access", new BigDecimal("10000"),
                "annual", LocalDate.now(), LocalDate.now().plusYears(1));
        when(memberSubscriptionService.ensureMandatorySubscription(member)).thenReturn(membership);
        var body = staffMember("member-1", null, "membership_dues", BigDecimal.ONE,
                null, "DUES-001", "mtn");

        when(member.getPhone()).thenReturn(null);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        when(member.getPhone()).thenReturn("+256772123456");

        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(false);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);

        when(requests.existsByTenantIdAndExternalReferenceIgnoreCase(TENANT_ID, "DUES-001")).thenReturn(true);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        when(requests.existsByTenantIdAndExternalReferenceIgnoreCase(TENANT_ID, "DUES-001")).thenReturn(false);

        when(provider.requestPayment(any())).thenThrow(new MobileMoneyProviderException("Provider unavailable"));
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);

        doReturn(result("membership_dues", new BigDecimal("10000"), "DUES-001", "member-1"))
                .when(provider).requestPayment(any());
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);

        MemberSubscription paid = new MemberSubscription(
                "membership-paid", TENANT_ID, "member-1", "Annual access", BigDecimal.ZERO,
                "annual", LocalDate.now(), LocalDate.now().plusYears(1));
        when(memberSubscriptionService.ensureMandatorySubscription(member)).thenReturn(paid);
        assertThat(controller.requestStaffMemberPayment(STAFF_TOKEN,
                staffMember("member-1", null, "membership_dues", BigDecimal.ONE,
                        "+256772123456", "DUES-PAID", "mtn"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void saccoSubscriptionPromptEnforcesBillingPhoneCollectionAndIdempotency() {
        when(auth.hasPermission(user, "subscriptions:manage")).thenReturn(true);
        Subscription subscription = subscription();
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(Optional.of(subscription));
        when(provider.requestPayment(any())).thenReturn(
                result("platform_fee", new BigDecimal("100000"), "SUB-001", ""));

        var body = new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(
                null, null, "+256772123456", "SUB-001", "mtn", Map.of());
        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);

        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(Optional.empty());
        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN, body, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(TENANT_ID)).thenReturn(Optional.of(subscription));

        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN,
                new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(null, BigDecimal.ZERO,
                        "+256772123456", "SUB-ZERO", "mtn", null), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(subscriptionService.requiresFullPayment(subscription)).thenReturn(true);
        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN,
                new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(null, new BigDecimal("50000"),
                        "+256772123456", "SUB-PART", "mtn", null), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        when(subscriptionService.requiresFullPayment(subscription)).thenReturn(false);

        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN,
                new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(null, new BigDecimal("100000"),
                        " ", "SUB-PHONE", "mtn", null), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(requests.existsByTenantIdAndExternalReferenceIgnoreCase(TENANT_ID, "SUB-DUP")).thenReturn(true);
        assertThat(controller.requestSaccoSubscriptionPayment(STAFF_TOKEN,
                new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(null, new BigDecimal("100000"),
                        "+256772123456", "SUB-DUP", "mtn", null), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void staffSmsTopUpValidatesCountRatePhoneCollectionReferenceAndProvider() {
        when(auth.hasPermission(user, "notifications:manage")).thenReturn(true);
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(0, "+256772123456", "SMS-ZERO"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(smsWallet.amountFor(10)).thenReturn(BigDecimal.ZERO);
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(10, "+256772123456", "SMS-RATE"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(smsWallet.amountFor(10)).thenReturn(new BigDecimal("1000"));
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(10, " ", "SMS-PHONE"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(false);
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(10, "+256772123456", "SMS-COLLECTION"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);

        when(requests.existsByTenantIdAndExternalReferenceIgnoreCase(TENANT_ID, "SMS-DUP")).thenReturn(true);
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(10, "+256772123456", "SMS-DUP"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(provider.requestPayment(any())).thenReturn(result("sms_topup", new BigDecimal("1000"), "SMS-OK", ""));
        assertThat(controller.requestSmsTopUpPayment(STAFF_TOKEN,
                staffSms(10, "+256772123456", "SMS-OK"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void memberSmsTopUpValidatesCountRatePhoneCollectionAndProvider() {
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(0, "+256772123456"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(memberSmsWallet.amountFor(10)).thenReturn(BigDecimal.ZERO);
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(10, "+256772123456"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(memberSmsWallet.amountFor(10)).thenReturn(new BigDecimal("1000"));
        when(member.getPhone()).thenReturn(null);
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(10, null), servletRequest).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        when(member.getPhone()).thenReturn("+256772123456");

        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(false);
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(10, null), servletRequest).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);

        when(provider.requestPayment(any())).thenThrow(new MobileMoneyProviderException("Provider unavailable"));
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(10, null), servletRequest).getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);

        doReturn(result("member_sms_topup", new BigDecimal("1000"), "MEMBER-SMS-OK", "member-1"))
                .when(provider).requestPayment(any());
        assertThat(controller.requestMemberSmsTopUpPayment(MEMBER_TOKEN,
                memberSms(10, null), servletRequest).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void promptEndpointsApplyAuthenticationAndPermissionGuards() {
        when(auth.currentSession(null)).thenReturn(null);
        when(memberAuth.currentSession(null)).thenReturn(null);
        assertThat(controller.requestStaffMemberPayment(null,
                staffMember("member-1", null, "savings_deposit", BigDecimal.ONE,
                        "+256772123456", "GUARD-001", "mtn"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.requestSaccoSubscriptionPayment(null,
                new MobileMoneyController.StaffSaccoSubscriptionPaymentRequest(null, BigDecimal.ONE,
                        "+256772123456", "GUARD-002", "mtn", null), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.requestSmsTopUpPayment(null, staffSms(1, "+256772123456", "GUARD-003"), servletRequest)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.requestMemberSmsTopUpPayment(null, memberSms(1, "+256772123456"), servletRequest)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static MobileMoneyController.StaffMemberPaymentRequest staffMember(
            String memberId, String subscriptionId, String purpose, BigDecimal amount,
            String phone, String reference, String provider) {
        return new MobileMoneyController.StaffMemberPaymentRequest(
                memberId, subscriptionId, purpose, amount, phone, reference, provider, Map.of());
    }

    private static MobileMoneyController.StaffSmsTopUpPaymentRequest staffSms(
            int count, String phone, String reference) {
        return new MobileMoneyController.StaffSmsTopUpPaymentRequest(
                null, count, phone, reference, "mtn", Map.of("source", "test"));
    }

    private static MobileMoneyController.MemberSmsTopUpPaymentRequest memberSms(int count, String phone) {
        return new MobileMoneyController.MemberSmsTopUpPaymentRequest(count, phone, "mtn", Map.of());
    }

    private static MobileMoneyPaymentResult result(String purpose, BigDecimal amount, String reference, String memberId) {
        return new MobileMoneyPaymentResult("request-1", TENANT_ID, memberId, purpose, amount,
                "UGX", "mtn", reference, "provider-1", "pending_provider_callback",
                "Waiting for provider", null, true, Instant.now());
    }

    private static Subscription subscription() {
        return new Subscription("subscription-1", TENANT_ID, "starter", "pending_payment", "INV-1",
                new BigDecimal("100000"), BigDecimal.ZERO, 20, 20, new BigDecimal("5000"),
                "starter", "Starter", "20 members", LocalDate.now().plusYears(1));
    }
}
