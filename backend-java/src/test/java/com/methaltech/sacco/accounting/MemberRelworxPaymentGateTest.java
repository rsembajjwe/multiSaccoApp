package com.methaltech.sacco.accounting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.finance.FinancialProductSourceService;
import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberAuthService;
import com.methaltech.sacco.member.MemberSubscriptionService;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.tenant.TenantRepository;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class MemberRelworxPaymentGateTest {
    private static final String SACCO = "tenant_hoima";
    private static final String AUTH = "member-session";

    @Mock private MemberAuthService sessions;
    @Mock private Member member;
    @Mock private TenantService tenants;
    @Mock private TenantRepository tenantRepository;
    @Mock private TenantResponse tenant;
    @Mock private MemberSubscriptionService subscriptions;
    @Mock private SubscriptionAccessService deposits;
    @Mock private FinancialProductSourceService products;
    @Mock private com.methaltech.sacco.finance.SharePurchaseService sharePurchases;
    @Mock private FinancialProductSetupService setup;
    @Mock private MobileMoneyPaymentRequestRepository requests;
    @Mock private MobileMoneyProviderRouter providers;
    @Mock private RelworxMobileMoneyProvider relworx;
    @InjectMocks private MobileMoneyController controller;

    @Test
    void legacyFlagDoesNotExposeNetworksWithoutRelworx() {
        ReflectionTestUtils.setField(controller, "mobileMoneyPaymentsEnabled", true);
        when(sessions.currentSession(AUTH)).thenReturn(new MemberAuthService.CurrentMemberSession(null, member));
        when(member.getTenantId()).thenReturn(SACCO);

        assertEquals(ApiResponse.of(Map.of("networks", List.of(), "funds", List.of())),
                controller.paymentOptions(AUTH).getBody());
        verifyNoInteractions(providers, tenants, products);
    }

    @Test
    void directRequestCannotUseLegacyFallbackWithoutRelworx() {
        ReflectionTestUtils.setField(controller, "mobileMoneyPaymentsEnabled", true);
        when(sessions.currentSession(AUTH)).thenReturn(new MemberAuthService.CurrentMemberSession(null, member));
        when(member.getTenantId()).thenReturn(SACCO);
        when(member.getStatus()).thenReturn("active");
        when(providers.recognizesNetwork("mtn")).thenReturn(true);
        when(setup.isConfirmed(SACCO)).thenReturn(true);
        when(tenants.findById(SACCO)).thenReturn(Optional.of(tenant));
        when(tenant.mobileMoneyCollectionAvailable()).thenReturn(true);
        when(subscriptions.accessFor(member)).thenReturn(
                new MemberSubscriptionService.MemberAppAccess(true, null, null, null));
        when(deposits.memberDepositAccess(member)).thenReturn(
                new SubscriptionAccessService.MemberDepositAccess(true, null, null, 1, 1));

        var request = new MobileMoneyController.MemberPaymentRequest(null, "savings_deposit",
                BigDecimal.valueOf(1_000), "0772123456", null, "mtn", null);

        assertEquals(503, controller.requestPayment(AUTH, request).getStatusCode().value());
        org.mockito.Mockito.verify(relworx, org.mockito.Mockito.never()).requestPayment(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(providers, org.mockito.Mockito.never()).resolve("mtn");
    }

    @Test
    void incompleteSaccoSetupBlocksNewMemberDepositBeforeSendingPaymentRequest() {
        when(sessions.currentSession(AUTH)).thenReturn(new MemberAuthService.CurrentMemberSession(null, member));
        when(member.getTenantId()).thenReturn(SACCO);
        when(member.getStatus()).thenReturn("active");
        when(providers.recognizesNetwork("mtn")).thenReturn(true);
        var request = new MobileMoneyController.MemberPaymentRequest(null, "savings_deposit",
                BigDecimal.valueOf(1_000), "0772123456", null, "mtn", null);

        assertEquals(409, controller.requestPayment(AUTH, request).getStatusCode().value());
        verifyNoInteractions(relworx, requests);
    }
}
