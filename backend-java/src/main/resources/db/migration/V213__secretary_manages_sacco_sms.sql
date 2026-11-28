INSERT INTO permissions (id, module, action, description)
SELECT 'notifications:sms-manage', 'notifications', 'sms-manage',
       'Send, schedule, list, and cancel SACCO SMS broadcasts.'
WHERE NOT EXISTS (
    SELECT 1 FROM permissions WHERE id = 'notifications:sms-manage'
);

INSERT INTO role_permissions (role_id, permission_id)
SELECT role.id, 'notifications:view'
FROM roles role
WHERE LOWER(TRIM(role.name)) IN ('secretary', 'sacco secretary')
  AND role.tenant_id <> 'tenant_platform'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions existing
      WHERE existing.role_id = role.id
        AND existing.permission_id = 'notifications:view'
  );

INSERT INTO role_permissions (role_id, permission_id)
SELECT role.id, 'notifications:sms-manage'
FROM roles role
WHERE LOWER(TRIM(role.name)) IN ('secretary', 'sacco secretary')
  AND role.tenant_id <> 'tenant_platform'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions existing
      WHERE existing.role_id = role.id
        AND existing.permission_id = 'notifications:sms-manage'
  );

DELETE FROM role_permissions assignment
USING roles role
WHERE assignment.role_id = role.id
  AND assignment.permission_id = 'notifications:sms-manage'
  AND role.tenant_id <> 'tenant_platform'
  AND LOWER(TRIM(role.name)) NOT IN ('secretary', 'sacco secretary');
