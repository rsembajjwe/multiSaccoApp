-- Self-service group registration is available to Community SACCOs (4-250 expected people).
-- The expected count is a planning estimate; invoices continue to use actual registered people.
ALTER TABLE sacco_profiles
    ADD COLUMN expected_member_count INTEGER;

ALTER TABLE sacco_profiles
    ADD CONSTRAINT ck_sacco_profiles_expected_members
        CHECK (expected_member_count IS NULL OR expected_member_count BETWEEN 4 AND 250);

-- Backfill the estimate for groups that registered before the field existed. The synthetic
-- member_type='group' record identifies the organization and is deliberately not a billable person.
WITH self_registered AS (
    SELECT DISTINCT tenant_id
    FROM audit_events
    WHERE action LIKE 'Activated self-registered organization %'
), self_registered_people AS (
    SELECT registration.tenant_id,
           COUNT(member.id) FILTER (
               WHERE member.member_type IS NULL OR LOWER(member.member_type) <> 'group'
           )::INTEGER AS people
    FROM self_registered registration
    LEFT JOIN members member ON member.tenant_id = registration.tenant_id
    GROUP BY registration.tenant_id
)
UPDATE sacco_profiles profile
SET expected_member_count = GREATEST(4, people.people),
    updated_at = CURRENT_TIMESTAMP
FROM self_registered_people people
WHERE profile.tenant_id = people.tenant_id
  AND profile.expected_member_count IS NULL
  AND people.people <= 250;

-- Repair only wholly unpaid self-registered Starter trials. Paid fixed-tier subscriptions are
-- financial records and are intentionally left untouched for manual reconciliation.
WITH self_registered AS (
    SELECT DISTINCT tenant_id
    FROM audit_events
    WHERE action LIKE 'Activated self-registered organization %'
), self_registered_people AS (
    SELECT registration.tenant_id,
           COUNT(member.id) FILTER (
               WHERE member.member_type IS NULL OR LOWER(member.member_type) <> 'group'
           )::INTEGER AS people
    FROM self_registered registration
    LEFT JOIN members member ON member.tenant_id = registration.tenant_id
    GROUP BY registration.tenant_id
)
UPDATE subscriptions subscription
SET package_id = 'community',
    amount = people.people * 5000.00,
    member_count = people.people,
    billable_members = people.people,
    unit_price = 5000.00,
    tier_id = 'per_member',
    tier_label = 'Up to 250 members',
    billing_description = 'UGX 5,000 per registered member annually',
    updated_at = CURRENT_TIMESTAMP
FROM self_registered_people people
WHERE subscription.tenant_id = people.tenant_id
  AND subscription.package_id = 'starter'
  AND subscription.paid = 0
  AND subscription.status IN ('trial', 'pending_payment')
  AND people.people BETWEEN 0 AND 250;

UPDATE tenants tenant
SET package_id = 'community',
    updated_at = CURRENT_TIMESTAMP
WHERE tenant.package_id = 'starter'
  AND EXISTS (
      SELECT 1
      FROM audit_events audit
      JOIN subscriptions subscription ON subscription.tenant_id = audit.tenant_id
      WHERE audit.tenant_id = tenant.id
        AND audit.action LIKE 'Activated self-registered organization %'
        AND subscription.package_id = 'community'
  );
