#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v248-community-pricing.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-group-pricing-v248"
BACKUP_RAW="$APP_ROOT/holding/pre-v248-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v248.sql
$COMPOSE cp postgres:/tmp/pre-v248.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v248.sql
test -s "$BACKUP_RAW"
gzip -9 "$BACKUP_RAW"
gzip -t "$BACKUP"
BACKUP_SHA256="$(sha256sum "$BACKUP" | awk '{print $1}')"
echo "BACKUP=$BACKUP"
echo "BACKUP_SHA256=$BACKUP_SHA256"

echo "==> Preparing release $RELEASE"
mkdir -p "$RELEASE"
cp -a "$OLD_RELEASE/." "$RELEASE/"
tar -xzf "$ARCHIVE" -C "$RELEASE"
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V248__community_group_registration_pricing.sql"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
test -f "$RELEASE/dist-vite/portal/portal.css"
grep -q 'expectedMemberCount' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'UGX 5,000' "$RELEASE/dist-vite/portal/portal.js"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend and applying Flyway V248"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with the new portal assets"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'expectedMemberCount' \
        && curl -fsS https://globalntereka.com/AdminPortal/ >/dev/null; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done
if [ "$ok" -ne 1 ]; then
    $COMPOSE logs --no-color --tail=200 backend caddy >&2 || true
    rollback
    exit 1
fi

echo "==> Verifying migration and Community pricing"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "248"

PRICING_MISMATCHES="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "WITH self_registered AS (
         SELECT DISTINCT tenant_id
         FROM audit_events
         WHERE action LIKE 'Activated self-registered organization %'
     ), people AS (
         SELECT registration.tenant_id,
                COUNT(member.id) FILTER (
                    WHERE member.member_type IS NULL OR LOWER(member.member_type) <> 'group'
                )::INTEGER AS count
         FROM self_registered registration
         LEFT JOIN members member ON member.tenant_id = registration.tenant_id
         GROUP BY registration.tenant_id
     )
     SELECT COUNT(*)
     FROM people
     JOIN subscriptions subscription ON subscription.tenant_id = people.tenant_id
     WHERE subscription.paid = 0
       AND subscription.status IN ('trial', 'pending_payment')
       AND people.count BETWEEN 0 AND 250
       AND (subscription.package_id <> 'community'
            OR subscription.amount <> people.count * 5000.00
            OR subscription.member_count <> people.count
            OR subscription.billable_members <> people.count
            OR subscription.unit_price <> 5000.00
            OR subscription.tier_id <> 'per_member')")"
test "$PRICING_MISMATCHES" = "0"

MISSING_ESTIMATES="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*)
     FROM audit_events audit
     JOIN sacco_profiles profile ON profile.tenant_id = audit.tenant_id
     WHERE audit.action LIKE 'Activated self-registered organization %'
       AND profile.expected_member_count IS NULL")"
test "$MISSING_ESTIMATES" = "0"

$COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -F '|' -c \
    "WITH self_registered AS (
         SELECT DISTINCT tenant_id
         FROM audit_events
         WHERE action LIKE 'Activated self-registered organization %'
     ), people AS (
         SELECT registration.tenant_id,
                COUNT(member.id) FILTER (
                    WHERE member.member_type IS NULL OR LOWER(member.member_type) <> 'group'
                )::INTEGER AS count
         FROM self_registered registration
         LEFT JOIN members member ON member.tenant_id = registration.tenant_id
         GROUP BY registration.tenant_id
     )
     SELECT 'PRICING', subscription.package_id, subscription.amount, subscription.paid,
            subscription.status, people.count, profile.expected_member_count
     FROM people
     JOIN subscriptions subscription ON subscription.tenant_id = people.tenant_id
     JOIN sacco_profiles profile ON profile.tenant_id = people.tenant_id
     ORDER BY subscription.created_at DESC"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
