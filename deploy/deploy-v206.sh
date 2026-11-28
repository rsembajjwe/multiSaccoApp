#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v206-backend.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-v206"
BACKUP="$APP_ROOT/holding/pre-v206-${STAMP}.sql.gz"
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

echo "==> Verifying Flyway migrations V204 through V206"
MIGRATIONS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT version || ':' || success FROM flyway_schema_history WHERE version IN ('204', '205', '206') ORDER BY installed_rank")"
EXPECTED="$(printf '204:true\n205:true\n206:true')"
test "$MIGRATIONS" = "$EXPECTED" || {
    echo "Migration verification failed: $MIGRATIONS" >&2
    rollback
    exit 1
}

CONSTITUTIONS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT COUNT(*) FROM tenant_kyc_documents WHERE document_type = 'constitution'")"
test "$CONSTITUTIONS" = "0" || {
    echo "Legacy constitution rows remain after V206: $CONSTITUTIONS" >&2
    rollback
    exit 1
}

for route in /api/v1/platform-kyc/saccos /api/v1/tenant-kyc-documents; do
    code="$(curl -sS -o /dev/null -w '%{http_code}' "https://globalntereka.com$route")"
    case "$code" in
        401|403) ;;
        *) echo "Unexpected $route status: $code" >&2; rollback; exit 1 ;;
    esac
done

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend
echo "$MIGRATIONS"
echo "CONSTITUTIONS=$CONSTITUTIONS"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
