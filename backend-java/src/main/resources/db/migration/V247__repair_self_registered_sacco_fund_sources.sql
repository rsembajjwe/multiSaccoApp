-- Group registration originally created the tenant, branch and official roles without provisioning
-- the mandatory Savings, Shares and Welfare sources. Repair already registered SACCOs and retain the
-- same defaults used by all other tenant-registration paths.

UPDATE sacco_fund_types
SET basis = LOWER(code),
    is_system = TRUE,
    active = TRUE,
    display_order = CASE LOWER(code)
        WHEN 'savings' THEN 1
        WHEN 'shares' THEN 2
        WHEN 'welfare' THEN 3
        ELSE display_order
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE LOWER(code) IN ('savings', 'shares', 'welfare');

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

INSERT INTO financial_products (
    id,
    tenant_id,
    product_type,
    code,
    ledger_code,
    name,
    contribution_amount,
    minimum_balance,
    interest_rate,
    status,
    created_by_user_id,
    created_at,
    updated_at
)
SELECT 'product_default_' || md5(fund.tenant_id || ':' || LOWER(fund.code)),
       fund.tenant_id,
       LOWER(fund.code),
       UPPER(fund.code),
       LOWER(fund.code),
       CASE LOWER(fund.code)
           WHEN 'savings' THEN 'Ordinary Savings'
           WHEN 'shares' THEN 'Ordinary Shares'
           ELSE 'General Welfare'
       END,
       0,
       0,
       0,
       'active',
       'user_platform_admin',
       CURRENT_TIMESTAMP,
       CURRENT_TIMESTAMP
FROM sacco_fund_types fund
WHERE fund.is_system = TRUE
  AND fund.active = TRUE
  AND LOWER(fund.code) IN ('savings', 'shares', 'welfare')
  AND NOT EXISTS (
      SELECT 1
      FROM financial_products product
      WHERE product.tenant_id = fund.tenant_id
        AND (LOWER(product.code) = LOWER(fund.code)
             OR LOWER(product.ledger_code) = LOWER(fund.code))
  );
