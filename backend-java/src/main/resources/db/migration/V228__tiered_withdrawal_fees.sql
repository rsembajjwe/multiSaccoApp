ALTER TABLE financial_transactions
    ADD COLUMN withdrawal_fee NUMERIC(18,2) NOT NULL DEFAULT 0
    CHECK (withdrawal_fee >= 0 AND (type = 'withdrawal' OR withdrawal_fee = 0));

CREATE TABLE withdrawal_fee_tiers (
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    minimum_payout NUMERIC(18,2) NOT NULL CHECK (minimum_payout >= 0),
    upper_limit NUMERIC(18,2) CHECK (upper_limit > minimum_payout),
    fee NUMERIC(18,2) NOT NULL CHECK (fee >= 0),
    PRIMARY KEY (tenant_id, minimum_payout)
);

INSERT INTO chart_of_accounts (code, name, type, normal_balance)
VALUES ('4030', 'Withdrawal Fee Income', 'income', 'credit');
