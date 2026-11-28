#!/bin/sh
set -eu

APP_ROOT="${APP_ROOT:-/srv/app}"
CURRENT_LINK="${CURRENT_LINK:-${APP_ROOT}/current}"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

$COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -P pager=off -F '|' -Atc "
SELECT
    t.id,
    t.name,
    t.status,
    (SELECT COUNT(1) FROM users u WHERE u.tenant_id = t.id) AS users,
    (SELECT COUNT(1) FROM members m WHERE m.tenant_id = t.id) AS members,
    (SELECT COUNT(1) FROM financial_transactions f WHERE f.tenant_id = t.id) AS financial_transactions,
    (SELECT COUNT(1) FROM loans l WHERE l.tenant_id = t.id) AS loans,
    (SELECT COUNT(1) FROM tenant_kyc_documents k WHERE k.tenant_id = t.id) AS organization_documents
FROM tenants t
WHERE t.id <> 'tenant_platform'
ORDER BY t.created_at, t.id;
"
