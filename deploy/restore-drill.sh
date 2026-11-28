#!/bin/sh
set -eu

BACKUP_HOST_DIR="${BACKUP_HOST_DIR:-/srv/app/backups/tereka}"
POSTGRES_IMAGE="${POSTGRES_IMAGE:-postgres:16-alpine}"
DRILL_DATABASE="restore_drill"
run_stamp="$(date -u +%Y%m%d-%H%M%S)"
container_name="tereka-restore-drill-${run_stamp}"
documents_dir="$(mktemp -d)"
started_at="$(date +%s)"

cleanup() {
    docker rm -f "$container_name" >/dev/null 2>&1 || true
    rm -rf "$documents_dir"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

test -s "${BACKUP_HOST_DIR}/.last-success"
backup_stamp="$(cat "${BACKUP_HOST_DIR}/.last-success")"
database_archive="$(find "$BACKUP_HOST_DIR" -maxdepth 1 -type f -name "sacco-*-${backup_stamp}.sql.gz" -print -quit)"
documents_archive="${BACKUP_HOST_DIR}/documents-${backup_stamp}.tar.gz"

test -n "$database_archive"
test -s "$database_archive"
test -s "$documents_archive"
gzip -t "$database_archive"
gzip -t "$documents_archive"

if tar -tzf "$documents_archive" | grep -Eq '(^/|(^|/)\.\.(/|$))'; then
    echo "Document archive contains an unsafe path." >&2
    exit 1
fi

tar -xzf "$documents_archive" -C "$documents_dir"
document_files="$(find "$documents_dir" -type f | wc -l | tr -d ' ')"
test "$document_files" -gt 0

docker image inspect "$POSTGRES_IMAGE" >/dev/null
docker run -d --name "$container_name" \
    --label tereka.restore-drill=true \
    --network none \
    --tmpfs /var/lib/postgresql/data:rw,noexec,nosuid,size=512m \
    --tmpfs /var/run/postgresql:rw,noexec,nosuid,size=16m \
    --tmpfs /tmp:rw,noexec,nosuid,size=64m \
    -e POSTGRES_HOST_AUTH_METHOD=trust \
    -e "POSTGRES_DB=${DRILL_DATABASE}" \
    -v "${BACKUP_HOST_DIR}:/backups:ro" \
    "$POSTGRES_IMAGE" >/dev/null

attempt=0
until docker exec "$container_name" pg_isready -U postgres -d "$DRILL_DATABASE" >/dev/null 2>&1; do
    attempt=$((attempt + 1))
    if [ "$attempt" -ge 30 ]; then
        docker logs "$container_name" >&2 || true
        exit 1
    fi
    sleep 2
done

archive_name="/backups/$(basename "$database_archive")"
docker exec "$container_name" sh -ec \
    'gzip -dc "$1" | psql -v ON_ERROR_STOP=1 -U postgres -d "$2"' \
    sh "$archive_name" "$DRILL_DATABASE" >/dev/null

query() {
    docker exec "$container_name" psql -U postgres -d "$DRILL_DATABASE" -Atc "$1"
}

public_tables="$(query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='public'")"
migration_rows="$(query "SELECT COUNT(*) FROM flyway_schema_history")"
failed_migrations="$(query "SELECT COUNT(*) FROM flyway_schema_history WHERE success=false")"
tenant_rows="$(query "SELECT COUNT(*) FROM tenants")"

test "$public_tables" -gt 10
test "$migration_rows" -gt 0
test "$failed_migrations" -eq 0
test "$tenant_rows" -gt 0

finished_at="$(date +%s)"
duration_seconds=$((finished_at - started_at))
verified_at="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
evidence_file="${BACKUP_HOST_DIR}/restore-drill-${run_stamp}.txt"
evidence_tmp="${evidence_file}.partial"

{
    echo "RESTORE_DRILL=PASS"
    echo "VERIFIED_AT=${verified_at}"
    echo "BACKUP_STAMP=${backup_stamp}"
    echo "DATABASE_ARCHIVE=$(basename "$database_archive")"
    echo "DOCUMENT_ARCHIVE=$(basename "$documents_archive")"
    echo "PUBLIC_TABLES=${public_tables}"
    echo "FLYWAY_MIGRATIONS=${migration_rows}"
    echo "FAILED_MIGRATIONS=${failed_migrations}"
    echo "TENANTS=${tenant_rows}"
    echo "DOCUMENT_FILES=${document_files}"
    echo "DURATION_SECONDS=${duration_seconds}"
} > "$evidence_tmp"

mv "$evidence_tmp" "$evidence_file"
printf '%s\n' "$verified_at" > "${BACKUP_HOST_DIR}/.restore-verified"
cat "$evidence_file"
