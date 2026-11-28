package com.methaltech.sacco.identity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.security.PasswordHasher;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LinkedStaffCredentialVerifierTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordHasher passwordHasher = new PasswordHasher();
    private final LinkedStaffCredentialVerifier verifier =
            new LinkedStaffCredentialVerifier(userRepository, passwordHasher);

    @Test
    void matchesCompletedActiveStaffCredentialInSameTenant() {
        User user = activeUser("tenant_green", "Staff@12345");
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertTrue(verifier.matches(user.getId(), "tenant_green", "Staff@12345"));
    }

    @Test
    void rejectsCrossTenantAndIncorrectCredentials() {
        User user = activeUser("tenant_green", "Staff@12345");
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertFalse(verifier.matches(user.getId(), "tenant_lake", "Staff@12345"));
        assertFalse(verifier.matches(user.getId(), "tenant_green", "Wrong@12345"));
    }

    @Test
    void findsCompletedStaffAccountByTenantScopedEmail() {
        User user = activeUser("tenant_green", "Staff@12345");
        when(userRepository.findByTenantIdAndEmailIgnoreCase("tenant_green", "official@example.com"))
                .thenReturn(Optional.of(user));

        assertEquals(
                Optional.of(user.getId()),
                verifier.findMatchingUserId("tenant_green", "official@example.com", "Staff@12345"));
        assertEquals(
                Optional.empty(),
                verifier.findMatchingUserId("tenant_lake", "official@example.com", "Staff@12345"));
    }

    @Test
    void rejectsIncompleteInactiveOrMfaProtectedStaffAccounts() {
        User firstLoginUser = activeUser("tenant_green", "Staff@12345");
        firstLoginUser.beginOnboarding("email");
        when(userRepository.findById("first-login")).thenReturn(Optional.of(firstLoginUser));
        assertFalse(verifier.matches("first-login", "tenant_green", "Staff@12345"));

        User inactiveUser = activeUser("tenant_green", "Staff@12345");
        inactiveUser.changeStatus("inactive");
        when(userRepository.findById("inactive")).thenReturn(Optional.of(inactiveUser));
        assertFalse(verifier.matches("inactive", "tenant_green", "Staff@12345"));

        User mfaUser = activeUser("tenant_green", "Staff@12345");
        mfaUser.enableMfa();
        when(userRepository.findById("mfa")).thenReturn(Optional.of(mfaUser));
        assertFalse(verifier.matches("mfa", "tenant_green", "Staff@12345"));
    }

    private User activeUser(String tenantId, String password) {
        PasswordHasher.PasswordHash hash = passwordHasher.hash(password);
        return new User(
                "user_one",
                tenantId,
                "Linked Official",
                "official@example.com",
                "+256700000001",
                hash.hash(),
                hash.salt(),
                "active");
    }
}
