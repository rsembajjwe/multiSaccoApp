package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberSubscriptionRepository;
import com.methaltech.sacco.member.MemberSubscriptionService;
import com.methaltech.sacco.notification.MemberSmsWalletService;
import com.methaltech.sacco.notification.SmsWalletService;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

class PesapalMemberPurchaseServiceTest {
    private final PesapalMemberPurchaseOrderRepository orders = mock(PesapalMemberPurchaseOrderRepository.class);
    private final PesapalGatewayClient gateway = mock(PesapalGatewayClient.class);
    private final MemberSubscriptionService subscriptions = mock(MemberSubscriptionService.class);
    private final MemberSubscriptionRepository subscriptionRepository = mock(MemberSubscriptionRepository.class);
    private final MemberSmsWalletService memberSmsWallet = mock(MemberSmsWalletService.class);
    private final SmsWalletService saccoSmsWallet = mock(SmsWalletService.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final TenantService tenants = mock(TenantService.class);
    private final PesapalMemberPurchaseService service = new PesapalMemberPurchaseService(
            orders, gateway, subscriptions, subscriptionRepository, memberSmsWallet, saccoSmsWallet, transactions, tenants);

    @BeforeEach
    void setUp() {
        when(orders.save(any(PesapalMemberPurchaseOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsPersonalSmsCheckoutForSelectedBeneficiary() {
        Member beneficiary = mock(Member.class);
        when(beneficiary.getId()).thenReturn("member_two");
        when(beneficiary.getMembershipNo()).thenReturn("GREE-0002");
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenant.abbreviation()).thenReturn("GREE");
        when(tenants.findById("tenant_green")).thenReturn(Optional.of(tenant));
        when(memberSmsWallet.amountFor(20)).thenReturn(BigDecimal.valueOf(700));
        when(gateway.submitOrder(any())).thenReturn(new PesapalGatewayClient.SubmitOrderResult(
                "tracking-1", "ignored-by-service", "https://pay.test/order"));

        var result = service.create(beneficiary, "tenant_green",
                new PesapalMemberPurchaseService.PurchaseRequest("member_sms", 20, "GREE-0002", null, null),
                "key-1", "member", "member_one", "Amina Kato", "amina@example.com", "+256700000001");

        assertThat(result.purchaseType()).isEqualTo("member_sms");
        assertThat(result.beneficiaryMemberId()).isEqualTo("member_two");
        assertThat(result.smsCount()).isEqualTo(20);
        assertThat(result.amount()).isEqualByComparingTo("700");
        assertThat(result.status()).isEqualTo("pending");
        assertThat(result.redirectUrl()).isEqualTo("https://pay.test/order");
        verify(memberSmsWallet).amountFor(20);
        verify(gateway).submitOrder(argThat(order -> order.description().equals("Tereka GREE GREE-0002 SMS 20")));
        assertThat(result.merchantReference()).matches("TPM-GREE-GREE-0002-[a-f0-9]{24}");
    }

    @Test
    void narrationKeepsLongMembershipNumberInDescriptionAndReferenceWithinLimit() {
        String saccoId = "S".repeat(16);
        String memberId = "M".repeat(64);
        assertThat(PesapalPaymentNarration.description(saccoId, memberId, "SMS 2147483647"))
                .hasSizeLessThanOrEqualTo(100).contains(saccoId, memberId);
        assertThat(PesapalPaymentNarration.reference("TPM", saccoId, memberId))
                .matches("TPM-" + saccoId + "-[a-f0-9]{24}");
    }
}
