ALTER TABLE member_subscriptions
    ADD COLUMN complimentary_access_until DATE,
    ADD COLUMN complimentary_reason VARCHAR(240),
    ADD COLUMN complimentary_granted_by VARCHAR(64),
    ADD COLUMN complimentary_granted_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_member_subscriptions_complimentary_access
    ON member_subscriptions (complimentary_access_until)
    WHERE complimentary_access_until IS NOT NULL;
