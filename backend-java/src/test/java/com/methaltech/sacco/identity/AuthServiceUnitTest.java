package com.methaltech.sacco.identity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.security.TokenGenerator;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AuthServiceUnitTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AuthSessionRepository authSessionRepository = mock(AuthSessionRepository.class);
    private final TokenGenerator tokenGenerator = mock(TokenGenerator.class);
    private final UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final RolePermissionRepository rolePermissionRepository = mock(RolePermissionRepository.class);
    private final AuthService service = new AuthService(
            userRepository,
            authSessionRepository,
            tokenGenerator,
            userRoleRepository,
            roleRepository,
            rolePermissionRepository);

    @Test
    void currentSessionRequiresUsableBearerToken() {
        assertNull(service.currentSession(null));
        assertNull(service.currentSession("Basic abc"));
        assertNull(service.currentSession("Bearer   "));
    }

    @Test
    void currentSessionReturnsActiveUserForValidUnrevokedSession() {
        User user = new User("user_1", "tenant_green", "Treasurer", "treasurer@example.test", null, "hash", "salt", "active");
        AuthSession session = new AuthSession("session_1", user.getId(), user.getTenantId(), "hash_token", Instant.now().plusSeconds(60));
        when(tokenGenerator.hashToken("plain-token")).thenReturn("hash_token");
        when(authSessionRepository.findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(eq("hash_token"), any(Instant.class)))
                .thenReturn(Optional.of(session));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        AuthService.CurrentSession current = service.currentSession("Bearer plain-token");

        assertSame(user, current.user());
        assertSame(session, current.session());
        verify(tokenGenerator).hashToken("plain-token");
    }

    @Test
    void currentSessionRejectsSuspendedUsersEvenWhenTokenExists() {
        User user = new User("user_1", "tenant_green", "Treasurer", "treasurer@example.test", null, "hash", "salt", "suspended");
        AuthSession session = new AuthSession("session_1", user.getId(), user.getTenantId(), "hash_token", Instant.now().plusSeconds(60));
        when(tokenGenerator.hashToken("plain-token")).thenReturn("hash_token");
        when(authSessionRepository.findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(eq("hash_token"), any(Instant.class)))
                .thenReturn(Optional.of(session));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertNull(service.currentSession("Bearer plain-token"));
    }

    @Test
    void hasPermissionRequiresAssignedRoleWithMatchingPermission() {
        User user = new User("user_1", "tenant_platform", "Billing", "billing@example.test", null, "hash", "salt", "active");
        when(userRoleRepository.findByIdUserIdAndTenantId(user.getId(), user.getTenantId()))
                .thenReturn(List.of(
                        new UserRole(user.getId(), "platform_billing", user.getTenantId()),
                        new UserRole(user.getId(), "platform_support", user.getTenantId())));
        when(rolePermissionRepository.findByIdRoleIdIn(List.of("platform_billing", "platform_support")))
                .thenReturn(List.of(
                        new RolePermission("platform_billing", "subscriptions.manage"),
                        new RolePermission("platform_support", "complaints.view")));

        assertTrue(service.hasPermission(user, "subscriptions.manage"));
        assertTrue(service.hasPermission(user, "complaints.view"));
        assertFalse(service.hasPermission(user, "platform.users.manage"));
        assertEquals(
                java.util.Set.of("subscriptions.manage", "complaints.view"),
                service.permissionIds(user));
    }

    @Test
    void hasPermissionIgnoresRolesOutsideUsersTenant() {
        User user = new User("user_1", "tenant_green", "Treasurer", "treasurer@example.test", null, "hash", "salt", "active");
        when(userRoleRepository.findByIdUserIdAndTenantId(user.getId(), user.getTenantId()))
                .thenReturn(List.of());
        when(userRoleRepository.findByIdUserId(user.getId()))
                .thenReturn(List.of(new UserRole(user.getId(), "role_lake_treasurer", "tenant_lake")));
        when(rolePermissionRepository.findByIdRoleIdIn(List.of("role_lake_treasurer")))
                .thenReturn(List.of(new RolePermission("role_lake_treasurer", "transactions.approve")));

        assertFalse(service.hasPermission(user, "transactions.approve"));
        verify(rolePermissionRepository, never()).findByIdRoleIdIn(List.of("role_lake_treasurer"));
    }

    @Test
    void hasPermissionFailsClosedForMissingInputsOrMissingRoles() {
        User user = new User("user_1", "tenant_platform", "Support", "support@example.test", null, "hash", "salt", "active");
        when(userRoleRepository.findByIdUserIdAndTenantId(user.getId(), user.getTenantId())).thenReturn(List.of());

        assertFalse(service.hasPermission(null, "reports.view"));
        assertFalse(service.hasPermission(user, null));
        assertFalse(service.hasPermission(user, " "));
        assertFalse(service.hasPermission(user, "reports.view"));
    }

    @Test
    void platformUsersAreSeparatedFromSaccoUsersByPlatformTenant() {
        User platformUser = new User("platform_user", "tenant_platform", "Admin", "admin@example.test", null, "hash", "salt", "active");
        User saccoUser = new User("sacco_user", "tenant_green", "Chairperson", "chair@example.test", null, "hash", "salt", "active");

        assertTrue(service.isPlatform(platformUser));
        assertFalse(service.isPlatform(saccoUser));
    }

    @Test
    void onlyTenantTreasurerRoleCanPostFunds() {
        User treasurer = new User("user_treasurer", "tenant_green", "Treasurer", "treasurer@example.test", null, "hash", "salt", "active");
        User chairperson = new User("user_chair", "tenant_green", "Chairperson", "chair@example.test", null, "hash", "salt", "active");
        Role treasurerRole = new Role("role_treasurer", "tenant_green", "Treasurer", true, "system");
        Role chairpersonRole = new Role("role_chair", "tenant_green", "Chairperson", true, "system");

        when(userRoleRepository.findByIdUserIdAndTenantId(treasurer.getId(), treasurer.getTenantId()))
                .thenReturn(List.of(new UserRole(treasurer.getId(), treasurerRole.getId(), treasurer.getTenantId())));
        when(userRoleRepository.findByIdUserIdAndTenantId(chairperson.getId(), chairperson.getTenantId()))
                .thenReturn(List.of(new UserRole(chairperson.getId(), chairpersonRole.getId(), chairperson.getTenantId())));
        when(roleRepository.findAllById(java.util.Set.of(treasurerRole.getId()))).thenReturn(List.of(treasurerRole));
        when(roleRepository.findAllById(java.util.Set.of(chairpersonRole.getId()))).thenReturn(List.of(chairpersonRole));
        when(rolePermissionRepository.findByIdRoleIdIn(List.of(chairpersonRole.getId())))
                .thenReturn(List.of(
                        new RolePermission(chairpersonRole.getId(), "transactions:create"),
                        new RolePermission(chairpersonRole.getId(), "savings-transfer:create")));

        assertTrue(service.isTreasurer(treasurer));
        assertFalse(service.isTreasurer(chairperson));
        assertFalse(service.hasPermission(chairperson, "transactions:create"));
        assertFalse(service.hasPermission(chairperson, "savings-transfer:create"));
    }

    @Test
    void electedFinancialOfficialsCanViewTheSharedSaccoSummary() {
        User chairperson = new User("user_chair", "tenant_green", "Chairperson", "chair@example.test", null, "hash", "salt", "active");
        User secretary = new User("user_secretary", "tenant_green", "Secretary", "secretary@example.test", null, "hash", "salt", "active");
        User treasurer = new User("user_treasurer", "tenant_green", "Treasurer", "treasurer@example.test", null, "hash", "salt", "active");
        Role chairpersonRole = new Role("role_chair", "tenant_green", "Chairperson", true, "system");
        Role secretaryRole = new Role("role_secretary", "tenant_green", "Secretary", true, "system");
        Role treasurerRole = new Role("role_treasurer", "tenant_green", "Treasurer", true, "system");

        when(userRoleRepository.findByIdUserIdAndTenantId(chairperson.getId(), chairperson.getTenantId()))
                .thenReturn(List.of(new UserRole(chairperson.getId(), chairpersonRole.getId(), chairperson.getTenantId())));
        when(userRoleRepository.findByIdUserIdAndTenantId(secretary.getId(), secretary.getTenantId()))
                .thenReturn(List.of(new UserRole(secretary.getId(), secretaryRole.getId(), secretary.getTenantId())));
        when(userRoleRepository.findByIdUserIdAndTenantId(treasurer.getId(), treasurer.getTenantId()))
                .thenReturn(List.of(new UserRole(treasurer.getId(), treasurerRole.getId(), treasurer.getTenantId())));
        when(roleRepository.findAllById(java.util.Set.of(chairpersonRole.getId()))).thenReturn(List.of(chairpersonRole));
        when(roleRepository.findAllById(java.util.Set.of(secretaryRole.getId()))).thenReturn(List.of(secretaryRole));
        when(roleRepository.findAllById(java.util.Set.of(treasurerRole.getId()))).thenReturn(List.of(treasurerRole));

        assertTrue(service.canViewSaccoFinancialSummary(chairperson));
        assertTrue(service.canViewSaccoFinancialSummary(secretary));
        assertTrue(service.canViewSaccoFinancialSummary(treasurer));
    }

    @Test
    void onlyTenantSecretaryRoleCanManageSaccoSms() {
        User secretary = new User("user_secretary", "tenant_green", "Secretary", "secretary@example.test", null, "hash", "salt", "active");
        User chairperson = new User("user_chair", "tenant_green", "Chairperson", "chair@example.test", null, "hash", "salt", "active");
        Role secretaryRole = new Role("role_secretary", "tenant_green", "Secretary", true, "system");
        Role chairpersonRole = new Role("role_chair", "tenant_green", "Chairperson", true, "system");

        when(userRoleRepository.findByIdUserIdAndTenantId(secretary.getId(), secretary.getTenantId()))
                .thenReturn(List.of(new UserRole(secretary.getId(), secretaryRole.getId(), secretary.getTenantId())));
        when(userRoleRepository.findByIdUserIdAndTenantId(chairperson.getId(), chairperson.getTenantId()))
                .thenReturn(List.of(new UserRole(chairperson.getId(), chairpersonRole.getId(), chairperson.getTenantId())));
        when(roleRepository.findAllById(java.util.Set.of(secretaryRole.getId()))).thenReturn(List.of(secretaryRole));
        when(roleRepository.findAllById(java.util.Set.of(chairpersonRole.getId()))).thenReturn(List.of(chairpersonRole));
        when(rolePermissionRepository.findByIdRoleIdIn(List.of(secretaryRole.getId())))
                .thenReturn(List.of(new RolePermission(secretaryRole.getId(), "notifications:sms-manage")));
        when(rolePermissionRepository.findByIdRoleIdIn(List.of(chairpersonRole.getId())))
                .thenReturn(List.of(new RolePermission(chairpersonRole.getId(), "notifications:sms-manage")));

        assertTrue(service.isSecretary(secretary));
        assertTrue(service.hasPermission(secretary, "notifications:sms-manage"));
        assertFalse(service.isSecretary(chairperson));
        assertFalse(service.hasPermission(chairperson, "notifications:sms-manage"));
    }
}
