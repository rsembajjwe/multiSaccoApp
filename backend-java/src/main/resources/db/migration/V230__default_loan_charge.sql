ALTER TABLE tenants
    ADD COLUMN loan_default_charge NUMERIC(18,2) NOT NULL DEFAULT 0
    CHECK (loan_default_charge >= 0);
