#!/bin/sh
# Automated PostgreSQL backup sidecar for Tereka Online.
#
# Runs inside a postgres:16-alpine container next to the database service. On a fixed interval it
# takes a validated compressed logical dump plus a matching document archive into /backups, prunes
# backups older than the retention window, and logs success/failure. Restore steps live in
# deploy/RESTORE.md.
#
# Everything is driven by environment variables (see docker-compose.prod.yml):
#   PGHOST, PGUSER, PGPASSWORD, PGDATABASE   - connection (standard libpq vars)
#   BACKUP_INTERVAL_SECONDS                  - seconds between dumps (default 86400 = daily)
#   BACKUP_RETENTION_DAYS                    - delete dumps older than this (default 14)
#   BACKUP_DIR                               - output directory (default /backups)
#   DOCUMENT_SOURCE_DIR                      - mounted document root (default /documents)
set -eu

BACKUP_DIR="${BACKUP_DIR:-/backups}"
BACKUP_INTERVAL_SECONDS="${BACKUP_INTERVAL_SECONDS:-86400}"
BACKUP_RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-14}"
DOCUMENT_SOURCE_DIR="${DOCUMENT_SOURCE_DIR:-/documents}"
BACKUP_RUN_ONCE="${BACKUP_RUN_ONCE:-false}"

mkdir -p "$BACKUP_DIR"

log() {
    echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) [pg-backup] $*"
}

log "started (interval=${BACKUP_INTERVAL_SECONDS}s retention=${BACKUP_RETENTION_DAYS}d dir=${BACKUP_DIR} db=${PGDATABASE:-?} host=${PGHOST:-?})"

while true; do
    stamp="$(date -u +%Y%m%d-%H%M%S)"
    target="${BACKUP_DIR}/sacco-${PGDATABASE:-db}-${stamp}.sql.gz"
    tmp="${target}.partial"
    raw="${BACKUP_DIR}/sacco-${PGDATABASE:-db}-${stamp}.sql.partial"
    documents_target="${BACKUP_DIR}/documents-${stamp}.tar.gz"
    documents_tmp="${documents_target}.partial"

    rm -f "$tmp" "$raw" "$documents_tmp"

    # A direct pg_dump-to-gzip pipeline can publish an empty gzip when pg_dump fails because POSIX
    # sh reports only gzip's status. Write and validate the raw dump before compression instead.
    backup_status=1
    if pg_dump --no-owner --no-privileges --file="$raw" \
            && test -s "$raw" \
            && gzip -9 -c "$raw" > "$tmp" \
            && test -s "$tmp" \
            && gzip -t "$tmp" \
            && tar -C "$DOCUMENT_SOURCE_DIR" -czf "$documents_tmp" . \
            && test -s "$documents_tmp" \
            && gzip -t "$documents_tmp"; then
        mv "$tmp" "$target"
        mv "$documents_tmp" "$documents_target"
        rm -f "$raw"
        database_size="$(wc -c < "$target" 2>/dev/null || echo '?')"
        documents_size="$(wc -c < "$documents_target" 2>/dev/null || echo '?')"
        printf '%s\n' "$stamp" > "${BACKUP_DIR}/.last-success"
        rm -f "${BACKUP_DIR}/.last-failure"
        log "backup ok: database=${target} (${database_size} bytes) documents=${documents_target} (${documents_size} bytes)"
        backup_status=0
    else
        rm -f "$tmp" "$raw" "$documents_tmp"
        printf '%s\n' "$stamp" > "${BACKUP_DIR}/.last-failure"
        log "backup FAILED for ${PGDATABASE:-db} at ${stamp}" >&2
    fi

    # Retention: remove dumps older than the window. Never fail the loop on a prune error.
    find "$BACKUP_DIR" -name "sacco-*.sql.gz" -type f -mtime "+${BACKUP_RETENTION_DAYS}" -delete 2>/dev/null || true
    find "$BACKUP_DIR" -name "documents-*.tar.gz" -type f -mtime "+${BACKUP_RETENTION_DAYS}" -delete 2>/dev/null || true

    if [ "$BACKUP_RUN_ONCE" = "true" ]; then
        exit "$backup_status"
    fi

    sleep "$BACKUP_INTERVAL_SECONDS"
done
