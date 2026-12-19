#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v251-automated-receipts-bank-slips.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-automated-receipts-bank-slips-v251"
BACKUP_RAW="$APP_ROOT/holding/pre-v251-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming the production database is ready for V251"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "250"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v251.sql
$COMPOSE cp postgres:/tmp/pre-v251.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v251.sql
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
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V251__automated_receipts_and_bank_slips.sql"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/ReceiptNumbers.java"
test -f "$RELEASE/dist-vite/portal/portal.js"
grep -q 'DEPOSIT_SLIP_REFERENCE_REQUIRED' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
grep -q 'ReceiptNumbers.newStandalone' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/SaccoMemberDuesService.java"
grep -q 'Record bank deposit slip' "$RELEASE/dist-vite/portal/portal.js"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    if $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
        "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '251' AND success" | grep -q '^1$'; then
        # Keep the applied migration available so Flyway validation succeeds on the old code release.
        cp "$RELEASE/backend-java/src/main/resources/db/migration/V251__automated_receipts_and_bank_slips.sql" \
           "$OLD_RELEASE/backend-java/src/main/resources/db/migration/"
    fi
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend and applying Flyway V251"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with the V251 portal assets"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and live assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Record bank deposit slip' \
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

echo "==> Verifying V251 schema and live portal"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "251"

EXTERNAL_REFERENCE_COLUMNS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'financial_transactions' AND column_name = 'external_payment_reference'")"
test "$EXTERNAL_REFERENCE_COLUMNS" = "1"

BANK_SLIP_INDEXES="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'financial_transactions' AND indexname = 'ux_financial_transaction_bank_slip'")"
test "$BANK_SLIP_INDEXES" = "1"

LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "EXTERNAL_REFERENCE_COLUMNS=$EXTERNAL_REFERENCE_COLUMNS"
echo "BANK_SLIP_INDEXES=$BANK_SLIP_INDEXES"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
