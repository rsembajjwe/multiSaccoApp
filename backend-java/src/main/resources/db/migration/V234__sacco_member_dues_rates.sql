CREATE TABLE sacco_member_dues_rates (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id),
    billing_year INTEGER NOT NULL CHECK (billing_year BETWEEN 2000 AND 9999),
    frequency VARCHAR(12) NOT NULL CHECK (frequency IN ('annual', 'once')),
    new_member_amount NUMERIC(18,2) NOT NULL CHECK (new_member_amount >= 0),
    continuing_member_amount NUMERIC(18,2) NOT NULL CHECK (continuing_member_amount >= 0),
    PRIMARY KEY (tenant_id, billing_year)
);
