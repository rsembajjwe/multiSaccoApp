-- The elected Chairperson is now the SACCO tenant administrator. Consolidate the
-- legacy SACCO Administrator roles without changing platform-administrator roles.

-- Tenants that only have a legacy administrator role can safely rename it in place.
UPDATE roles legacy
SET name = 'Chairperson'
WHERE LOWER(TRIM(legacy.name)) = 'sacco administrator / chairperson'
  AND NOT EXISTS (
      SELECT 1
      FROM roles chair
      WHERE chair.tenant_id = legacy.tenant_id
        AND LOWER(TRIM(chair.name)) = 'chairperson'
  );

UPDATE roles legacy
SET name = 'Chairperson'
WHERE LOWER(TRIM(legacy.name)) = 'sacco administrator'
  AND NOT EXISTS (
      SELECT 1
      FROM roles chair
      WHERE chair.tenant_id = legacy.tenant_id
        AND LOWER(TRIM(chair.name)) = 'chairperson'
  );

-- Where both roles exist, transfer every legacy administrator permission to the
-- canonical Chairperson role before retiring the duplicate.
INSERT INTO role_permissions (role_id, permission_id)
SELECT chair.id, legacy_permission.permission_id
FROM roles legacy
JOIN roles chair
  ON chair.tenant_id = legacy.tenant_id
 AND LOWER(TRIM(chair.name)) = 'chairperson'
JOIN role_permissions legacy_permission ON legacy_permission.role_id = legacy.id
WHERE LOWER(TRIM(legacy.name)) IN ('sacco administrator', 'sacco administrator / chairperson')
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions existing
      WHERE existing.role_id = chair.id
        AND existing.permission_id = legacy_permission.permission_id
  );

-- Ensure every existing Chairperson has the complete administrator baseline used
-- for newly registered SACCOs. Unknown future permissions are not granted.
INSERT INTO role_permissions (role_id, permission_id)
SELECT chair.id, permission.id
FROM roles chair
CROSS JOIN permissions permission
WHERE LOWER(TRIM(chair.name)) = 'chairperson'
  AND permission.id IN (
      'dashboard:view', 'audit:view', 'branches:view', 'tenants:view', 'tenants:manage',
      'users:view', 'users:create', 'roles:view', 'roles:create',
      'members:view', 'members:create', 'members:approve',
      'transactions:view', 'transactions:create', 'transactions:approve',
      'loans:view', 'loans:create', 'loans:approve', 'loans:disburse', 'loans:terms',
      'loan-recovery:create', 'loan-recovery:approve',
      'accounting:view', 'accounting:post', 'reports:view',
      'approvals:view', 'approvals:decide', 'operations:view',
      'notifications:view', 'notifications:manage',
      'governance:view', 'governance:manage',
      'complaints:view', 'complaints:manage', 'complaints:route',
      'subscriptions:view', 'subscriptions:manage',
      'member-subscription:view', 'member-subscription:manage', 'member-subscription:prompt',
      'finance-source:view', 'finance-source:manage', 'funding-source:view',
      'fund-types:view', 'fund-types:manage',
      'savings-transfer:view', 'savings-transfer:create', 'savings-transfer:approve',
      'welfare:view', 'welfare:manage', 'welfare:approve', 'sacco-profile:manage'
  )
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions existing
      WHERE existing.role_id = chair.id
        AND existing.permission_id = permission.id
  );

-- Preserve access for legacy administrator users by assigning the canonical role.
INSERT INTO user_roles (user_id, role_id, tenant_id)
SELECT legacy_assignment.user_id, chair.id, legacy_assignment.tenant_id
FROM user_roles legacy_assignment
JOIN roles legacy ON legacy.id = legacy_assignment.role_id
JOIN roles chair
  ON chair.tenant_id = legacy.tenant_id
 AND LOWER(TRIM(chair.name)) = 'chairperson'
WHERE LOWER(TRIM(legacy.name)) IN ('sacco administrator', 'sacco administrator / chairperson')
  AND NOT EXISTS (
      SELECT 1
      FROM user_roles existing
      WHERE existing.user_id = legacy_assignment.user_id
        AND existing.role_id = chair.id
  );

DELETE FROM user_roles
WHERE role_id IN (
    SELECT id FROM roles
    WHERE LOWER(TRIM(name)) IN ('sacco administrator', 'sacco administrator / chairperson')
);

DELETE FROM role_permissions
WHERE role_id IN (
    SELECT id FROM roles
    WHERE LOWER(TRIM(name)) IN ('sacco administrator', 'sacco administrator / chairperson')
);

DELETE FROM roles
WHERE LOWER(TRIM(name)) IN ('sacco administrator', 'sacco administrator / chairperson');
