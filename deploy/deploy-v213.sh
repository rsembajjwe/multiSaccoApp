#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v213-backend.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-v213"
BACKUP_RAW="$APP_ROOT/holding/pre-v213-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v213.sql
$COMPOSE cp postgres:/tmp/pre-v213.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v213.sql
test -s "$BACKUP_RAW"
gzip -9 "$BACKUP_RAW"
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

set_env SACCO_MEMBER_APP_ANDROID_MINIMUM_VERSION_CODE 15
set_env SACCO_MEMBER_APP_ANDROID_LATEST_VERSION_CODE 16

ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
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
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"'; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done
if [ "$ok" -ne 1 ]; then
    $COMPOSE logs --no-color --tail=200 backend >&2 || true
    rollback
    exit 1
fi

MEMBER_LATEST="$($COMPOSE exec -T backend printenv SACCO_MEMBER_APP_ANDROID_LATEST_VERSION_CODE)"
test "$MEMBER_LATEST" = "16" || {
    echo "Member latest-build policy is $MEMBER_LATEST, expected 16" >&2
    rollback
    exit 1
}

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend
echo "MEMBER_LATEST_BUILD=$MEMBER_LATEST"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
