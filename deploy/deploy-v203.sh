#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v203-backend.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-v203"
BACKUP="$APP_ROOT/holding/pre-v203-${STAMP}.sql.gz"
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

echo "==> Verifying Flyway migrations V201 through V203"
MIGRATIONS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT version || ':' || success FROM flyway_schema_history WHERE version IN ('201', '202', '203') ORDER BY installed_rank")"
EXPECTED="$(printf '201:true\n202:true\n203:true')"
test "$MIGRATIONS" = "$EXPECTED" || {
    echo "Migration verification failed: $MIGRATIONS" >&2
    rollback
    exit 1
}

PENDING_VERIFIED="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT COUNT(*) FROM members WHERE status = 'pending_approval' AND kyc_status = 'verified' AND kyc_evidence_backed = TRUE AND kyc_independent_review_confirmed = TRUE AND kyc_verification_method = 'manual' AND kyc_presence_method IN ('in_person', 'video') AND kyc_consent_confirmed = TRUE AND kyc_original_document_seen = TRUE AND kyc_identity_details_match = TRUE AND kyc_photo_match = TRUE AND kyc_review_due_at >= CURRENT_DATE")"
test "$PENDING_VERIFIED" = "0" || {
    echo "Verified members still awaiting activation: $PENDING_VERIFIED" >&2
    rollback
    exit 1
}

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend
echo "$MIGRATIONS"
echo "PENDING_VERIFIED=$PENDING_VERIFIED"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
