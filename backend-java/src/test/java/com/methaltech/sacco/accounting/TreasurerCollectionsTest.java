package com.methaltech.sacco.accounting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.config.IdempotencyGuard;
import com.methaltech.sacco.finance.FinancialProductSourceService;
import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.finance.PrepaidSharePostingJob;
import com.methaltech.sacco.finance.SharePurchaseService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberNameView;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.tenant.TenantRepository;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class TreasurerCollectionsTest {
    private static final String AUTH = "Bearer fixture";
    private static final String TENANT = "tenant-a";
    private static final String REFERENCE = "SC-fixture-0001";
    @Mock private AuthService auth;
    @Mock private User user;
    @Mock private Member member;
    @Mock private MemberRepository members;
    @Mock private BranchRepository branches;
    @Mock private Branch branch;
    @Mock private TenantRepository tenantRepository;
    @Mock private TenantService tenants;
    @Mock private TenantResponse tenant;
    @Mock private FinancialProductSourceService products;
    @Mock private com.methaltech.sacco.finance.SharePurchaseService sharePurchases;
    @Mock private PrepaidSharePostingJob prepaidSharePosting;
    @Mock private FinancialProductSetupService setup;
    @Mock private SubscriptionAccessService access;
    @Mock private RelworxMobileMoneyProvider relworx;
    @Mock private MobileMoneyProviderRouter legacyProviders;
    @Mock private MobileMoneyProvider recordedProvider;
    @Mock private MobileMoneyCallbackRepository callbacks;
    @Mock private IdempotencyGuard idempotency;
    @Mock private MobileMoneyPaymentRequestRepository requests;
    @Mock private AuditService audit;
    @Mock private ObjectMapper objectMapper;
    @Mock private HttpServletRequest servletRequest;
    @InjectMocks private MobileMoneyController controller;

    @BeforeEach
    void session() {
        org.mockito.Mockito.lenient().when(auth.currentSession(AUTH)).thenReturn(new AuthService.CurrentSession(null, user));
        org.mockito.Mockito.lenient().when(user.getTenantId()).thenReturn(TENANT);
    }

    @Test
    void usesVerifiedRelworxAndPreservesTheSelectedFund() {
        memberInTenant();
        when(member.getId()).thenReturn("member-1");
        when(member.getMembershipNo()).thenReturn("TEST-001");
        when(member.getStatus()).thenReturn("active");
        when(products.contributionOptions(TENANT)).thenReturn(List.of(
                new FinancialProductSourceService.ContributionOption("development_contribution", "Development", "savings")));
        when(access.memberDepositAccess(member)).thenReturn(
                new SubscriptionAccessService.MemberDepositAccess(true, null, null, 1, 1));
        when(setup.isConfirmed(TENANT)).thenReturn(true);
        when(tenants.findById(TENANT)).thenReturn(Optional.of(tenant));
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);
        when(tenant.currencyCode()).thenReturn("UGX");
        when(relworx.enabled(TENANT)).thenReturn(true);
        when(relworx.requestPayment(any())).thenReturn(new MobileMoneyPaymentResult(
                "request-1", TENANT, "member-1", "development_contribution", BigDecimal.valueOf(5000),
                "UGX", "relworx", REFERENCE, "provider-1", "pending_provider_callback", "Waiting", null, true, Instant.now()));
        when(requests.save(any())).thenAnswer(call -> call.getArgument(0));

        assertEquals(202, controller.requestStaffCollection(AUTH, request(), servletRequest).getStatusCode().value());
        var sent = ArgumentCaptor.forClass(MobileMoneyPaymentRequest.class);
        verify(relworx).requestPayment(sent.capture());
        assertEquals("development_contribution", sent.getValue().purpose());
        assertEquals("+256700940858", sent.getValue().payerPhone());
        verifyNoInteractions(legacyProviders);
    }

    @Test
    void preservesMultipleShareTermsOnTheProviderRequest() {
        memberInTenant();
        when(member.getId()).thenReturn("member-1");
        when(member.getMembershipNo()).thenReturn("TEST-001");
        when(member.getStatus()).thenReturn("active");
        when(products.contributionOptions(TENANT)).thenReturn(List.of(
                new FinancialProductSourceService.ContributionOption("share_purchase", "Ordinary Shares", "shares")));
        when(access.memberDepositAccess(member)).thenReturn(
                new SubscriptionAccessService.MemberDepositAccess(true, null, null, 1, 1));
        when(setup.isConfirmed(TENANT)).thenReturn(true);
        when(tenants.findById(TENANT)).thenReturn(Optional.of(tenant));
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);
        when(tenant.currencyCode()).thenReturn("UGX");
        when(relworx.enabled(TENANT)).thenReturn(true);
        when(sharePurchases.depositTerms(TENANT, "share_purchase", new BigDecimal("10000.00")))
                .thenReturn(new SharePurchaseService.DepositTerms(BigDecimal.valueOf(5_000), 2));
        when(relworx.requestPayment(any())).thenReturn(new MobileMoneyPaymentResult(
                "request-shares", TENANT, "member-1", "share_purchase", BigDecimal.valueOf(10_000),
                "UGX", "relworx", REFERENCE, "provider-shares", "pending_provider_callback", "Waiting", null, true,
                Instant.now()));
        when(requests.save(any())).thenAnswer(call -> call.getArgument(0));

        var body = new MobileMoneyController.StaffCollectionRequest("member-1", "share_purchase", null,
                BigDecimal.valueOf(10_000), "airtel", "0700940858", REFERENCE);
        assertEquals(202, controller.requestStaffCollection(AUTH, body, servletRequest).getStatusCode().value());

        var saved = ArgumentCaptor.forClass(MobileMoneyPaymentRequestEntity.class);
        verify(requests).save(saved.capture());
        assertEquals(2, saved.getValue().getShareUnits());
        assertEquals(0, saved.getValue().getShareUnitPrice().compareTo(BigDecimal.valueOf(5_000)));
    }

    @Test
    void providerConfirmedMultipleSharesAreScheduledAndTodaysSharePosts() {
        var payment = MobileMoneyPaymentRequestEntity.from(new MobileMoneyPaymentResult(
                "request-shares", TENANT, "member-1", "share_purchase", new BigDecimal("10000.00"),
                "UGX", "mtn", REFERENCE, "provider-shares", "paid_pending_callback", "Paid", null, true,
                Instant.now()), null, "+256700940858", "{}");
        payment.recordShareDeposit(new BigDecimal("5000.00"), 2);
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Kampala"));
        var quote = new SharePurchaseService.DepositQuote(today, "share_purchase", new BigDecimal("10000.00"),
                new BigDecimal("5000.00"), 2,
                List.of(new SharePurchaseService.DepositSlot(today),
                        new SharePurchaseService.DepositSlot(today.plusDays(1))), "f".repeat(64));
        var receipt = new SharePurchaseService.DepositReceipt(REFERENCE, "member-1", "share_purchase",
                new BigDecimal("10000.00"), new BigDecimal("5000.00"), 2, today, today.plusDays(1),
                "mobile_money", "request-shares");

        when(callbacks.findByTenantIdAndExternalReferenceIgnoreCase(TENANT, REFERENCE)).thenReturn(Optional.empty());
        when(legacyProviders.resolveRecordedProvider("mtn")).thenReturn(recordedProvider);
        when(recordedProvider.normalizeProvider("mtn")).thenReturn("mtn");
        when(requests.findByTenantIdAndExternalReferenceIgnoreCase(TENANT, REFERENCE)).thenReturn(Optional.of(payment));
        when(members.findById("member-1")).thenReturn(Optional.of(member));
        when(members.lockWithdrawalMember("member-1", TENANT)).thenReturn(Optional.of(member));
        when(member.getId()).thenReturn("member-1");
        when(member.getTenantId()).thenReturn(TENANT);
        when(member.getStatus()).thenReturn("active");
        when(access.memberDepositAccess(member)).thenReturn(
                new SubscriptionAccessService.MemberDepositAccess(true, null, null, 1, 1));
        when(sharePurchases.isSharePurpose(TENANT, "share_purchase")).thenReturn(true);
        when(idempotency.reserve("mobile-money-callback:" + TENANT, REFERENCE)).thenReturn(true);
        when(sharePurchases.quoteFundedDeposit(TENANT, "member-1", "share_purchase",
                new BigDecimal("10000.00"), new BigDecimal("5000.00"), 2)).thenReturn(quote);
        when(sharePurchases.receipt(TENANT, REFERENCE, "member-1", "share_purchase",
                new BigDecimal("10000.00"), "mobile_money")).thenReturn(null, receipt);
        when(sharePurchases.reserveReceipt(TENANT, REFERENCE, "member-1", quote,
                "mobile_money", "request-shares")).thenReturn(true);
        when(prepaidSharePosting.postDueSharesNow(TENANT, "member-1")).thenReturn(1);
        when(callbacks.save(any())).thenAnswer(call -> call.getArgument(0));
        when(requests.save(any())).thenAnswer(call -> call.getArgument(0));

        var body = new MobileMoneyController.MobileMoneyCallbackRequest(TENANT, "member-1", null, null,
                "share_purchase", new BigDecimal("10000.00"), REFERENCE, "mtn", Map.of("status", "paid"));
        assertEquals(201, controller.receiveCallback(body).getStatusCode().value());
        verify(sharePurchases, times(2)).recordFundedSlot(
                org.mockito.ArgumentMatchers.eq(TENANT), org.mockito.ArgumentMatchers.eq("member-1"),
                org.mockito.ArgumentMatchers.eq(REFERENCE), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(quote),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("mobile_money"), org.mockito.ArgumentMatchers.eq("request-shares"));
        verify(prepaidSharePosting).postDueSharesNow(TENANT, "member-1");
        assertEquals("posted", payment.getStatus());
    }

    @Test
    void rejectsMembersOutsideTheTreasurersBranch() {
        memberInTenant();
        when(user.getId()).thenReturn("staff-1");
        when(member.getBranchId()).thenReturn("branch-2");
        when(branch.getId()).thenReturn("branch-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(TENANT, "staff-1")).thenReturn(List.of(branch));

        assertEquals(404, controller.requestStaffCollection(AUTH, request(), servletRequest).getStatusCode().value());
        verifyNoInteractions(relworx, legacyProviders);
    }

    @Test
    void cannotRefreshAnotherSaccoByPassingItsTenantId() {
        when(auth.hasPermission(user, "accounting:view")).thenReturn(true);
        var foreign = org.mockito.Mockito.mock(MobileMoneyPaymentRequestEntity.class);
        when(foreign.getTenantId()).thenReturn("tenant-b");
        when(requests.lockById("foreign")).thenReturn(Optional.of(foreign));
        assertEquals(403, controller.refreshProviderStatus(AUTH, "foreign", "tenant-b").getStatusCode().value());
        verifyNoInteractions(relworx, legacyProviders);
    }

    @Test
    void listsTheMemberNameWithEachMobileMoneyRequest() {
        when(auth.hasPermission(user, "accounting:view")).thenReturn(true);
        when(user.getId()).thenReturn("staff-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(TENANT, "staff-1"))
                .thenReturn(List.of());
        var payment = MobileMoneyPaymentRequestEntity.from(new MobileMoneyPaymentResult(
                "request-list", TENANT, "member-1", "development_contribution", BigDecimal.valueOf(5000),
                "UGX", "relworx", "MM-LIST-1", "provider-list-1", "posted", "Posted", null, true,
                Instant.now()), null, "+256700940858", "{}");
        when(requests.findByTenantIdOrderByRequestedAtDesc(TENANT)).thenReturn(List.of(payment));
        MemberNameView memberName = org.mockito.Mockito.mock(MemberNameView.class);
        when(memberName.getId()).thenReturn("member-1");
        when(memberName.getFullName()).thenReturn("Amina Nakitende");
        when(members.findNamesByTenantIdAndIds(TENANT, List.of("member-1"))).thenReturn(List.of(memberName));

        var response = controller.listPaymentRequests(AUTH, null);

        assertEquals(200, response.getStatusCode().value());
        @SuppressWarnings("unchecked")
        var rows = (List<MobileMoneyPaymentRequestResponse>) ((ApiResponse<?>) response.getBody()).data();
        assertEquals("Amina Nakitende", rows.get(0).memberName());
    }

    private void memberInTenant() {
        when(auth.isTreasurer(user)).thenReturn(true);
        when(auth.hasPermission(user, "transactions:create")).thenReturn(true);
        when(members.findById("member-1")).thenReturn(Optional.of(member));
        when(member.getTenantId()).thenReturn(TENANT);
    }

    private MobileMoneyController.StaffCollectionRequest request() {
        return new MobileMoneyController.StaffCollectionRequest("member-1", "development_contribution", null,
                BigDecimal.valueOf(5000), "airtel", "0700940858", REFERENCE);
    }
}
