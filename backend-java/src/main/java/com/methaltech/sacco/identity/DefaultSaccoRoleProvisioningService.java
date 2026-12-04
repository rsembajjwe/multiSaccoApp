package com.methaltech.sacco.identity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DefaultSaccoRoleProvisioningService {

    private static final String ADMIN_ROLE = "Chairperson";
    private static final Set<String> ADMIN_PERMISSIONS = Set.of(
            "dashboard:view",
            "audit:view",
            "branches:view",
            "tenants:view",
            "tenants:manage",
            "users:view",
            "users:create",
            "roles:view",
            "roles:create",
            "members:view",
            "members:create",
            "members:approve",
            "transactions:view",
            "loans:view",
            "loans:create",
            "loans:approve",
            "loans:disburse",
            "loans:terms",
            "loan-recovery:create",
            "loan-recovery:approve",
            "accounting:view",
            "reports:view",
            "approvals:view",
            "approvals:decide",
            "operations:view",
            "notifications:view",
            "notifications:manage",
            "governance:view",
            "governance:manage",
            "complaints:view",
            "complaints:manage",
            "complaints:route",
            "subscriptions:view",
            "subscriptions:manage",
            "member-subscription:view",
            "member-subscription:manage",
            "member-subscription:prompt",
            "finance-source:view",
            "finance-source:manage",
            "funding-source:view",
            "fund-types:view",
            "fund-types:manage",
            "savings-transfer:view",
            "savings-transfer:create",
            "savings-transfer:approve",
            "welfare:view",
            "welfare:manage",
            "welfare:approve",
            "sacco-profile:manage");
    private static final Set<String> CHAIRPERSON_PERMISSIONS = combinedPermissions(
            ADMIN_PERMISSIONS,
            Set.of("loans:view", "loans:approve"));
    private static final java.util.Map<String, Set<String>> OFFICIAL_PERMISSIONS = java.util.Map.of(
                "chairperson", CHAIRPERSON_PERMISSIONS,
                "vice-chairperson", Set.of(
                    "dashboard:view", "members:view", "transactions:view", "loans:view",
                    "loans:approve-official-conflict", "reports:view", "approvals:view", "operations:view",
                    "governance:view", "complaints:view", "notifications:view", "subscriptions:view",
                    "finance-source:view", "fund-types:view"),
                "secretary", Set.of(
                    "dashboard:view", "members:view", "members:create", "members:approve", "loans:view",
                    "transactions:view", "transactions:create", "transactions:approve",
                    "reports:view", "approvals:view", "governance:view", "governance:manage", "complaints:view",
                    "complaints:manage", "complaints:route", "welfare:view", "welfare:manage",
                    "member-subscription:view", "member-subscription:manage", "savings-transfer:view",
                    "savings-transfer:approve", "finance-source:view", "fund-types:view",
                    "notifications:view", "notifications:sms-manage"),
                "treasurer", Set.of(
                    "dashboard:view", "members:view", "transactions:view", "transactions:create", "transactions:approve",
                    "accounting:view", "accounting:post", "reports:view", "approvals:view", "operations:view",
                    "loans:view", "loans:create", "loans:disburse", "finance-source:view", "finance-source:manage",
                    "fund-types:view", "savings-transfer:view", "savings-transfer:manage", "savings-transfer:create",
                    "savings-transfer:approve", "welfare:view", "member-subscription:view", "member-subscription:manage",
                    "loan-recovery:create"));

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;

    public DefaultSaccoRoleProvisioningService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    @Transactional
    public String ensureAdministratorRole(String tenantId, String createdByUserId) {
        return ensureRole(tenantId, ADMIN_ROLE, ADMIN_PERMISSIONS, createdByUserId);
    }

    @Transactional
    public String ensureOfficialRole(String tenantId, String office, String createdByUserId) {
        String normalizedOffice = office == null ? "" : office.trim().toLowerCase();
        Set<String> permissions = OFFICIAL_PERMISSIONS.get(normalizedOffice);
        if (permissions == null) {
            throw new IllegalArgumentException("Unsupported SACCO official office.");
        }
        String roleName = Character.toUpperCase(normalizedOffice.charAt(0)) + normalizedOffice.substring(1);
        return ensureRole(tenantId, roleName, permissions, createdByUserId);
    }

    private String ensureRole(String tenantId, String roleName, Set<String> permissions, String createdByUserId) {
        Role role = roleRepository.findByTenantIdAndNameIgnoreCase(tenantId, roleName)
                .orElseGet(() -> roleRepository.save(new Role(
                        "role_" + UUID.randomUUID(), tenantId, roleName, true, createdByUserId)));
        Set<String> existingPermissionIds = rolePermissionRepository.findByIdRoleId(role.getId()).stream()
                .map(rolePermission -> rolePermission.getId().getPermissionId())
                .collect(java.util.stream.Collectors.toSet());
        List<RolePermission> grants = permissionRepository.findAllById(permissions).stream()
                .filter(permission -> !existingPermissionIds.contains(permission.getId()))
                .map(permission -> new RolePermission(role.getId(), permission.getId()))
                .toList();
        if (!grants.isEmpty()) {
            rolePermissionRepository.saveAll(grants);
        }
        return role.getId();
    }

    private static Set<String> combinedPermissions(Set<String> first, Set<String> second) {
        Set<String> combined = new HashSet<>(first);
        combined.addAll(second);
        return Set.copyOf(combined);
    }
}
