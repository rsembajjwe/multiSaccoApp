INSERT INTO chart_of_accounts (code, name, type, normal_balance) VALUES
    ('4010', 'Loan Penalty Income', 'income', 'credit'),
    ('5060', 'Loan Credit Loss Expense', 'expense', 'debit')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE loan_penalty_assessments (
    id VARCHAR(64) PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    loan_id VARCHAR(64) NOT NULL REFERENCES loans(id),
    amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    rate NUMERIC(9,4) NOT NULL CHECK (rate > 0),
    reference VARCHAR(120) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    assessed_by_user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    assessed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_loan_penalty_reference UNIQUE (tenant_id, reference)
);

CREATE INDEX idx_loan_penalty_tenant_loan
    ON loan_penalty_assessments (tenant_id, loan_id, assessed_at DESC);

CREATE TABLE loan_write_offs (
    id VARCHAR(64) PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    loan_id VARCHAR(64) NOT NULL REFERENCES loans(id),
    amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    resolution_reference VARCHAR(160) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    written_off_by_user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    written_off_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_loan_write_off UNIQUE (loan_id),
    CONSTRAINT uq_loan_write_off_resolution UNIQUE (tenant_id, resolution_reference)
);

CREATE INDEX idx_loan_write_off_tenant_date
    ON loan_write_offs (tenant_id, written_off_at DESC);

CREATE TABLE loan_payout_requests (
    id VARCHAR(64) PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    loan_id VARCHAR(64) NOT NULL REFERENCES loans(id),
    amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    channel VARCHAR(24) NOT NULL CHECK (channel IN ('cash', 'bank', 'mobile_money')),
    destination_reference VARCHAR(160),
    idempotency_key VARCHAR(120) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('initiated', 'pending_provider', 'confirmed', 'failed', 'cancelled')),
    provider_reference VARCHAR(160),
    failure_reason VARCHAR(500),
    initiated_by_user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    confirmed_by_user_id VARCHAR(64) REFERENCES users(id),
    initiated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    confirmed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_loan_payout_loan UNIQUE (loan_id),
    CONSTRAINT uq_loan_payout_idempotency UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX idx_loan_payout_tenant_status
    ON loan_payout_requests (tenant_id, status, initiated_at DESC);
