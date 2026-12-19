CREATE TABLE financial_setup_progress (
    tenant_id VARCHAR(120) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    step VARCHAR(32) NOT NULL CHECK (step IN (
        'fund-sources', 'withdrawal-fees', 'withdrawal-window', 'loan-charge'
    )),
    completed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (tenant_id, step)
);
