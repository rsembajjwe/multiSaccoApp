#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v255-general-loan-member-summaries.tar.gz"
ARCHIVE_SHA256="7c6181e1b7a27899825d024266d2f1241b2684d507e4e883b01af60e34942cbb"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-general-loan-member-summaries-v255"
BACKUP_RAW="$APP_ROOT/holding/pre-v255-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -n "$OLD_RELEASE"
test -f "$ARCHIVE"
test "$(sha256sum "$ARCHIVE" | awk '{print $1}')" = "$ARCHIVE_SHA256"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for V254 and V255"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "253"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v255.sql
$COMPOSE cp postgres:/tmp/pre-v255.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v255.sql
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

test -f "$RELEASE/backend-java/src/main/resources/db/migration/V254__loan_repayment_reversals.sql"
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V255__seed_general_loan_for_unconfigured_saccos.sql"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberResponse.java"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
test -f "$RELEASE/dist-vite/portal/portal.css"
test -f "$RELEASE/dist-vite/portal/admin-workspace.js"
grep -q 'repayments/{repaymentId}/reversal' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanController.java"
grep -q 'GENERAL_LOAN' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/finance/FundTypeProvisioningService.java"
grep -q 'financialsVisible' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberResponse.java"
grep -q '20261217-member-account-summary' "$RELEASE/dist-vite/portal/index.html"
grep -q 'Summary account' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'staff-member-account-grid' "$RELEASE/dist-vite/portal/portal.css"

ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    for version in 254 255; do
        if $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
            "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '$version' AND success" | grep -q '^1$'; then
            # Both migrations are additive and remain compatible with the previous backend.
            cp "$RELEASE/backend-java/src/main/resources/db/migration/V${version}__"*.sql \
               "$OLD_RELEASE/backend-java/src/main/resources/db/migration/"
        fi
    done
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend and applying Flyway V254-V255"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with the verified portal bundle"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and live portal assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/ | grep -q '20261217-member-account-summary' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Summary account' \
        && curl -fsS https://globalntereka.com/portal/portal.css | grep -q 'staff-member-account-grid' \
        && curl -fsS https://globalntereka.com/portal/admin-workspace.js >/dev/null \
        && curl -fsS https://globalntereka.com/AdminPortal/ | grep -q '20261217-member-account-summary'; then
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

echo "==> Verifying database migrations, routing, and live asset integrity"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "255"

MIGRATION_ROWS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM flyway_schema_history WHERE version IN ('254', '255') AND success")"
test "$MIGRATION_ROWS" = "2"

REPAYMENT_REVERSAL_COLUMNS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'loan_repayments' AND column_name IN ('original_repayment_id', 'reversal_reason', 'source_financial_transaction_id', 'security_release_amount')")"
test "$REPAYMENT_REVERSAL_COLUMNS" = "4"

MISSING_LOAN_CATALOGS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM tenants tenant WHERE tenant.id <> 'tenant_platform' AND NOT EXISTS (SELECT 1 FROM financial_products product WHERE product.tenant_id = tenant.id AND LOWER(product.product_type) = 'loan')")"
test "$MISSING_LOAN_CATALOGS" = "0"

ROOT_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/)"
test "$ROOT_STATUS" = "404"

LOCAL_INDEX_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/index.html" | awk '{print $1}')"
LIVE_INDEX_SHA256="$(curl -fsS https://globalntereka.com/portal/ | sha256sum | awk '{print $1}')"
LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
LOCAL_CSS_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.css" | awk '{print $1}')"
LIVE_CSS_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.css | sha256sum | awk '{print $1}')"
LOCAL_ADMIN_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/admin-workspace.js" | awk '{print $1}')"
LIVE_ADMIN_SHA256="$(curl -fsS https://globalntereka.com/portal/admin-workspace.js | sha256sum | awk '{print $1}')"
test "$LOCAL_INDEX_SHA256" = "$LIVE_INDEX_SHA256"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"
test "$LOCAL_CSS_SHA256" = "$LIVE_CSS_SHA256"
test "$LOCAL_ADMIN_SHA256" = "$LIVE_ADMIN_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres backup
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "MIGRATION_ROWS=$MIGRATION_ROWS"
echo "REPAYMENT_REVERSAL_COLUMNS=$REPAYMENT_REVERSAL_COLUMNS"
echo "MISSING_LOAN_CATALOGS=$MISSING_LOAN_CATALOGS"
echo "ROOT_STATUS=$ROOT_STATUS"
echo "LIVE_INDEX_SHA256=$LIVE_INDEX_SHA256"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "LIVE_CSS_SHA256=$LIVE_CSS_SHA256"
echo "LIVE_ADMIN_SHA256=$LIVE_ADMIN_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
