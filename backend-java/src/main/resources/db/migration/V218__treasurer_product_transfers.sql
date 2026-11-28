ALTER TABLE savings_transfers
    ADD COLUMN IF NOT EXISTS source_fund_code VARCHAR(80) NOT NULL DEFAULT 'savings';

DELETE FROM role_permissions rp
USING roles r
WHERE rp.role_id = r.id
  AND rp.permission_id = 'savings-transfer:create'
  AND LOWER(r.name) NOT IN ('treasurer', 'sacco treasurer', 'platform administrator');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, 'savings-transfer:create'
FROM roles r
WHERE LOWER(r.name) IN ('treasurer', 'sacco treasurer')
ON CONFLICT DO NOTHING;
