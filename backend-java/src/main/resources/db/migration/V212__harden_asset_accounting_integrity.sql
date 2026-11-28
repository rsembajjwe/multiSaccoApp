ALTER TABLE assets ADD COLUMN IF NOT EXISTS current_value_effective_date DATE;
ALTER TABLE assets ADD COLUMN IF NOT EXISTS accumulated_depreciation_at_override NUMERIC(19,2);

ALTER TABLE asset_lifecycle_events ADD COLUMN IF NOT EXISTS settlement_channel VARCHAR(40);
ALTER TABLE asset_lifecycle_events ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(160);
UPDATE asset_lifecycle_events SET idempotency_key = id WHERE idempotency_key IS NULL;
ALTER TABLE asset_lifecycle_events ALTER COLUMN idempotency_key SET NOT NULL;

ALTER TABLE assets ADD CONSTRAINT uq_assets_id_tenant UNIQUE (id, tenant_id);
ALTER TABLE asset_lifecycle_events
    ADD CONSTRAINT fk_asset_lifecycle_asset_tenant
    FOREIGN KEY (asset_id, tenant_id) REFERENCES assets(id, tenant_id);
ALTER TABLE asset_lifecycle_events
    ADD CONSTRAINT uq_asset_lifecycle_tenant_idempotency UNIQUE (tenant_id, idempotency_key);
ALTER TABLE asset_lifecycle_events
    ADD CONSTRAINT ck_asset_lifecycle_action
    CHECK (action IN ('transfer', 'revalue', 'impair', 'maintenance', 'dispose'));
ALTER TABLE asset_lifecycle_events
    ADD CONSTRAINT ck_asset_lifecycle_amount_nonnegative CHECK (amount IS NULL OR amount >= 0);

INSERT INTO chart_of_accounts (code, name, type, normal_balance) VALUES
    ('3210', 'Retained Earnings', 'equity', 'credit')
ON CONFLICT (code) DO NOTHING;
