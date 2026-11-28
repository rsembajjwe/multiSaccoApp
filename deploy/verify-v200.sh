#!/bin/sh
set -eu

cd /srv/app/current
compose() {
    docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml "$@"
}

POSTGRES_USER="$(compose exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$(compose exec -T postgres printenv POSTGRES_DB)"

compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "
SELECT 'CHAIR_OFFICIALS', COUNT(*)
FROM sacco_official_assignments
WHERE office = 'chairperson';

SELECT 'CHAIR_APPROVAL_GAPS', COUNT(*)
FROM sacco_official_assignments official
JOIN members member ON member.id = official.member_id
WHERE official.office = 'chairperson'
  AND member.linked_user_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM user_roles user_role
      JOIN roles role ON role.id = user_role.role_id
      JOIN role_permissions role_permission
        ON role_permission.role_id = role.id
       AND role_permission.permission_id = 'members:approve'
      WHERE user_role.user_id = member.linked_user_id
        AND user_role.tenant_id = official.tenant_id
        AND LOWER(TRIM(role.name)) = 'chairperson'
  );
"

curl -fsS https://globalntereka.com/actuator/health/readiness
echo
