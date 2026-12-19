CREATE TABLE governance_resolution_confirmations (
    resolution_id VARCHAR(80) NOT NULL REFERENCES governance_resolutions(id) ON DELETE CASCADE,
    user_id VARCHAR(80) NOT NULL,
    confirmed_by_name VARCHAR(255) NOT NULL,
    confirmed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (resolution_id, user_id)
);

INSERT INTO role_permissions (role_id, permission_id)
SELECT id, 'governance:view'
FROM roles
WHERE tenant_id <> 'tenant_platform'
  AND LOWER(name) IN ('treasurer', 'sacco treasurer')
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions existing
      WHERE existing.role_id = roles.id AND existing.permission_id = 'governance:view'
  );
