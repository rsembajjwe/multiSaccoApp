UPDATE members AS member
SET status = 'active',
    updated_at = CURRENT_TIMESTAMP
FROM users AS staff_user
WHERE member.linked_user_id = staff_user.id
  AND member.tenant_id = staff_user.tenant_id
  AND LOWER(staff_user.status) = 'active'
  AND staff_user.password_salt NOT LIKE '%seed_salt_2026'
  AND LOWER(member.status) <> 'active';
