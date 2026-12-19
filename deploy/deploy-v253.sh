#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v253-split-cash-reversals.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-split-cash-reversals-v253"
BACKUP_RAW="$APP_ROOT/holding/pre-v253-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for V253"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "252"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v253.sql
$COMPOSE cp postgres:/tmp/pre-v253.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v253.sql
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
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V253__split_cash_receipt_reversals.sql"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/SplitCashDepositService.java"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
grep -q 'split-cash-deposits/{reference}/reversal' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
grep -q 'SPLIT_CASH_REVERSAL_DATA_MISSING' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FinancialTransactionController.java"
grep -q 'recordCollectionReversal' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/TreasuryCashPostingService.java"
grep -q 'Reverse full split receipt' "$RELEASE/dist-vite/portal/portal.js"
grep -q '20261216-split-cash-reversal' "$RELEASE/dist-vite/portal/index.html"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    if $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
        "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '253' AND success" | grep -q '^1$'; then
        # V253 is additive. Retain the migration in the previous release so Flyway validation succeeds.
        cp "$RELEASE/backend-java/src/main/resources/db/migration/V253__split_cash_receipt_reversals.sql" \
           "$OLD_RELEASE/backend-java/src/main/resources/db/migration/"
    fi
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend and applying Flyway V253"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with reversal portal assets"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and live V253 assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/ | grep -q '20261216-split-cash-reversal' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Reverse full split receipt' \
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

echo "==> Verifying V253 schema and live portal"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "253"

REVERSAL_COLUMNS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'reversed_at' AND table_name IN ('sacco_split_cash_receipts', 'sacco_prepaid_share_slots')")"
test "$REVERSAL_COLUMNS" = "2"

REVERSAL_INDEXES="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' AND indexname IN ('ix_financial_transactions_tenant_reference', 'ix_treasury_cash_entry_receipt_reference', 'ix_split_cash_receipts_member_created')")"
test "$REVERSAL_INDEXES" = "3"

LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "REVERSAL_COLUMNS=$REVERSAL_COLUMNS"
echo "REVERSAL_INDEXES=$REVERSAL_INDEXES"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
