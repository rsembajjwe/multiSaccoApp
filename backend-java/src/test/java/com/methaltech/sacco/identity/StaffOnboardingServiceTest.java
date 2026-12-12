package com.methaltech.sacco.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.notification.OnboardingNotificationService;
import com.methaltech.sacco.notification.OnboardingNotificationService.OnboardingDeliveryException;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class StaffOnboardingServiceTest {

    @Test
    void createsForcedResetUserAndDeliversGeneratedPassword() {
        UserRepository userRepository = mock(UserRepository.class);
        OnboardingNotificationService notificationService = mock(OnboardingNotificationService.class);
        TenantService tenantService = mock(TenantService.class);
        when(userRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(tenantService.findById("tenant_green")).thenReturn(Optional.of(new TenantResponse(
                "tenant_green", "A-Z Community Group", "GREE", "active", "REG", "Kampala",
                "Uganda", "en-UG", "UGX", 0, LocalDate.now(), "starter", 100, "NONE",
                false, false, false, false, null, null, null, null)));
        PasswordHasher passwordHasher = new PasswordHasher();
        StaffOnboardingService service = new StaffOnboardingService(
                userRepository,
                passwordHasher,
                notificationService,
                tenantService);

        User user = service.createUser(
                "tenant_green",
                "New Treasurer",
                "treasurer@example.com",
                "",
                "email");

        ArgumentCaptor<String> temporaryPassword = ArgumentCaptor.forClass(String.class);
        verify(notificationService).sendTemporaryPassword(
                eq("email"),
                eq("treasurer@example.com"),
                eq("New Treasurer"),
                eq("A-Z Community Group"),
                eq("GREE"),
                temporaryPassword.capture());
        assertTrue(temporaryPassword.getValue().matches("\\d{6}"));
        assertTrue(passwordHasher.matches(
                temporaryPassword.getValue(),
                user.getPasswordSalt(),
                user.getPasswordHash()));
        assertTrue(user.isPasswordResetRequired());
        assertEquals("email", user.getOnboardingChannel());
        assertEquals("sent", user.getOnboardingDeliveryStatus());
        assertFalse(user.isEmailVerified());
    }

    @Test
    void rejectsLegacyPhoneFormatOnlyInTheTargetSacco() {
        UserRepository users = mock(UserRepository.class);
        OnboardingNotificationService notifications = mock(OnboardingNotificationService.class);
        TenantService tenants = mock(TenantService.class);
        when(users.existsByTenantIdAndPhone("tenant_one", "0772123456")).thenReturn(true);
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenants.findById("tenant_two")).thenReturn(Optional.of(tenant));
        StaffOnboardingService service = new StaffOnboardingService(users, new PasswordHasher(), notifications, tenants);

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.createUser("tenant_one", "Official", null, "+256772123456", "sms"));
        org.mockito.Mockito.verifyNoInteractions(notifications);

        User created = service.createUser("tenant_two", "Official", null, "0772 123456", "sms");
        assertEquals("+256772123456", created.getPhone());
        verify(notifications).sendTemporaryPassword(eq("sms"), eq("+256772123456"), eq("Official"),
                any(), any(), any());
    }

    @Test
    void sendsTheSameTemporaryPasswordToThePhoneAndEmailOnSave() {
        UserRepository users = mock(UserRepository.class);
        OnboardingNotificationService notifications = mock(OnboardingNotificationService.class);
        TenantService tenants = mock(TenantService.class);
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenant.name()).thenReturn("Village Savers");
        when(tenant.abbreviation()).thenReturn("VILL");
        when(tenants.findById("tenant_village")).thenReturn(Optional.of(tenant));
        StaffOnboardingService service = new StaffOnboardingService(users, new PasswordHasher(), notifications, tenants);

        service.createUser("tenant_village", "Treasurer", "staff@example.org", "0772 123-456", "email");

        ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
        verify(notifications).sendTemporaryPassword(eq("email"), eq("staff@example.org"),
                eq("Treasurer"), eq("Village Savers"), eq("VILL"), password.capture());
        verify(notifications).sendTemporaryPassword("sms", "+256772123456",
                "Treasurer", "Village Savers", "VILL", password.getValue());
    }

    @Test
    void selfRegistrationRequiresSmsAndSendsAnOptionalEmailCopy() {
        UserRepository users = mock(UserRepository.class);
        OnboardingNotificationService notifications = mock(OnboardingNotificationService.class);
        TenantService tenants = mock(TenantService.class);
        User user = new User(
                "user_self", "tenant_village", "Chairperson", "chair@example.org", "+256772123456",
                "pending-hash", "pending-salt", "active");
        user.beginOnboarding("sms");
        when(users.findById("user_self")).thenReturn(Optional.of(user));
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenant.name()).thenReturn("Village Savers");
        when(tenant.abbreviation()).thenReturn("VILL");
        when(tenants.findById("tenant_village")).thenReturn(Optional.of(tenant));
        StaffOnboardingService service = new StaffOnboardingService(users, new PasswordHasher(), notifications, tenants);

        service.deliverSelfRegisteredUser("user_self");

        ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
        InOrder deliveryOrder = inOrder(notifications);
        deliveryOrder.verify(notifications).sendTemporaryPassword(eq("sms"), eq("+256772123456"),
                eq("Chairperson"), eq("Village Savers"), eq("VILL"), password.capture());
        deliveryOrder.verify(notifications).sendTemporaryPassword("email", "chair@example.org",
                "Chairperson", "Village Savers", "VILL", password.getValue());
        assertEquals("sms", user.getOnboardingChannel());
        assertEquals("sent", user.getOnboardingDeliveryStatus());
    }

    @Test
    void selfRegistrationDoesNotUseEmailAsFallbackWhenSmsFails() {
        UserRepository users = mock(UserRepository.class);
        OnboardingNotificationService notifications = mock(OnboardingNotificationService.class);
        TenantService tenants = mock(TenantService.class);
        User user = new User(
                "user_self", "tenant_village", "Chairperson", "chair@example.org", "+256772123456",
                "pending-hash", "pending-salt", "active");
        user.beginOnboarding("sms");
        when(users.findById("user_self")).thenReturn(Optional.of(user));
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenant.name()).thenReturn("Village Savers");
        when(tenant.abbreviation()).thenReturn("VILL");
        when(tenants.findById("tenant_village")).thenReturn(Optional.of(tenant));
        org.mockito.Mockito.doThrow(new OnboardingDeliveryException("SMS provider rejected the message."))
                .when(notifications).sendTemporaryPassword(
                        eq("sms"), eq("+256772123456"), eq("Chairperson"),
                        eq("Village Savers"), eq("VILL"), any());
        StaffOnboardingService service = new StaffOnboardingService(users, new PasswordHasher(), notifications, tenants);

        assertThrows(OnboardingDeliveryException.class, () -> service.deliverSelfRegisteredUser("user_self"));

        verify(notifications, never()).sendTemporaryPassword(eq("email"), any(), any(), any(), any(), any());
        verify(users, never()).save(any());
        assertEquals("pending", user.getOnboardingDeliveryStatus());
    }

    @Test
    void completingFirstLoginVerifiesOnlySelectedContact() {
        User user = new User(
                "user_one", "tenant_green", "SMS User", null, "+256700000001",
                "hash", "salt", "active");
        user.beginOnboarding("sms");
        user.markOnboardingSent();

        user.verifyOnboardingContact();
        user.changePassword("new-hash", "new-salt");

        assertTrue(user.isPhoneVerified());
        assertFalse(user.isEmailVerified());
        assertFalse(user.isPasswordResetRequired());
    }

    @Test
    void reissueReplacesTemporaryPasswordAndUsesRequestedChannel() {
        UserRepository userRepository = mock(UserRepository.class);
        OnboardingNotificationService notificationService = mock(OnboardingNotificationService.class);
        TenantService tenantService = mock(TenantService.class);
        when(userRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(tenantService.findById("tenant_green")).thenReturn(Optional.of(new TenantResponse(
                "tenant_green", "A-Z Community Group", "GREE", "active", "REG", "Kampala",
                "Uganda", "en-UG", "UGX", 0, LocalDate.now(), "starter", 100, "NONE",
                false, false, false, false, null, null, null, null)));
        PasswordHasher passwordHasher = new PasswordHasher();
        StaffOnboardingService service = new StaffOnboardingService(
                userRepository, passwordHasher, notificationService, tenantService);
        User user = new User(
                "user_one", "tenant_green", "Treasurer", "treasurer@example.com", "+256700000001",
                "old-hash", "old-salt", "active");
        user.beginOnboarding("email");

        service.reissueTemporaryPassword(user, "sms");

        ArgumentCaptor<String> temporaryPassword = ArgumentCaptor.forClass(String.class);
        verify(notificationService).sendTemporaryPassword(
                eq("sms"), eq("+256700000001"), eq("Treasurer"),
                eq("A-Z Community Group"), eq("GREE"), temporaryPassword.capture());
        assertTrue(temporaryPassword.getValue().matches("\\d{6}"));
        assertTrue(passwordHasher.matches(
                temporaryPassword.getValue(), user.getPasswordSalt(), user.getPasswordHash()));
        assertEquals("sms", user.getOnboardingChannel());
        assertEquals("sent", user.getOnboardingDeliveryStatus());
    }
}
