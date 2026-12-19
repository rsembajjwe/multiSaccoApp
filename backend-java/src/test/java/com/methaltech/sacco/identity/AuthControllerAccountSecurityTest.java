package com.methaltech.sacco.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.notification.OnboardingNotificationService;
import com.methaltech.sacco.notification.SmsWalletService;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.security.TokenGenerator;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AuthControllerAccountSecurityTest {
    private static final String TOKEN = "Bearer staff";
    private static final String TENANT_ID = "tenant-one";

    private final UserRepository users = mock(UserRepository.class);
    private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    private final PasswordResetRequestRepository resetRequests = mock(PasswordResetRequestRepository.class);
    private final MfaChallengeRepository mfaChallenges = mock(MfaChallengeRepository.class);
    private final UserRoleRepository userRoles = mock(UserRoleRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final RolePermissionRepository rolePermissions = mock(RolePermissionRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final PasswordHasher passwords = mock(PasswordHasher.class);
    private final TokenGenerator tokens = mock(TokenGenerator.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final TenantService tenantService = mock(TenantService.class);
    private final LoginAttemptService loginAttempts = mock(LoginAttemptService.class);
    private final DemoCredentialPolicy demoPolicy = mock(DemoCredentialPolicy.class);
    private final PlatformSecurityPolicyService securityPolicy = mock(PlatformSecurityPolicyService.class);
    private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    private final OnboardingNotificationService onboarding = mock(OnboardingNotificationService.class);
    private final SmsWalletService smsWallet = mock(SmsWalletService.class);
    private final SelfContactService contacts = mock(SelfContactService.class);
    private final AuthController controller = new AuthController(
            users, sessions, resetRequests, mfaChallenges, userRoles, roles, rolePermissions, auth, audit,
            passwords, tokens, tenants, tenantService, loginAttempts, demoPolicy, securityPolicy,
            subscriptions, onboarding, smsWallet, contacts);
    private final User user = user("staff-1", "staff@example.com", "+256700000001");
    private final AuthSession current = new AuthSession(
            "session-current", "staff-1", TENANT_ID, "hash", Instant.now().plusSeconds(3600),
            "127.0.0.1", "test", "Office phone", "android");
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(current, user));
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(userRoles.findByIdUserIdAndTenantId("staff-1", TENANT_ID)).thenReturn(List.of());
        when(roles.findAllById(List.of())).thenReturn(List.of());
        when(rolePermissions.findByIdRoleIdIn(List.of())).thenReturn(List.of());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessions.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(resetRequests.save(any(PasswordResetRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void completesFirstLoginOnlyForDeliveredTemporaryCredentialsAndStrongNewPassword() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getId()).thenReturn(TENANT_ID);
        when(tenants.findByAbbreviationIgnoreCase("ONE")).thenReturn(Optional.of(tenant));
        user.beginOnboarding("email");
        user.markOnboardingSent();
        when(users.findByTenantIdAndEmailIgnoreCase(TENANT_ID, "staff@example.com")).thenReturn(Optional.of(user));
        when(passwords.matches("temporary", "salt", "hash")).thenReturn(true);

        var body = new AuthController.FirstLoginPasswordRequest(
                "ONE", "staff@example.com", "temporary", "NewStrong@123");
        when(securityPolicy.passwordViolations("NewStrong@123")).thenReturn(List.of("minimum length"));
        when(securityPolicy.passwordPolicyMessage(any())).thenReturn("Use a stronger password.");
        assertThat(controller.changeFirstLoginPassword(body, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(securityPolicy.passwordViolations("NewStrong@123")).thenReturn(List.of());
        when(passwords.matches("NewStrong@123", "salt", "hash")).thenReturn(true);
        assertThat(controller.changeFirstLoginPassword(body, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(passwords.matches("NewStrong@123", "salt", "hash")).thenReturn(false);
        when(passwords.hash("NewStrong@123")).thenReturn(new PasswordHasher.PasswordHash("new-hash", "new-salt"));
        assertThat(controller.changeFirstLoginPassword(body, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(user.isPasswordResetRequired()).isFalse();
        assertThat(user.isEmailVerified()).isTrue();

        when(tenants.findByAbbreviationIgnoreCase("BAD")).thenReturn(Optional.empty());
        assertThat(controller.changeFirstLoginPassword(
                new AuthController.FirstLoginPasswordRequest("BAD", "staff@example.com", "temporary", "NewStrong@123"),
                request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void updatesOwnContactAndMapsValidationAndUniquenessErrors() {
        when(contacts.update(user, "new@example.com", "+256700000009")).thenReturn(user);
        assertThat(controller.updateOwnContact(TOKEN,
                new AuthController.UpdateOwnContactRequest("new@example.com", "+256700000009"), request)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        when(contacts.update(user, "invalid", "+256700000009"))
                .thenThrow(new SelfContactService.ContactUpdateException("INVALID_EMAIL", "Invalid email"));
        assertThat(controller.updateOwnContact(TOKEN,
                new AuthController.UpdateOwnContactRequest("invalid", "+256700000009"), request)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(contacts.update(user, "used@example.com", "+256700000009"))
                .thenThrow(new SelfContactService.ContactUpdateException("EMAIL_IN_USE", "Already used"));
        assertThat(controller.updateOwnContact(TOKEN,
                new AuthController.UpdateOwnContactRequest("used@example.com", "+256700000009"), request)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void securitySummaryShowsCurrentAndOtherSessionsAndRecentPasswordResets() {
        AuthSession other = new AuthSession(
                "session-other", "staff-1", TENANT_ID, "other-hash", Instant.now().plusSeconds(7200),
                "127.0.0.2", "test", "Laptop", "unknown");
        PasswordResetRequest reset = new PasswordResetRequest(
                "reset-1", TENANT_ID, "staff-1", "reset-hash", Instant.now().plusSeconds(1800));
        when(sessions.findByTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
                eq(TENANT_ID), eq("staff-1"), any(Instant.class))).thenReturn(List.of(current, other));
        when(resetRequests.findByUserIdOrderByCreatedAtDesc("staff-1")).thenReturn(List.of(reset));

        assertThat(controller.securitySummary(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void revokesOnlyOwnedActiveNonCurrentSessionsAndCanRevokeAllOthers() {
        AuthSession other = new AuthSession(
                "session-other", "staff-1", TENANT_ID, "other-hash", Instant.now().plusSeconds(7200));
        assertThat(controller.revokeOwnSession(TOKEN, "session-current", request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(sessions.findByIdAndTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfter(
                eq("missing"), eq(TENANT_ID), eq("staff-1"), any(Instant.class))).thenReturn(Optional.empty());
        assertThat(controller.revokeOwnSession(TOKEN, "missing", request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(sessions.findByIdAndTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfter(
                eq("session-other"), eq(TENANT_ID), eq("staff-1"), any(Instant.class))).thenReturn(Optional.of(other));
        assertThat(controller.revokeOwnSession(TOKEN, "session-other", request).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        AuthSession another = new AuthSession(
                "session-another", "staff-1", TENANT_ID, "another-hash", Instant.now().plusSeconds(7200));
        when(sessions.findByTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
                eq(TENANT_ID), eq("staff-1"), any(Instant.class))).thenReturn(List.of(current, other, another));
        assertThat(controller.revokeOtherSessions(TOKEN, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(sessions).saveAll(List.of(other, another));
    }

    @Test
    void disablesMfaExtendsTheSessionAndHonoursAuthenticationGuard() {
        user.enableMfa();
        assertThat(controller.disableMfa(TOKEN, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(user.isMfaEnabled()).isFalse();

        Instant oldExpiry = current.getExpiresAt();
        assertThat(controller.extendSession(TOKEN, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(current.getExpiresAt()).isAfter(oldExpiry);

        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.disableMfa(null, request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.extendSession(null, request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.securitySummary(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void passwordResetSmsDebitsCreditsAndRefundsAProviderFailure() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getId()).thenReturn(TENANT_ID);
        when(tenants.findByAbbreviationIgnoreCase("ONE")).thenReturn(Optional.of(tenant));
        when(users.findByTenantIdAndEmailIgnoreCase(TENANT_ID, "staff@example.com")).thenReturn(Optional.of(user));
        when(tokens.createPasswordResetCode()).thenReturn("123456");
        when(tokens.hashToken("123456")).thenReturn("reset-hash");
        when(smsWallet.balance(TENANT_ID)).thenReturn(10);

        var body = new AuthController.PasswordResetRequestBody("ONE", "staff@example.com", null, "sms");
        assertThat(controller.requestPasswordReset(body, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(smsWallet).debit(eq(TENANT_ID), anyInt(), anyString(), eq("SACCO staff password reset SMS"));

        User failingUser = user("staff-2", "failing@example.com", "+256700000002");
        when(users.findByTenantIdAndEmailIgnoreCase(TENANT_ID, "failing@example.com"))
                .thenReturn(Optional.of(failingUser));
        doThrow(new OnboardingNotificationService.OnboardingDeliveryException("Provider unavailable"))
                .when(onboarding).sendPasswordResetCode(eq("sms"), eq("+256700000002"), anyString(), anyString(), eq("123456"));
        assertThat(controller.requestPasswordReset(
                new AuthController.PasswordResetRequestBody("ONE", "failing@example.com", null, "sms"), request)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        verify(smsWallet).refund(eq(TENANT_ID), anyInt(), anyString(), eq("Refund for failed password reset SMS"));
    }

    @Test
    void passwordResetRequestDoesNotRevealUnknownAccountsOrMissingContactData() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getId()).thenReturn(TENANT_ID);
        when(tenants.findByAbbreviationIgnoreCase("ONE")).thenReturn(Optional.of(tenant));
        when(users.findByTenantIdAndEmailIgnoreCase(TENANT_ID, "unknown@example.com")).thenReturn(Optional.empty());
        assertThat(controller.requestPasswordReset(
                new AuthController.PasswordResetRequestBody("ONE", "unknown@example.com", null, "email"), request)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        User missingPhone = user("staff-3", "no-phone@example.com", null);
        when(users.findByTenantIdAndEmailIgnoreCase(TENANT_ID, "no-phone@example.com"))
                .thenReturn(Optional.of(missingPhone));
        assertThat(controller.requestPasswordReset(
                new AuthController.PasswordResetRequestBody("ONE", "no-phone@example.com", null, "sms"), request)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private static User user(String id, String email, String phone) {
        return new User(id, TENANT_ID, "Staff User", email, phone, "hash", "salt", "active");
    }
}
