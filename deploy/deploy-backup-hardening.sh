#!/bin/sh
set -eu

APP_ROOT="${APP_ROOT:-/srv/app}"
CURRENT_DIR="${CURRENT_DIR:-${APP_ROOT}/current}"
UPLOAD_DIR="${UPLOAD_DIR:-${APP_ROOT}/holding/backup-hardening}"
BACKUP_HOST_DIR="${BACKUP_HOST_DIR:-${APP_ROOT}/backups/tereka}"
COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-current}"
ROLLBACK_DIR="${UPLOAD_DIR}/rollback-$(date -u +%Y%m%d-%H%M%S)"

require_file() {
    if [ ! -f "$1" ]; then
        echo "Missing deployment file: $1" >&2
        exit 1
    fi
}

require_file "${UPLOAD_DIR}/backup.sh"
require_file "${UPLOAD_DIR}/docker-compose.prod.yml"
require_file "${CURRENT_DIR}/docker-compose.yml"
require_file "${CURRENT_DIR}/deploy/hetzner.env"

mkdir -p "$ROLLBACK_DIR" "$BACKUP_HOST_DIR"
chmod 700 "$BACKUP_HOST_DIR"
cp "${CURRENT_DIR}/deploy/backup.sh" "${ROLLBACK_DIR}/backup.sh"
cp "${CURRENT_DIR}/docker-compose.prod.yml" "${ROLLBACK_DIR}/docker-compose.prod.yml"
cp "${CURRENT_DIR}/deploy/hetzner.env" "${ROLLBACK_DIR}/hetzner.env"

compose() {
    docker compose -p "$COMPOSE_PROJECT_NAME" \
        --env-file "${CURRENT_DIR}/deploy/hetzner.env" \
        -f "${CURRENT_DIR}/docker-compose.yml" \
        -f "${CURRENT_DIR}/docker-compose.prod.yml" "$@"
}

rollback() {
    echo "Backup deployment failed; restoring previous configuration." >&2
    cp "${ROLLBACK_DIR}/backup.sh" "${CURRENT_DIR}/deploy/backup.sh"
    cp "${ROLLBACK_DIR}/docker-compose.prod.yml" "${CURRENT_DIR}/docker-compose.prod.yml"
    cp "${ROLLBACK_DIR}/hetzner.env" "${CURRENT_DIR}/deploy/hetzner.env"
    compose up -d --no-deps --force-recreate backup || true
}

if docker inspect "${COMPOSE_PROJECT_NAME}-backup-1" >/dev/null 2>&1; then
    docker cp "${COMPOSE_PROJECT_NAME}-backup-1:/backups/." "$BACKUP_HOST_DIR/" || {
        rollback
        exit 1
    }
fi

previous_stamp=""
if [ -s "${BACKUP_HOST_DIR}/.last-success" ]; then
    previous_stamp="$(cat "${BACKUP_HOST_DIR}/.last-success")"
fi

cp "${UPLOAD_DIR}/backup.sh" "${CURRENT_DIR}/deploy/backup.sh"
cp "${UPLOAD_DIR}/docker-compose.prod.yml" "${CURRENT_DIR}/docker-compose.prod.yml"
chmod 700 "${CURRENT_DIR}/deploy/backup.sh"

set_env() {
    key="$1"
    value="$2"
    temp_file="${CURRENT_DIR}/deploy/hetzner.env.tmp"
    grep -v "^${key}=" "${CURRENT_DIR}/deploy/hetzner.env" > "$temp_file" || true
    printf '%s=%s\n' "$key" "$value" >> "$temp_file"
    mv "$temp_file" "${CURRENT_DIR}/deploy/hetzner.env"
}

set_env BACKUP_HOST_DIR "$BACKUP_HOST_DIR"
set_env BACKUP_INTERVAL_SECONDS 86400
set_env BACKUP_RETENTION_DAYS 30
set_env BACKUP_HEALTH_MAX_AGE_MINUTES 1560

if ! compose config --quiet; then
    rollback
    exit 1
fi

if ! compose up -d --no-deps --force-recreate backup; then
    rollback
    exit 1
fi

attempt=0
stamp=""
database_name="$(grep '^POSTGRES_DB=' "${CURRENT_DIR}/deploy/hetzner.env" | tail -n 1 | cut -d= -f2-)"
while [ "$attempt" -lt 36 ]; do
    stamp="$(docker exec "${COMPOSE_PROJECT_NAME}-backup-1" sh -c 'cat /backups/.last-success 2>/dev/null || true' | tr -d '\r\n')"
    if [ -n "$stamp" ] && [ "$stamp" != "$previous_stamp" ] \
        && docker exec "${COMPOSE_PROJECT_NAME}-backup-1" test -s "/backups/sacco-${database_name}-${stamp}.sql.gz" \
        && docker exec "${COMPOSE_PROJECT_NAME}-backup-1" test -s "/backups/documents-${stamp}.tar.gz"; then
        break
    fi
    attempt=$((attempt + 1))
    sleep 5
done

health="$(docker inspect --format='{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "${COMPOSE_PROJECT_NAME}-backup-1" 2>/dev/null || true)"
if [ -z "$stamp" ] || [ "$stamp" = "$previous_stamp" ]; then
    docker logs --tail 50 "${COMPOSE_PROJECT_NAME}-backup-1" >&2 || true
    rollback
    exit 1
fi

database_file="/backups/sacco-${database_name}-${stamp}.sql.gz"
documents_file="/backups/documents-${stamp}.tar.gz"

if ! docker exec "${COMPOSE_PROJECT_NAME}-backup-1" sh -ec \
    "test -s '$database_file'; gzip -t '$database_file'; test \"\$(gzip -dc '$database_file' | wc -c)\" -gt 1024; test -s '$documents_file'; gzip -t '$documents_file'"; then
    rollback
    exit 1
fi

database_bytes="$(docker exec "${COMPOSE_PROJECT_NAME}-backup-1" sh -c "wc -c < '$database_file'" | tr -d ' ')"
documents_bytes="$(docker exec "${COMPOSE_PROJECT_NAME}-backup-1" sh -c "wc -c < '$documents_file'" | tr -d ' ')"
echo "BACKUP_HARDENING=PASS"
echo "BACKUP_CONTAINER_HEALTH=${health}"
echo "BACKUP_STAMP=${stamp}"
echo "DATABASE_ARCHIVE_BYTES=${database_bytes}"
echo "DOCUMENT_ARCHIVE_BYTES=${documents_bytes}"
echo "ROLLBACK_DIR=${ROLLBACK_DIR}"
