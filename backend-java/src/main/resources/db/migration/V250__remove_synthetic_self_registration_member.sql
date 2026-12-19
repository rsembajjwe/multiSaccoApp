-- Public SACCO self-registration formerly inserted the organization itself as a
-- member_type='group' row before onboarding the four officials.  The row was
-- not a person, but it appeared in the member register as <SACCO>-0001.
--
-- Remove only that exact legacy shape after confirming that the four real
-- official assignments exist.  group_officials is a legacy child table with
-- ON DELETE CASCADE.  Every other member foreign key remains restrictive, so
-- Flyway will fail safely instead of deleting a synthetic row that has acquired
-- operational or financial history.
DELETE FROM members member
USING tenants tenant
WHERE member.tenant_id = tenant.id
  AND LOWER(TRIM(COALESCE(member.member_type, ''))) = 'group'
  AND UPPER(TRIM(member.membership_no)) = UPPER(TRIM(tenant.abbreviation)) || '-0001'
  AND LOWER(TRIM(member.full_name)) = LOWER(TRIM(tenant.name))
  AND NOT EXISTS (
      SELECT 1
      FROM sacco_official_assignments assignment
      WHERE assignment.member_id = member.id
  )
  AND 4 = (
      SELECT COUNT(*)
      FROM group_officials legacy_official
      WHERE legacy_official.member_id = member.id
  )
  AND 4 = (
      SELECT COUNT(DISTINCT assignment.office)
      FROM sacco_official_assignments assignment
      WHERE assignment.tenant_id = member.tenant_id
        AND assignment.office IN ('chairperson', 'vice-chairperson', 'secretary', 'treasurer')
  );
