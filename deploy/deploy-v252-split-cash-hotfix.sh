#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v252-split-cash-request-hotfix.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-split-cash-request-hotfix-v252"
BACKUP_RAW="$APP_ROOT/holding/pre-split-cash-hotfix-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for the split-cash request hotfix"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "252"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-split-cash-hotfix.sql
$COMPOSE cp postgres:/tmp/pre-split-cash-hotfix.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-split-cash-hotfix.sql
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
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
grep -q 'Boolean includeShare' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
grep -q 'includeShareSelected' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
grep -q 'includeShare: false' "$RELEASE/dist-vite/portal/portal.js"
grep -q '20261216-split-cash-request-hotfix' "$RELEASE/dist-vite/portal/index.html"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding the backend with the tolerant split-cash request contract"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with cache-busted portal assets"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and corrected portal assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/ | grep -q '20261216-split-cash-request-hotfix' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'includeShare: false' \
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

echo "==> Verifying schema stability and live portal checksums"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "252"

LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
