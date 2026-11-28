ALTER TABLE sacco_profiles
    ADD COLUMN IF NOT EXISTS loan_max_dsr_percent INTEGER NOT NULL DEFAULT 100,
    ADD COLUMN IF NOT EXISTS loan_approval_single_max DECIMAL(19, 2) NOT NULL DEFAULT 500000,
    ADD COLUMN IF NOT EXISTS loan_approval_dual_max DECIMAL(19, 2) NOT NULL DEFAULT 5000000,
    ADD COLUMN IF NOT EXISTS loan_interest_method VARCHAR(32) NOT NULL DEFAULT 'flat',
    ADD COLUMN IF NOT EXISTS loan_penalty_rate DECIMAL(9, 4) NOT NULL DEFAULT 0;

ALTER TABLE sacco_profiles
    ADD CONSTRAINT chk_sacco_profile_loan_max_dsr
        CHECK (loan_max_dsr_percent BETWEEN 1 AND 1000),
    ADD CONSTRAINT chk_sacco_profile_loan_approval_thresholds
        CHECK (loan_approval_single_max > 0 AND loan_approval_dual_max >= loan_approval_single_max),
    ADD CONSTRAINT chk_sacco_profile_loan_interest_method
        CHECK (loan_interest_method IN ('flat', 'reducing_balance')),
    ADD CONSTRAINT chk_sacco_profile_loan_penalty_rate
        CHECK (loan_penalty_rate BETWEEN 0 AND 100);
