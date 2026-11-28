INSERT INTO chart_of_accounts (code, name, type, normal_balance) VALUES
    ('1320', 'Accumulated Asset Impairment', 'asset', 'credit'),
    ('3200', 'Asset Revaluation Reserve', 'equity', 'credit'),
    ('4020', 'Gain on Asset Disposal', 'income', 'credit'),
    ('5070', 'Asset Impairment Expense', 'expense', 'debit'),
    ('5080', 'Loss on Asset Disposal', 'expense', 'debit')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE asset_lifecycle_events (
    id VARCHAR(96) PRIMARY KEY,
    tenant_id VARCHAR(96) NOT NULL,
    asset_id VARCHAR(96) NOT NULL REFERENCES assets(id),
    action VARCHAR(32) NOT NULL,
    previous_value NUMERIC(19,2),
    new_value NUMERIC(19,2),
    amount NUMERIC(19,2),
    previous_location VARCHAR(255),
    new_location VARCHAR(255),
    previous_custodian_user_id VARCHAR(96),
    new_custodian_user_id VARCHAR(96),
    notes TEXT NOT NULL,
    effective_date DATE NOT NULL,
    recorded_by_user_id VARCHAR(96) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_asset_lifecycle_tenant_asset_date
    ON asset_lifecycle_events (tenant_id, asset_id, effective_date, created_at);
