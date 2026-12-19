package com.methaltech.sacco.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.StaffNotificationRecipientService;
import com.methaltech.sacco.identity.StaffNotificationRecipient;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.tenant.TenantMoneyFormatter;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NotificationServiceFundDepositTest {

    @Test
    void fundDepositIncludesRequiredDetailsAndChargesSmsCredits() {
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationDeliveryRepository deliveries = mock(NotificationDeliveryRepository.class);
        NotificationTemplateRepository templates = mock(NotificationTemplateRepository.class);
        TenantService tenants = mock(TenantService.class);
        TenantMoneyFormatter money = mock(TenantMoneyFormatter.class);
        StaffNotificationRecipientService staffRecipients = mock(StaffNotificationRecipientService.class);
        NotificationChannelPreferenceService preferences = mock(NotificationChannelPreferenceService.class);
        MemberSmsWalletService wallet = mock(MemberSmsWalletService.class);
        SmsWalletService saccoWallet = mock(SmsWalletService.class);
        StaffPushNotifier push = mock(StaffPushNotifier.class);
        RecordingProvider email = new RecordingProvider("email", "member@example.com");
        RecordingProvider sms = new RecordingProvider("sms", "+256700000001");
        NotificationService service = new NotificationService(
                notifications,
                deliveries,
                templates,
                tenants,
                money,
                staffRecipients,
                preferences,
                wallet,
                saccoWallet,
                List.of(email, sms),
                push);
        Member member = mock(Member.class);
        when(member.getTenantId()).thenReturn("tenant_1");
        when(member.getId()).thenReturn("member_1");
        when(member.getFullName()).thenReturn("Amina Member");
        when(member.getEmail()).thenReturn("member@example.com");
        when(member.getPhone()).thenReturn("+256700000001");
        when(notifications.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(deliveries.save(any(NotificationDelivery.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(preferences.memberDepositChannels("tenant_1", "member_1"))
                .thenReturn(Set.of("email", "sms"));
        when(wallet.balance("tenant_1", "member_1")).thenReturn(10);
        TenantResponse tenant = new TenantResponse(
                "tenant_1", "Green Valley SACCO", "GREE", "active", null,
                null, "UG", "en-UG", "UGX", 0, null, null, 100,
                "NONE", false, false, false, false, Instant.now(), Instant.now(), null, null);
        when(tenants.findById("tenant_1")).thenReturn(Optional.of(tenant));
        when(money.format(eq(tenant), any(BigDecimal.class))).thenReturn("UGX 25,000");

        service.notifyFundDepositPosted(
                member,
                "savings_deposit",
                new BigDecimal("25000"),
                "mobile_money",
                "financial_transaction",
                "txn_1");

        for (String required : List.of(
                "Green Valley SACCO", "Amina Member", "Savings", "UGX 25,000", "Mobile money")) {
            assertTrue(sms.message.contains(required));
            assertTrue(email.message.contains(required));
        }
        int credits = SmsMessageSegments.count(sms.message);
        verify(wallet).debit(
                eq("tenant_1"), eq("member_1"), eq(credits), any(String.class),
                eq("Fund deposit SMS notification"));
        assertEquals(1, sms.sendCount);
        assertEquals(1, email.sendCount);
    }

    @Test
    void subscriptionExpiryNamesSaccoAndChargesProprietorSmsWallet() {
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationDeliveryRepository deliveries = mock(NotificationDeliveryRepository.class);
        NotificationTemplateRepository templates = mock(NotificationTemplateRepository.class);
        TenantService tenants = mock(TenantService.class);
        TenantMoneyFormatter money = mock(TenantMoneyFormatter.class);
        StaffNotificationRecipientService staffRecipients = mock(StaffNotificationRecipientService.class);
        NotificationChannelPreferenceService preferences = mock(NotificationChannelPreferenceService.class);
        MemberSmsWalletService memberWallet = mock(MemberSmsWalletService.class);
        SmsWalletService proprietorWallet = mock(SmsWalletService.class);
        StaffPushNotifier push = mock(StaffPushNotifier.class);
        RecordingProvider sms = new RecordingProvider("sms", "+256700000001");
        NotificationService service = new NotificationService(
                notifications,
                deliveries,
                templates,
                tenants,
                money,
                staffRecipients,
                preferences,
                memberWallet,
                proprietorWallet,
                List.of(sms),
                push);
        TenantResponse tenant = new TenantResponse(
                "tenant_1", "Green Valley SACCO", "GREE", "active", null,
                null, "UG", "en-UG", "UGX", 0, null, null, 100,
                "NONE", false, false, false, false, Instant.now(), Instant.now(), null, null);
        StaffNotificationRecipient recipient = new StaffNotificationRecipient(
                "user_1", "tenant_1", "Chairperson", "chair@example.com", "+256700000001", true, true);
        when(tenants.findById("tenant_1")).thenReturn(Optional.of(tenant));
        when(staffRecipients.saccoSubscriptionLeadershipRecipients("tenant_1")).thenReturn(List.of(recipient));
        when(preferences.saccoChannelEnabled("tenant_1", "sms")).thenReturn(true);
        when(notifications.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(deliveries.save(any(NotificationDelivery.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(proprietorWallet.tryDebit(eq("tenant_platform"), org.mockito.ArgumentMatchers.anyInt(),
                any(String.class), eq("Proprietor-funded SACCO subscription expiry notification")))
                .thenReturn(true);

        service.notifySubscriptionExpiring("tenant_1", LocalDate.of(2026, 12, 31));

        assertTrue(sms.message.contains("Green Valley SACCO"));
        int credits = SmsMessageSegments.count(sms.message);
        verify(proprietorWallet).tryDebit(
                eq("tenant_platform"), eq(credits), any(String.class),
                eq("Proprietor-funded SACCO subscription expiry notification"));
        assertEquals(1, sms.sendCount);
    }

    private static final class RecordingProvider implements NotificationProvider {
        private final String channel;
        private final String recipient;
        private String message = "";
        private int sendCount;

        private RecordingProvider(String channel, String recipient) {
            this.channel = channel;
            this.recipient = recipient;
        }

        @Override
        public String channel() {
            return channel;
        }

        @Override
        public String providerId() {
            return "test_" + channel;
        }

        @Override
        public String recipient(Member member) {
            return recipient;
        }

        @Override
        public NotificationSendResult sendTo(String recipient, String title, String message) {
            this.message = message;
            sendCount++;
            return NotificationSendResult.sent("provider_1", "sent");
        }
    }
}
