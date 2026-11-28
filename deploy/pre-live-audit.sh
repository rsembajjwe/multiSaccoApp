#!/bin/sh
set -eu

APP_ROOT="${APP_ROOT:-/srv/app}"
CURRENT_LINK="${CURRENT_LINK:-${APP_ROOT}/current}"
PRELIVE_REQUIRE_PAYMENTS="${PRELIVE_REQUIRE_PAYMENTS:-false}"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
failures=0

pass() { printf 'PASS  %s\n' "$*"; }
fail() { printf 'FAIL  %s\n' "$*" >&2; failures=$((failures + 1)); }

check_backend_env() {
    name="$1"
    expected="$2"
    actual="$($COMPOSE exec -T backend printenv "$name" 2>/dev/null || true)"
    if [ "$actual" = "$expected" ]; then
        pass "$name=$expected"
    else
        fail "$name must be $expected (actual: ${actual:-UNSET})"
    fi
}

echo "Tereka Online pre-live audit"
check_backend_env SACCO_DEMO_LOGINS_ENABLED false
check_backend_env SACCO_PRODUCTION_READINESS_ENABLED true
check_backend_env SACCO_TENANT_PURGE_ENABLED false
check_backend_env SACCO_MOBILE_MONEY_REQUIRE_SIGNED_CALLBACKS true
check_backend_env SACCO_DOCUMENT_MALWARE_SCAN_ENABLED true
check_backend_env SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED true

if [ "$PRELIVE_REQUIRE_PAYMENTS" = "true" ]; then
    check_backend_env SACCO_MOBILE_MONEY_RECONCILIATION_ENABLED true
else
    pass "real payment processing remains outside this data-entry audit"
fi

if curl -fsS https://globalntereka.com/actuator/health/readiness | grep -q '"status":"UP"'; then
    pass "public readiness is UP"
else
    fail "public readiness is not UP"
fi

if $COMPOSE ps --format json clamav | grep -q '"Health":"healthy"'; then
    pass "ClamAV container is healthy"
else
    fail "ClamAV container is not healthy"
fi

POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"
query() { $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "$1"; }

failed_migrations="$(query "SELECT COUNT(1) FROM flyway_schema_history WHERE success=false")"
[ "$failed_migrations" = "0" ] && pass "Flyway has no failed migration" || fail "Flyway has $failed_migrations failed migration(s)"

active_demo_users="$(query "SELECT COUNT(1) FROM users WHERE status <> 'suspended' AND (email LIKE '%@platform.local' OR email LIKE '%@greenfields.local' OR email LIKE '%@lakeside.local')")"
[ "$active_demo_users" = "0" ] && pass "no seeded demo user is active" || fail "$active_demo_users seeded demo user(s) remain active"

tenant_count="$(query "SELECT COUNT(1) FROM tenants WHERE id <> 'tenant_platform'")"
printf 'INFO  non-platform tenants requiring owner classification: %s\n' "$tenant_count"

if $COMPOSE exec -T backend sh -c 'test -w /var/lib/sacco/documents'; then
    pass "document storage is writable"
else
    fail "document storage is not writable"
fi

if $COMPOSE exec -T backup sh -c 'test -s /backups/.last-success'; then
    pass "backup success marker exists"
else
    fail "backup success marker is missing"
fi
if $COMPOSE exec -T backup sh -c 'find /backups/.last-success -mmin -1560 -print -quit | grep -q .'; then
    pass "backup success is newer than 26 hours"
else
    fail "latest successful backup is older than 26 hours"
fi
if $COMPOSE exec -T backup sh -c 'db=$(ls -1t /backups/sacco-*.sql.gz 2>/dev/null | head -1); test -n "$db" && test -s "$db" && gzip -t "$db" && test "$(gzip -cd "$db" | wc -c)" -gt 1024'; then
    pass "latest database archive contains validated SQL"
else
    fail "latest database archive is missing, empty, or invalid"
fi
if $COMPOSE exec -T backup sh -c 'docs=$(ls -1t /backups/documents-*.tar.gz 2>/dev/null | head -1); test -n "$docs" && test -s "$docs" && gzip -t "$docs"'; then
    pass "latest document archive is valid"
else
    fail "latest document archive is missing or invalid"
fi
if $COMPOSE exec -T backup sh -c 'test -s /backups/.offsite-verified && find /backups/.offsite-verified -mtime -7 -print -quit | grep -q .'; then
    pass "off-server copy was verified within 7 days"
else
    fail "off-server backup verification is missing or older than 7 days"
fi
if $COMPOSE exec -T backup sh -c 'test -s /backups/.restore-verified && find /backups/.restore-verified -mtime -30 -print -quit | grep -q .'; then
    pass "restore rehearsal was verified within 30 days"
else
    fail "restore rehearsal verification is missing or older than 30 days"
fi

if [ "$failures" -ne 0 ]; then
    printf 'PRELIVE_AUDIT=FAIL failures=%s\n' "$failures" >&2
    exit 1
fi

echo "PRELIVE_AUDIT=PASS"
