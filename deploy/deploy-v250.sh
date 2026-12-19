#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
ARCHIVE="$APP_ROOT/holding/v250-four-founding-members.tar.gz"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-four-founding-members-v250"
BACKUP_RAW="$APP_ROOT/holding/pre-v250-${STAMP}.sql"
BACKUP="$BACKUP_RAW.gz"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"

test -f "$ARCHIVE"
cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

echo "==> Inspecting the legacy synthetic registration member"
LEGACY_SYNTHETIC_COUNT="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*)
       FROM members member
       JOIN tenants tenant ON tenant.id = member.tenant_id
      WHERE LOWER(TRIM(COALESCE(member.member_type, ''))) = 'group'
        AND UPPER(TRIM(member.membership_no)) = UPPER(TRIM(tenant.abbreviation)) || '-0001'
        AND LOWER(TRIM(member.full_name)) = LOWER(TRIM(tenant.name))
        AND 4 = (SELECT COUNT(*) FROM group_officials legacy WHERE legacy.member_id = member.id)")"
test "$LEGACY_SYNTHETIC_COUNT" -le 1
echo "LEGACY_SYNTHETIC_COUNT=$LEGACY_SYNTHETIC_COUNT"

echo "==> Creating verified PostgreSQL backup"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --file=/tmp/pre-v250.sql
$COMPOSE cp postgres:/tmp/pre-v250.sql "$BACKUP_RAW"
$COMPOSE exec -T postgres rm -f /tmp/pre-v250.sql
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
test -f "$RELEASE/backend-java/src/main/resources/db/migration/V250__remove_synthetic_self_registration_member.sql"
test -f "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/PublicGroupRegistrationController.java"
grep -q 'Self-registration must create exactly four founding members.' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/PublicGroupRegistrationController.java"
if grep -q 'Member group = memberRepository.save' \
    "$RELEASE/backend-java/src/main/java/com/methaltech/sacco/member/PublicGroupRegistrationController.java"; then
    echo "ERROR: release still creates the synthetic organization member" >&2
    exit 1
fi
ln -sfn "$RELEASE" "$CURRENT_LINK"

rollback() {
    echo "ERROR: deployment failed; restoring previous application release" >&2
    if $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
        "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '250' AND success" | grep -q '^1$'; then
        # Flyway validation requires an applied migration to remain available after code rollback.
        cp "$RELEASE/backend-java/src/main/resources/db/migration/V250__remove_synthetic_self_registration_member.sql" \
           "$OLD_RELEASE/backend-java/src/main/resources/db/migration/"
    fi
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --build backend || true
}

echo "==> Rebuilding backend and applying Flyway V250"
cd "$CURRENT_LINK"
if ! $COMPOSE up -d --build backend; then
    rollback
    exit 1
fi

echo "==> Waiting for production readiness"
ok=0
i=1
while [ "$i" -le 90 ]; do
    if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"' \
        && curl -fsS https://globalntereka.com/api/v1/health | grep -q '"ok":true'; then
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

echo "==> Verifying migration and founding-member counts"
MIGRATION_VERSION="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT MAX(version::integer) FROM flyway_schema_history WHERE success")"
test "$MIGRATION_VERSION" = "250"

SYNTHETIC_REGISTRATION_MEMBERS="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*)
       FROM members member
       JOIN tenants tenant ON tenant.id = member.tenant_id
      WHERE LOWER(TRIM(COALESCE(member.member_type, ''))) = 'group'
        AND UPPER(TRIM(member.membership_no)) = UPPER(TRIM(tenant.abbreviation)) || '-0001'
        AND LOWER(TRIM(member.full_name)) = LOWER(TRIM(tenant.name))")"
test "$SYNTHETIC_REGISTRATION_MEMBERS" = "0"

MYTE_MEMBER_COUNT="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM members member JOIN tenants tenant ON tenant.id = member.tenant_id WHERE tenant.abbreviation = 'MYTE'")"
MYTE_GROUP_COUNT="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM members member JOIN tenants tenant ON tenant.id = member.tenant_id WHERE tenant.abbreviation = 'MYTE' AND LOWER(member.member_type) = 'group'")"
MYTE_OFFICIAL_COUNT="$($COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c \
    "SELECT COUNT(*) FROM sacco_official_assignments assignment JOIN tenants tenant ON tenant.id = assignment.tenant_id WHERE tenant.abbreviation = 'MYTE'")"
test "$MYTE_MEMBER_COUNT" = "4"
test "$MYTE_GROUP_COUNT" = "0"
test "$MYTE_OFFICIAL_COUNT" = "4"

curl -fsS https://globalntereka.com/api/v1/health
echo
$COMPOSE ps backend postgres
echo "MIGRATION_VERSION=$MIGRATION_VERSION"
echo "SYNTHETIC_REGISTRATION_MEMBERS=$SYNTHETIC_REGISTRATION_MEMBERS"
echo "MYTE_MEMBER_COUNT=$MYTE_MEMBER_COUNT"
echo "MYTE_GROUP_COUNT=$MYTE_GROUP_COUNT"
echo "MYTE_OFFICIAL_COUNT=$MYTE_OFFICIAL_COUNT"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "DEPLOY_OK=yes"
