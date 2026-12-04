ALTER TABLE group_officials DROP CONSTRAINT chk_group_official_role;
ALTER TABLE group_officials ADD CONSTRAINT chk_group_official_role
    CHECK (role IN ('chairman', 'vice-chairperson', 'secretary', 'treasurer'));

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.tenant_id <> 'tenant_platform'
  AND lower(btrim(r.name)) IN ('secretary', 'sacco secretary')
  AND p.id IN ('transactions:view', 'transactions:create', 'transactions:approve')
ON CONFLICT DO NOTHING;
