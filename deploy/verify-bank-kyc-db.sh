#!/bin/sh
set -eu

cd /srv/app/current
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

$COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -F '|' -c "
SELECT version, success
FROM flyway_schema_history
WHERE version = '198';

SELECT column_name
FROM information_schema.columns
WHERE table_name = 'sacco_payment_accounts'
  AND column_name IN (
    'verification_status',
    'bank_document_storage_key',
    'submitted_at',
    'reviewed_at',
    'review_reason'
  )
ORDER BY column_name;

SELECT verification_status, COUNT(*)
FROM sacco_payment_accounts
GROUP BY verification_status
ORDER BY verification_status;
"
