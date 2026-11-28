#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v212-backend.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-v212"
BACKUP_RAW="$APP_ROOT/holding/pre-v212-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v212.sql
$COMPOSE cp postgres:/tmp/pre-v212.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v212.sql
test -s "$BACKUP_RAW"
gzip -9 "$BACKUP_RAW"
test -s "$BACKUP"
gzip -t "$BACKUP"
echo "BACKUP=$BACKUP"

echo "==> Preparing release $RELEASE"
mkdir -p "$RELEASE"
cp -a "$OLD_RELEASE/." "$RELEASE/"
tar -xzf "$ARCHIVE" -C "$RELEASE"

set_env() {
    name="$1"
    value="$2"
    file="$RELEASE/deploy/hetzner.env"
    if grep -q "^${name}=" "$file"; then
        sed -i "s|^${name}=.*|${name}=${value}|" "$file"
    else
        printf '%s=%s\n' "$name" "$value" >> "$file"
    fi
}

set_env SACCO_STAFF_APP_ANDROID_LATEST_VERSION_CODE 38
set_env SACCO_DOCUMENT_MALWARE_SCAN_ENABLED true
set_env SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED true
set_env SACCO_DOCUMENT_MALWARE_SCAN_HOST clamav

ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
}

echo "==> Pulling the pinned malware-scanner image"
cd "$CURRENT_LINK"
if ! $COMPOSE pull clamav; then
    rollback
    exit 1
fi

echo "==> Rebuilding backend and starting required dependencies"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"'; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done
if [ "$ok" -ne 1 ]; then
    $COMPOSE logs --no-color --tail=200 backend clamav >&2 || true
    rollback
    exit 1
fi

echo "==> Verifying Flyway migrations V207 through V212"
MIGRATIONS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT version || ':' || success FROM flyway_schema_history WHERE version IN ('207','208','209','210','211','212') ORDER BY installed_rank")"
EXPECTED="$(printf '207:true\n208:true\n209:true\n210:true\n211:true\n212:true')"
test "$MIGRATIONS" = "$EXPECTED" || {
    echo "Migration verification failed: $MIGRATIONS" >&2
    rollback
    exit 1
}

CLAMAV_HEALTH="$(docker inspect --format='{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' current-clamav-1 2>/dev/null || true)"
test "$CLAMAV_HEALTH" = "healthy" || {
    echo "ClamAV health verification failed: $CLAMAV_HEALTH" >&2
    rollback
    exit 1
}

LATEST_BUILD="$($COMPOSE exec -T backend printenv SACCO_STAFF_APP_ANDROID_LATEST_VERSION_CODE)"
test "$LATEST_BUILD" = "38" || {
    echo "Staff latest-build policy is $LATEST_BUILD, expected 38" >&2
    rollback
    exit 1
}

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend clamav
echo "$MIGRATIONS"
echo "STAFF_LATEST_BUILD=$LATEST_BUILD"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
