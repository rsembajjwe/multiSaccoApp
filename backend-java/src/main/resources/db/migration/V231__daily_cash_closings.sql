CREATE TABLE treasury_cash_closings (
    id varchar(64) PRIMARY KEY,
    tenant_id varchar(64) NOT NULL REFERENCES tenants(id),
    closing_date date NOT NULL,
    opening_cash numeric(18,2) NOT NULL,
    receipts numeric(18,2) NOT NULL CHECK (receipts >= 0),
    payouts numeric(18,2) NOT NULL CHECK (payouts >= 0),
    actual_cash numeric(18,2) NOT NULL CHECK (actual_cash >= 0),
    ledger_marker varchar(160) NOT NULL,
    count_note varchar(500) NOT NULL,
    counted_by varchar(64) NOT NULL REFERENCES users(id),
    counted_at timestamptz NOT NULL DEFAULT now(),
    reviewed_by varchar(64) REFERENCES users(id),
    reviewed_at timestamptz,
    CHECK (reviewed_by IS NULL OR reviewed_by <> counted_by)
);
CREATE INDEX ix_cash_closing_tenant_day ON treasury_cash_closings(tenant_id, closing_date, counted_at DESC);
