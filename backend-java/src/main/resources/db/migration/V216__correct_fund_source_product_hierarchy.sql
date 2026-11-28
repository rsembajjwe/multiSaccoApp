-- Savings, Shares and Welfare are the only fund sources. SACCO-specific choices such as
-- Development and School Fees are products under one of those sources. Product allocations
-- continue to use member_fund_balances.fund_code, so no balance or posted transaction is changed.

ALTER TABLE financial_products ADD COLUMN ledger_code VARCHAR(40);

UPDATE financial_products
SET ledger_code = LOWER(REPLACE(REPLACE(code, '-', '_'), ' ', '_'))
WHERE ledger_code IS NULL;

-- Preserve products that were already placed below a legacy custom fund by moving them to the
-- custom fund's Savings/Shares/Welfare basis.
UPDATE financial_products fp
SET product_type = (
    SELECT ft.basis
    FROM sacco_fund_types ft
    WHERE ft.tenant_id = fp.tenant_id
      AND LOWER(ft.code) = LOWER(fp.product_type)
      AND ft.is_system = FALSE
)
WHERE EXISTS (
    SELECT 1
    FROM sacco_fund_types ft
    WHERE ft.tenant_id = fp.tenant_id
      AND LOWER(ft.code) = LOWER(fp.product_type)
      AND ft.is_system = FALSE
);

-- Convert every legacy custom fund into a product under its recorded basis. Its code remains the
-- ledger code, preserving all member balances and historical <code>_contribution transactions.
INSERT INTO financial_products (
    id, tenant_id, product_type, code, ledger_code, name, contribution_amount,
    minimum_balance, interest_rate, status, created_by_user_id, created_at, updated_at
)
SELECT
    'product_migrated_' || md5(ft.id),
    ft.tenant_id,
    ft.basis,
    UPPER(ft.code),
    LOWER(ft.code),
    ft.name,
    0,
    0,
    0,
    CASE WHEN ft.active THEN 'active' ELSE 'inactive' END,
    ft.created_by_user_id,
    ft.created_at,
    ft.updated_at
FROM sacco_fund_types ft
WHERE ft.is_system = FALSE
  AND NOT EXISTS (
      SELECT 1 FROM financial_products fp
      WHERE fp.tenant_id = ft.tenant_id
        AND (LOWER(fp.code) = LOWER(ft.code) OR LOWER(fp.ledger_code) = LOWER(ft.code))
  );

-- Seed a default product for direct balances under each fixed source. These represent the existing
-- savings/shares/welfare member columns and prevent those source totals from being counted twice.
INSERT INTO financial_products (
    id, tenant_id, product_type, code, ledger_code, name, contribution_amount,
    minimum_balance, interest_rate, status, created_by_user_id, created_at, updated_at
)
SELECT
    'product_default_' || md5(ft.tenant_id || ':' || ft.code),
    ft.tenant_id,
    ft.code,
    UPPER(ft.code),
    ft.code,
    CASE ft.code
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
FROM sacco_fund_types ft
WHERE ft.is_system = TRUE
  AND ft.code IN ('savings', 'shares', 'welfare')
  AND NOT EXISTS (
      SELECT 1 FROM financial_products fp
      WHERE fp.tenant_id = ft.tenant_id
        AND LOWER(fp.ledger_code) = LOWER(ft.code)
  );

DELETE FROM sacco_fund_types WHERE is_system = FALSE;

ALTER TABLE financial_products ALTER COLUMN ledger_code SET NOT NULL;
CREATE INDEX idx_financial_products_tenant_source ON financial_products (tenant_id, product_type, status);
CREATE INDEX idx_financial_products_tenant_ledger_code ON financial_products (tenant_id, ledger_code);

UPDATE permissions
SET description = 'View the fixed Savings, Shares and Welfare sources and their financial products.'
WHERE id = 'fund-types:view';

UPDATE permissions
SET description = 'Create and edit financial products under fixed fund sources.'
WHERE id = 'fund-types:manage';
