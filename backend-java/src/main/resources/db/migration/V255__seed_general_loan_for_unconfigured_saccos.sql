-- Product creation is optional during first-time setup. Give every SACCO that has no loan
-- catalog one safe default without altering SACCOs that already configured loan products.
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
SELECT 'product_general_' || md5(tenant.id),
       tenant.id,
       'loan',
       'GENERAL_LOAN',
       'general_loan',
       'General Loan',
       0,
       0,
       0,
       'active',
       'user_platform_admin',
       CURRENT_TIMESTAMP,
       CURRENT_TIMESTAMP
FROM tenants tenant
WHERE tenant.id <> 'tenant_platform'
  AND NOT EXISTS (
      SELECT 1
      FROM financial_products product
      WHERE product.tenant_id = tenant.id
        AND LOWER(product.product_type) = 'loan'
  );
