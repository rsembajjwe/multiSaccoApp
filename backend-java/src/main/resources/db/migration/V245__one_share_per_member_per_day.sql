UPDATE sacco_annual_deposit_policies
SET daily_share_limit = 1
WHERE prepaid_share_price IS NOT NULL
  AND daily_share_limit IS DISTINCT FROM 1;

ALTER TABLE sacco_annual_deposit_policies
    ADD CONSTRAINT ck_annual_deposit_one_share_per_day
    CHECK (daily_share_limit IS NULL OR daily_share_limit = 1);
