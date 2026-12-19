CREATE TABLE member_share_openings (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    member_id VARCHAR(80) NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    product_code VARCHAR(40) NOT NULL,
    effective_on DATE NOT NULL,
    units BIGINT NOT NULL CHECK (units > 0),
    unit_price NUMERIC(18, 2) NOT NULL CHECK (unit_price > 0),
    amount NUMERIC(18, 2) NOT NULL CHECK (amount > 0 AND amount = unit_price * units),
    source_reference VARCHAR(120) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, member_id, product_code),
    UNIQUE (tenant_id, source_reference)
);
