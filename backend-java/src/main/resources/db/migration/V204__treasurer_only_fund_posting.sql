-- Posting SACCO funds is reserved for the Treasurer. Permissions are removed
-- from every other tenant role, including the Chairperson administrator role.
DELETE FROM role_permissions
WHERE permission_id IN ('transactions:create', 'transactions:approve', 'accounting:post')
  AND role_id IN (
      SELECT role.id
      FROM roles role
      WHERE role.tenant_id <> 'tenant_platform'
        AND LOWER(TRIM(role.name)) NOT IN ('treasurer', 'sacco treasurer')
  );

INSERT INTO role_permissions (role_id, permission_id)
SELECT treasurer.id, permission.id
FROM roles treasurer
CROSS JOIN permissions permission
WHERE treasurer.tenant_id <> 'tenant_platform'
  AND LOWER(TRIM(treasurer.name)) IN ('treasurer', 'sacco treasurer')
  AND permission.id IN ('transactions:create', 'transactions:approve', 'accounting:post')
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions existing
      WHERE existing.role_id = treasurer.id
        AND existing.permission_id = permission.id
  );
