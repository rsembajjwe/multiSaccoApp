INSERT INTO permissions (id, module, action, description)
SELECT 'loans:approve-official-conflict', 'loans', 'approve-official-conflict',
       'Approve a chairperson-linked member loan as Vice Chairperson.'
WHERE NOT EXISTS (
    SELECT 1 FROM permissions WHERE id = 'loans:approve-official-conflict'
);

INSERT INTO role_permissions (role_id, permission_id)
SELECT role.id, 'loans:approve-official-conflict'
FROM roles role
WHERE LOWER(TRIM(role.name)) IN ('vice chairperson', 'vice-chairperson', 'sacco vice chairperson')
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions existing
      WHERE existing.role_id = role.id
        AND existing.permission_id = 'loans:approve-official-conflict'
  );
