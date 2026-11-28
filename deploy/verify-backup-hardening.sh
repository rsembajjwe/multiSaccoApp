#!/bin/sh
set -eu

CURRENT_DIR="${CURRENT_DIR:-/srv/app/current}"
BACKUP_HOST_DIR="${BACKUP_HOST_DIR:-/srv/app/backups/tereka}"
BACKUP_CONTAINER="${BACKUP_CONTAINER:-current-backup-1}"
BACKEND_CONTAINER="${BACKEND_CONTAINER:-current-backend-1}"

cd "$CURRENT_DIR"
stamp="$(docker exec "$BACKUP_CONTAINER" cat /backups/.last-success)"
database_name="$(grep '^POSTGRES_DB=' deploy/hetzner.env | tail -n 1 | cut -d= -f2-)"
database_file="/backups/sacco-${database_name}-${stamp}.sql.gz"
documents_file="/backups/documents-${stamp}.tar.gz"

database_result="$(docker exec "$BACKUP_CONTAINER" sh -ec \
    'gzip -t "$1"; gzip -dc "$1" | wc -c' sh "$database_file")"
document_result="$(docker exec "$BACKUP_CONTAINER" sh -ec \
    'gzip -t "$1"; tar -tzf "$1" | wc -l' sh "$documents_file")"

test "$database_result" -gt 1024
test "$document_result" -gt 0

echo "VERIFY_STAMP=${stamp}"
echo "SQL_UNCOMPRESSED_BYTES=${database_result}"
echo "DOCUMENT_ARCHIVE_ENTRIES=${document_result}"
docker inspect --format='BACKUP_HEALTH={{.State.Health.Status}}' "$BACKUP_CONTAINER"
docker inspect --format='BACKEND_STATUS={{.State.Status}} BACKEND_STARTED={{.State.StartedAt}}' "$BACKEND_CONTAINER"

if [ -e "${BACKUP_HOST_DIR}/.offsite-verified" ]; then
    echo "OFFSITE_VERIFICATION=PRESENT"
else
    echo "OFFSITE_VERIFICATION=MISSING"
fi

if [ -e "${BACKUP_HOST_DIR}/.restore-verified" ]; then
    echo "RESTORE_DRILL_VERIFICATION=PRESENT"
else
    echo "RESTORE_DRILL_VERIFICATION=MISSING"
fi

curl -fsS https://globalntereka.com/actuator/health/readiness
echo
