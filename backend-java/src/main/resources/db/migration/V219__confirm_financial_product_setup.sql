CREATE TABLE IF NOT EXISTS financial_product_setup_confirmations (
    tenant_id VARCHAR(120) PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    confirmed_by_user_id VARCHAR(120),
    confirmed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Existing SACCOs remain operational after upgrade. New SACCOs must be confirmed by their Chairperson.
INSERT INTO financial_product_setup_confirmations (tenant_id, confirmed_by_user_id)
SELECT id, 'legacy_migration'
FROM tenants
WHERE id <> 'tenant_platform'
ON CONFLICT DO NOTHING;
