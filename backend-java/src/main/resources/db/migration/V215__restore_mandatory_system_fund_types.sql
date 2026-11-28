UPDATE sacco_fund_types
SET basis = code,
    is_system = TRUE,
    active = TRUE,
    display_order = CASE code
        WHEN 'savings' THEN 1
        WHEN 'shares' THEN 2
        WHEN 'welfare' THEN 3
        ELSE display_order
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE code IN ('savings', 'shares', 'welfare');

INSERT INTO sacco_fund_types (
    id,
    tenant_id,
    code,
    name,
    basis,
    description,
    is_system,
    active,
    display_order,
    created_by_user_id
)
SELECT 'fundtype_' || tenant.id || '_' || required.code,
       tenant.id,
       required.code,
       required.name,
       required.code,
       NULL,
       TRUE,
       TRUE,
       required.display_order,
       'user_platform_admin'
FROM tenants tenant
CROSS JOIN (
    VALUES
        ('savings', 'Savings', 1),
        ('shares', 'Shares', 2),
        ('welfare', 'Welfare', 3)
) AS required(code, name, display_order)
WHERE tenant.id <> 'tenant_platform'
  AND NOT EXISTS (
      SELECT 1
      FROM sacco_fund_types existing
      WHERE existing.tenant_id = tenant.id
        AND LOWER(existing.code) = required.code
  );
