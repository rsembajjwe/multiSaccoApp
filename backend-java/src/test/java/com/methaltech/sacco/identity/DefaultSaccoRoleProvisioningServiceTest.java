package com.methaltech.sacco.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefaultSaccoRoleProvisioningServiceTest {

    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final PermissionRepository permissionRepository = mock(PermissionRepository.class);
    private final RolePermissionRepository rolePermissionRepository = mock(RolePermissionRepository.class);
    private final DefaultSaccoRoleProvisioningService service = new DefaultSaccoRoleProvisioningService(
            roleRepository, permissionRepository, rolePermissionRepository);

    @Test
    void administratorProvisioningUsesChairpersonAndAddsMissingPermissions() {
        Role chairperson = new Role("role_chair", "tenant_one", "Chairperson", true, "system");
        Permission membersView = permission("members:view");
        Permission membersApprove = permission("members:approve");

        when(roleRepository.findByTenantIdAndNameIgnoreCase("tenant_one", "Chairperson"))
                .thenReturn(Optional.of(chairperson));
        when(rolePermissionRepository.findByIdRoleId("role_chair"))
                .thenReturn(List.of(new RolePermission("role_chair", "members:view")));
        when(permissionRepository.findAllById(any())).thenReturn(List.of(membersView, membersApprove));

        assertEquals("role_chair", service.ensureAdministratorRole("tenant_one", "creator"));

        verify(roleRepository).findByTenantIdAndNameIgnoreCase("tenant_one", "Chairperson");
        verify(rolePermissionRepository).saveAll(argThat(grants -> {
            List<RolePermission> saved = java.util.stream.StreamSupport
                    .stream(grants.spliterator(), false)
                    .toList();
            return saved.size() == 1
                    && saved.get(0).getId().getPermissionId().equals("members:approve");
        }));
    }

    @Test
    void chairpersonProvisioningDoesNotGrantMemberRegistration() {
        Role chairperson = new Role("role_chair", "tenant_one", "Chairperson", true, "system");
        when(roleRepository.findByTenantIdAndNameIgnoreCase("tenant_one", "Chairperson"))
                .thenReturn(Optional.of(chairperson));
        when(rolePermissionRepository.findByIdRoleId("role_chair")).thenReturn(List.of());
        when(permissionRepository.findAllById(any())).thenReturn(List.of());

        service.ensureOfficialRole("tenant_one", "chairperson", "creator");

        verify(permissionRepository).findAllById(argThat(permissionIds -> {
            List<String> ids = java.util.stream.StreamSupport
                    .stream(permissionIds.spliterator(), false)
                    .map(String.class::cast)
                    .toList();
            assertTrue(ids.contains("members:view"));
            assertFalse(ids.contains("members:create"));
            return true;
        }));
    }

    @Test
    void secretaryProvisioningIncludesSaccoSmsAuthority() {
        Role secretary = new Role("role_secretary", "tenant_one", "Secretary", true, "system");
        when(roleRepository.findByTenantIdAndNameIgnoreCase("tenant_one", "Secretary"))
                .thenReturn(Optional.of(secretary));
        when(rolePermissionRepository.findByIdRoleId("role_secretary")).thenReturn(List.of());
        when(permissionRepository.findAllById(any())).thenReturn(List.of());

        assertEquals("role_secretary", service.ensureOfficialRole("tenant_one", "secretary", "creator"));

        verify(permissionRepository).findAllById(argThat(permissionIds -> {
            List<String> ids = java.util.stream.StreamSupport
                    .stream(permissionIds.spliterator(), false)
                    .map(String.class::cast)
                    .toList();
            return ids.contains("notifications:view")
                    && ids.contains("notifications:sms-manage")
                    && ids.contains("members:create");
        }));
    }

    private Permission permission(String id) {
        Permission permission = mock(Permission.class);
        when(permission.getId()).thenReturn(id);
        return permission;
    }
}
