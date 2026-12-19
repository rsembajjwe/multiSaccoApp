#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v257-guarantee-closed-loan-register.tar.gz"
ARCHIVE_SHA256="56e2ba03cf81dffa81d609ee5616682cb079ac28147f48db7d25d1650aaa0b2a"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-guarantee-closed-loan-register-v257"
BACKUP_RAW="$APP_ROOT/holding/pre-v257-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -n "$OLD_RELEASE"
test -f "$ARCHIVE"
test "$(sha256sum "$ARCHIVE" | awk '{print $1}')" = "$ARCHIVE_SHA256"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Confirming production is ready for V257"
MIGRATION_BEFORE="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_BEFORE" = "255"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v257.sql
$COMPOSE cp postgres:/tmp/pre-v257.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v257.sql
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

test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanGuaranteeRegisterService.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanGuarantorRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRecoveryAllocationRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberController.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberRepository.java"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberResponse.java"
test -f "$RELEASE/dist-vite/portal/index.html"
test -f "$RELEASE/dist-vite/portal/portal.js"
test -f "$RELEASE/dist-vite/portal/portal.css"
grep -q 'LoanGuaranteeRegisterService' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberController.java"
grep -q 'summarizePostedDemandByGuarantorIdIn' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/loan/LoanRecoveryAllocationRepository.java"
grep -q 'guaranteeDemandedAmount' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberResponse.java"
grep -q 'staffLoanStatus' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'Loan guarantees' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'staff-member-guarantees' "$RELEASE/dist-vite/portal/portal.css"
grep -q '20261217-loan-guarantee-register' "$RELEASE/dist-vite/portal/index.html"

ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend with the member guarantee register API"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Recreating Caddy with the V257 portal bundle"
if ! $COMPOSE up -d --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness and V257 portal assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/ | grep -q '20261217-loan-guarantee-register' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'staffLoanStatus' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Loan guarantees' \
        && curl -fsS https://globalntereka.com/portal/portal.css | grep -q 'staff-member-guarantees' \
        && curl -fsS https://globalntereka.com/AdminPortal/ | grep -q '20261217-loan-guarantee-register'; then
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
MEMBERS_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' https://globalntereka.com/api/v1/members)"
CLOSED_LOANS_STATUS="$(curl -sS -o /dev/null -w '%{http_code}' 'https://globalntereka.com/api/v1/loans?status=paid')"
test "$ROOT_STATUS" = "404"
test "$MEMBERS_STATUS" = "401"
test "$CLOSED_LOANS_STATUS" = "401"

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
echo "MEMBERS_STATUS=$MEMBERS_STATUS"
echo "CLOSED_LOANS_STATUS=$CLOSED_LOANS_STATUS"
echo "LIVE_INDEX_SHA256=$LIVE_INDEX_SHA256"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "LIVE_CSS_SHA256=$LIVE_CSS_SHA256"
echo "BACKUP=$BACKUP"
echo "BACKUP_SHA256=$BACKUP_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
