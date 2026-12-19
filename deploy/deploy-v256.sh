#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v256-active-loan-register.tar.gz"
ARCHIVE_SHA256="8487508a5c2ade44ac55e5e742738280fa2aad8f6deaf7c14604a21ac2a42806"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-active-loan-register-v256"
BACKUP_RAW="$APP_ROOT/holding/pre-v256-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -n "$OLD_RELEASE"
test -f "$ARCHIVE"
test "$(sha256sum "$ARCHIVE" | awk '{print $1}')" = "$ARCHIVE_SHA256"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for V256"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "255"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v256.sql
$COMPOSE cp postgres:/tmp/pre-v256.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v256.sql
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

test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanController.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepaymentRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepaymentScheduleRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanResponse.java"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
test -f "$RELEASE/dist-vite/portal/portal.css"
grep -q 'searchRegister' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepository.java"
grep -q 'summarizeByLoanIdIn' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepaymentRepository.java"
grep -q 'memberName' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanResponse.java"
grep -q 'renderStaffLoanRegister' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'loan-register-card' "$RELEASE/dist-vite/portal/portal.css"
grep -q '20261217-active-loan-register' "$RELEASE/dist-vite/portal/index.html"

ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend with the active-loan register API"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with the cache-busted portal bundle"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and V256 portal assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/ | grep -q '20261217-active-loan-register' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'renderStaffLoanRegister' \
        && curl -fsS https://globalntereka.com/portal/portal.css | grep -q 'loan-register-card' \
        && curl -fsS https://globalntereka.com/AdminPortal/ | grep -q '20261217-active-loan-register'; then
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

echo "==> Verifying schema stability, routing, and live asset integrity"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "255"

ROOT_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/)"
test "$ROOT_STATUS" = "404"

LOCAL_INDEX_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/index.html" | awk '{print $1}')"
LIVE_INDEX_SHA256="$(curl -fsS https://globalntereka.com/portal/ | sha256sum | awk '{print $1}')"
LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
LOCAL_CSS_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.css" | awk '{print $1}')"
LIVE_CSS_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.css | sha256sum | awk '{print $1}')"
test "$LOCAL_INDEX_SHA256" = "$LIVE_INDEX_SHA256"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"
test "$LOCAL_CSS_SHA256" = "$LIVE_CSS_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres backup
echo "MIGRATION_BEFORE=$MIGRATION_BEFORE"
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "ROOT_STATUS=$ROOT_STATUS"
echo "LIVE_INDEX_SHA256=$LIVE_INDEX_SHA256"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "LIVE_CSS_SHA256=$LIVE_CSS_SHA256"
echo "BACKUP=$BACKUP"
echo "BACKUP_SHA256=$BACKUP_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
