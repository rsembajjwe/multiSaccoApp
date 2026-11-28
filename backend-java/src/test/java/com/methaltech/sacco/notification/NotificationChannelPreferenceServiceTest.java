package com.methaltech.sacco.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NotificationChannelPreferenceServiceTest {

    private final NotificationChannelPreferenceRepository repository =
            mock(NotificationChannelPreferenceRepository.class);
    private final NotificationChannelPreferenceService service =
            new NotificationChannelPreferenceService(repository);

    @Test
    void fundDepositsDefaultToEmailUntilMemberOptsIntoSms() {
        when(repository.findByTenantIdAndMemberId("tenant_1", ""))
                .thenReturn(List.of());
        when(repository.findByTenantIdAndMemberId("tenant_1", "member_1"))
                .thenReturn(List.of());

        assertEquals("email", service.memberDepositDeliveryMode("tenant_1", "member_1"));
        assertEquals(java.util.Set.of("email"),
                service.memberDepositChannels("tenant_1", "member_1"));
    }

    @Test
    void bothModePersistsEmailAndSmsPreferencesTogether() {
        when(repository.findByTenantIdAndMemberIdAndChannel(
                "tenant_1", "member_1", "email"))
                .thenReturn(Optional.empty());
        when(repository.findByTenantIdAndMemberIdAndChannel(
                "tenant_1", "member_1", "sms"))
                .thenReturn(Optional.empty());
        when(repository.save(any(NotificationChannelPreference.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals("both",
                service.setMemberDepositDeliveryMode("tenant_1", "member_1", "both"));
        verify(repository, times(2)).save(any(NotificationChannelPreference.class));
    }
}
