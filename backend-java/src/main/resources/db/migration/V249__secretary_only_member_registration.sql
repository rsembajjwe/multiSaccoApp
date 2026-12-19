-- Member intake is an assigned Secretary duty. Remove stale grants from other
-- tenant roles; the API also verifies the live official assignment so a copied
-- or custom permission cannot bypass an official transfer.
DELETE FROM role_permissions permission_grant
USING roles role
WHERE permission_grant.role_id = role.id
  AND permission_grant.permission_id = 'members:create'
  AND role.tenant_id <> 'tenant_platform'
  AND LOWER(TRIM(role.name)) NOT IN ('secretary', 'sacco secretary');
