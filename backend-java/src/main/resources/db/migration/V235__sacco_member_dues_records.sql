CREATE TABLE sacco_member_dues (
    id VARCHAR(80) PRIMARY KEY,
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id),
    member_id VARCHAR(80) NOT NULL REFERENCES members(id),
    billing_year INTEGER NOT NULL,
    frequency VARCHAR(12) NOT NULL CHECK (frequency IN ('annual', 'once')),
    amount NUMERIC(18,2) NOT NULL CHECK (amount >= 0),
    payment_method VARCHAR(12) NOT NULL CHECK (payment_method IN ('cash', 'mobile_money')),
    status VARCHAR(12) NOT NULL CHECK (status IN ('pending', 'paid')),
    receipt_reference VARCHAR(80),
    mobile_reference VARCHAR(36) UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    paid_at TIMESTAMP WITH TIME ZONE,
    UNIQUE (tenant_id, member_id, billing_year)
);

CREATE UNIQUE INDEX ux_sacco_dues_receipt
    ON sacco_member_dues (tenant_id, UPPER(receipt_reference))
    WHERE receipt_reference IS NOT NULL;
