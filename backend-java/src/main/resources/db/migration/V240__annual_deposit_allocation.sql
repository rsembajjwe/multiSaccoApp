CREATE TABLE sacco_annual_deposit_policies (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    policy_year INTEGER NOT NULL CHECK (policy_year BETWEEN 1900 AND 9998),
    share_required BOOLEAN NOT NULL,
    share_purpose VARCHAR(100) NOT NULL,
    PRIMARY KEY (tenant_id, policy_year)
);

CREATE TABLE sacco_annual_deposit_allocations (
    tenant_id VARCHAR(80) NOT NULL,
    policy_year INTEGER NOT NULL,
    purpose VARCHAR(100) NOT NULL,
    percentage NUMERIC(5, 2) NOT NULL CHECK (percentage > 0 AND percentage <= 100),
    PRIMARY KEY (tenant_id, policy_year, purpose),
    FOREIGN KEY (tenant_id, policy_year) REFERENCES sacco_annual_deposit_policies(tenant_id, policy_year) ON DELETE CASCADE
);

CREATE TABLE sacco_split_cash_receipts (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    reference VARCHAR(50) NOT NULL,
    member_id VARCHAR(80) NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    amount NUMERIC(18, 2) NOT NULL CHECK (amount > 0),
    include_share BOOLEAN NOT NULL,
    PRIMARY KEY (tenant_id, reference)
);
