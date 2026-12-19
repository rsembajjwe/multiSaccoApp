#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v258-member-fund-history.tar.gz"
ARCHIVE_SHA256="4c556d5707ee43044ef8dfe0056bbe76b56b31057e8f4c0a1b36cb8fa3e3ddf4"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-member-fund-history-v258"
BACKUP_RAW="$APP_ROOT/holding/pre-v258-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"
CHECK_PREFIX="$APP_ROOT/holding/v258-live-${STAMP}"
SWITCHED=0

test -n "$OLD_RELEASE"
case "$OLD_RELEASE" in
    *-v257) ;;
    *) echo "Expected V257 as the active release, found $OLD_RELEASE" >&2; exit 1 ;;
esac
test -f "$ARCHIVE"
test "$(sha256sum "$ARCHIVE" | awk '{print $1}')" = "$ARCHIVE_SHA256"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for V258"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "255"
curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"'
curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true'

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v258.sql
$COMPOSE cp postgres:/tmp/pre-v258.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v258.sql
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

test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
test -f "$RELEASE/dist-vite/portal/portal.css"
grep -q '20261219-member-fund-history' "$RELEASE/dist-vite/portal/index.html"
grep -q 'data-member-account-fund' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'loadMemberLoanActivity' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'Loan transactions' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'staff-member-fund-card' "$RELEASE/dist-vite/portal/portal.css"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    set +e
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --no-deps --force-recreate caddy
    SWITCHED=0
}

on_exit() {
    status=$?
    trap - EXIT HUP INT TERM
    if [ "$status" -ne 0 ] && [ "$SWITCHED" -eq 1 ]; then
        rollback
    fi
    exit "$status"
}
trap on_exit EXIT HUP INT TERM

ln -sfn "$RELEASE" "$CURRENT_LINK"
SWITCHED=1

echo "==> Recreating Caddy with the V258 portal bundle"
cd "$CURRENT_LINK"
$COMPOSE up -d --no-deps --force-recreate caddy

echo "==> Waiting for production readiness and V258 portal assets"
ok=0
i=1
while [ "$i" -le 60 ]; do
    if curl -fsS -o "$CHECK_PREFIX-readiness.json" https://globalntereka.com/actuator/health/readiness \
        && grep -q '"status":"UP"' "$CHECK_PREFIX-readiness.json" \
        && curl -fsS -o "$CHECK_PREFIX-health.json" https://globalntereka.com/api/v1/health \
        && grep -q '"ok":true' "$CHECK_PREFIX-health.json" \
        && curl -fsS -o "$CHECK_PREFIX-index.html" https://globalntereka.com/portal/ \
        && grep -q '20261219-member-fund-history' "$CHECK_PREFIX-index.html" \
        && curl -fsS -o "$CHECK_PREFIX-portal.js" https://globalntereka.com/portal/portal.js \
        && grep -q 'data-member-account-fund' "$CHECK_PREFIX-portal.js" \
        && grep -q 'loadMemberLoanActivity' "$CHECK_PREFIX-portal.js" \
        && grep -q 'Loan transactions' "$CHECK_PREFIX-portal.js" \
        && curl -fsS -o "$CHECK_PREFIX-portal.css" https://globalntereka.com/portal/portal.css \
        && grep -q 'staff-member-fund-card' "$CHECK_PREFIX-portal.css" \
        && curl -fsS -o "$CHECK_PREFIX-admin.html" https://globalntereka.com/AdminPortal/ \
        && grep -q '20261219-member-fund-history' "$CHECK_PREFIX-admin.html"; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done
test "$ok" -eq 1

echo "==> Verifying schema stability, routing, and live asset integrity"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "255"

PORTAL_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/portal/)"
ADMIN_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/AdminPortal/)"
ROOT_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/)"
MEMBERS_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/api/v1/members)"
LOANS_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' 'https://globalntereka.com/api/v1/loans?search=test')"
test "$PORTAL_STATUS" = "200"
test "$ADMIN_STATUS" = "200"
test "$ROOT_STATUS" = "404"
test "$MEMBERS_STATUS" = "401"
test "$LOANS_STATUS" = "401"

LOCAL_INDEX_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/index.html" | awk '{print $1}')"
LIVE_INDEX_SHA256="$(sha256sum "$CHECK_PREFIX-index.html" | awk '{print $1}')"
LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(sha256sum "$CHECK_PREFIX-portal.js" | awk '{print $1}')"
LOCAL_CSS_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.css" | awk '{print $1}')"
LIVE_CSS_SHA256="$(sha256sum "$CHECK_PREFIX-portal.css" | awk '{print $1}')"
test "$LOCAL_INDEX_SHA256" = "$LIVE_INDEX_SHA256"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"
test "$LOCAL_CSS_SHA256" = "$LIVE_CSS_SHA256"

cat "$CHECK_PREFIX-health.json"
echo
$COMPOSE ps backend caddy postgres backup
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "PORTAL_STATUS=$PORTAL_STATUS"
echo "ADMIN_STATUS=$ADMIN_STATUS"
echo "ROOT_STATUS=$ROOT_STATUS"
echo "MEMBERS_STATUS=$MEMBERS_STATUS"
echo "LOANS_STATUS=$LOANS_STATUS"
echo "LIVE_INDEX_SHA256=$LIVE_INDEX_SHA256"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "LIVE_CSS_SHA256=$LIVE_CSS_SHA256"
echo "BACKUP=$BACKUP"
echo "BACKUP_SHA256=$BACKUP_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"

rm -f "$CHECK_PREFIX-readiness.json" "$CHECK_PREFIX-health.json" "$CHECK_PREFIX-index.html" \
    "$CHECK_PREFIX-portal.js" "$CHECK_PREFIX-portal.css" "$CHECK_PREFIX-admin.html"
SWITCHED=0
trap - EXIT HUP INT TERM
