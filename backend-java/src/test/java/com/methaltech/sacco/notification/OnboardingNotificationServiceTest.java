package com.methaltech.sacco.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OnboardingNotificationServiceTest {

    @Test
    void chargesTheCompactStaffSmsToTheProprietorAccountReserve() {
        NotificationProvider sms = org.mockito.Mockito.mock(NotificationProvider.class);
        SmsInventoryService inventory = org.mockito.Mockito.mock(SmsInventoryService.class);
        org.mockito.Mockito.when(sms.channel()).thenReturn("sms");
        org.mockito.Mockito.when(sms.providerId()).thenReturn("afrosms");
        org.mockito.Mockito.when(sms.enabledForRecipient("+256772123456")).thenReturn(true);
        org.mockito.Mockito.when(sms.sendTo(org.mockito.ArgumentMatchers.eq("+256772123456"),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(NotificationSendResult.sent("receipt", "Accepted"));

        new OnboardingNotificationService(List.of(sms), inventory).sendTemporaryPassword(
                "sms", "+256772123456", "Staff member", "Village Savers", "VILL", "123456");

        var order = org.mockito.Mockito.inOrder(inventory, sms);
        order.verify(inventory).requireProprietorReserve(1);
        order.verify(sms).sendTo(org.mockito.ArgumentMatchers.eq("+256772123456"),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.contains("Tereka VILL"));
    }

    @Test
    void convertsMainAccountUgandanShillingsToAvailableMessages() {
        OnboardingNotificationService service = new OnboardingNotificationService(List.of(
                provider(new NotificationProviderStatusResponse(
                        "sms", "afrosms", "ready", "23955", "Ready", Instant.now()))),
                org.mockito.Mockito.mock(SmsInventoryService.class));

        OnboardingNotificationService.SmsAccountCapacity capacity =
                service.platformSmsCapacity(new BigDecimal("35"));

        assertEquals(new BigDecimal("23955"), capacity.balance());
        assertEquals(684, capacity.availableMessages());
    }

    @Test
    void rejectsUnavailableMainSmsBalance() {
        OnboardingNotificationService service = new OnboardingNotificationService(List.of(
                provider(new NotificationProviderStatusResponse(
                        "sms", "afrosms", "unavailable", null, "Offline", Instant.now()))),
                org.mockito.Mockito.mock(SmsInventoryService.class));

        assertThrows(OnboardingNotificationService.OnboardingDeliveryException.class,
                () -> service.platformSmsCapacity(new BigDecimal("35")));
    }

    private NotificationProvider provider(NotificationProviderStatusResponse status) {
        return new NotificationProvider() {
            @Override
            public String channel() {
                return "sms";
            }

            @Override
            public String providerId() {
                return "afrosms";
            }

            @Override
            public String recipient(com.methaltech.sacco.member.Member member) {
                return member.getPhone();
            }

            @Override
            public NotificationProviderStatusResponse status() {
                return status;
            }
        };
    }
}
