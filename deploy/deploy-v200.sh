#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v200-backend.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-v200"
BACKUP="$APP_ROOT/holding/pre-v200-${STAMP}.sql.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" | gzip -9 > "$BACKUP"
test -s "$BACKUP"
gzip -t "$BACKUP"
echo "BACKUP=$BACKUP"

echo "==> Preparing release $RELEASE"
mkdir -p "$RELEASE"
cp -a "$OLD_RELEASE/." "$RELEASE/"
tar -xzf "$ARCHIVE" -C "$RELEASE"
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend
}

echo "==> Rebuilding backend"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness"
ok=0
i=1
while [ "$i" -le 60 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"'; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done
if [ "$ok" -ne 1 ]; then
    $COMPOSE logs --no-color --tail=180 backend >&2 || true
    rollback
    exit 1
fi

echo "==> Verifying Flyway migration V200"
MIGRATION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT version || ':' || success FROM flyway_schema_history WHERE version = '200'")"
test "$MIGRATION" = "200:true" || {
    echo "Migration V200 verification failed: $MIGRATION" >&2
    rollback
    exit 1
}

LEGACY_ROLES="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT COUNT(*) FROM roles WHERE LOWER(TRIM(name)) IN ('sacco administrator', 'sacco administrator / chairperson')")"
test "$LEGACY_ROLES" = "0" || {
    echo "Legacy administrator roles remain: $LEGACY_ROLES" >&2
    rollback
    exit 1
}

CHAIRS_WITHOUT_APPROVAL="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT COUNT(*) FROM roles chair WHERE LOWER(TRIM(chair.name)) = 'chairperson' AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = chair.id AND rp.permission_id = 'members:approve')")"
test "$CHAIRS_WITHOUT_APPROVAL" = "0" || {
    echo "Chairperson roles missing members:approve: $CHAIRS_WITHOUT_APPROVAL" >&2
    rollback
    exit 1
}

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend
echo "MIGRATION=$MIGRATION"
echo "LEGACY_ROLES=$LEGACY_ROLES"
echo "CHAIRS_WITHOUT_APPROVAL=$CHAIRS_WITHOUT_APPROVAL"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
