#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v249-secretary-member-registration.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-secretary-registration-v249"
BACKUP_RAW="$APP_ROOT/holding/pre-v249-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v249.sql
$COMPOSE cp postgres:/tmp/pre-v249.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v249.sql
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
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberRegistrationAuthorizationService.java"
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V249__secretary_only_member_registration.sql"
test -f "$RELEASE/dist-vite/portal/portal.js"
grep -q 'MEMBER_REGISTRATION_SECRETARY_REQUIRED' "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/MemberController.java"
grep -q 'Only the currently assigned Secretary can register a new member.' "$RELEASE/dist-vite/portal/portal.js"
grep -q 'Check SACCO name' "$RELEASE/dist-vite/portal/portal.js"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    if $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
        "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '249' AND success" | grep -q '^1$'; then
        # Flyway validation requires an applied migration to remain available after code rollback.
        cp "$RELEASE/backend-java/src/main/resources/db/migration/V249__secretary_only_member_registration.sql" \
           "$OLD_RELEASE/backend-java/src/main/resources/db/migration/"
    fi
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
    $COMPOSE up -d --force-recreate caddy || true
}

echo "==> Rebuilding backend and applying Flyway V249"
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

echo "==> Waiting for production readiness and live assets"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Only the currently assigned Secretary can register a new member.' \
        && curl -fsS https://globalntereka.com/portal/portal.js | grep -q 'Check SACCO name' \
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

echo "==> Verifying migration and Secretary-only role grants"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "249"

NON_SECRETARY_GRANTS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*)
       FROM role_permissions rp
       JOIN roles r ON r.id = rp.role_id
      WHERE rp.permission_id = 'members:create'
        AND r.tenant_id <> 'tenant_platform'
        AND LOWER(TRIM(r.name)) NOT IN ('secretary', 'sacco secretary')")"
test "$NON_SECRETARY_GRANTS" = "0"

LOCAL_PORTAL_SHA256="$(sha256sum "$RELEASE/dist-vite/portal/portal.js" | awk '{print $1}')"
LIVE_PORTAL_SHA256="$(curl -fsS https://globalntereka.com/portal/portal.js | sha256sum | awk '{print $1}')"
test "$LOCAL_PORTAL_SHA256" = "$LIVE_PORTAL_SHA256"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend caddy postgres
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "NON_SECRETARY_GRANTS=$NON_SECRETARY_GRANTS"
echo "LIVE_PORTAL_SHA256=$LIVE_PORTAL_SHA256"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
