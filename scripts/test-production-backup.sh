#!/bin/sh
set -eu

REPO_ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
WORK_ROOT="${TMPDIR:-/tmp}/tereka-backup-test-$$"
SUCCESS_ROOT="${WORK_ROOT}/success"
FAILURE_ROOT="${WORK_ROOT}/failure"
FAKE_BIN="${WORK_ROOT}/bin"
DOCUMENTS="${WORK_ROOT}/documents"

cleanup() { rm -rf "$WORK_ROOT"; }
trap cleanup EXIT INT TERM

mkdir -p "$SUCCESS_ROOT" "$FAILURE_ROOT" "$FAKE_BIN" "$DOCUMENTS"
printf 'sample evidence\n' > "${DOCUMENTS}/kyc.txt"

cat > "${FAKE_BIN}/pg_dump" <<'EOF'
#!/bin/sh
for argument in "$@"; do
    case "$argument" in
        --file=*) target="${argument#--file=}" ;;
    esac
done
test -n "${target:-}"
printf '%s\n' '-- PostgreSQL database dump' 'CREATE TABLE readiness_test (id integer);' > "$target"
EOF
chmod +x "${FAKE_BIN}/pg_dump"

PATH="${FAKE_BIN}:$PATH" \
BACKUP_RUN_ONCE=true \
BACKUP_DIR="$SUCCESS_ROOT" \
DOCUMENT_SOURCE_DIR="$DOCUMENTS" \
PGDATABASE=readiness \
sh "${REPO_ROOT}/deploy/backup.sh"

database_archive="$(find "$SUCCESS_ROOT" -name 'sacco-readiness-*.sql.gz' -type f | head -1)"
document_archive="$(find "$SUCCESS_ROOT" -name 'documents-*.tar.gz' -type f | head -1)"
test -s "$database_archive"
test -s "$document_archive"
gzip -t "$database_archive"
gzip -t "$document_archive"
test -s "${SUCCESS_ROOT}/.last-success"

cat > "${FAKE_BIN}/pg_dump" <<'EOF'
#!/bin/sh
exit 1
EOF
chmod +x "${FAKE_BIN}/pg_dump"

if PATH="${FAKE_BIN}:$PATH" \
        BACKUP_RUN_ONCE=true \
        BACKUP_DIR="$FAILURE_ROOT" \
        DOCUMENT_SOURCE_DIR="$DOCUMENTS" \
        PGDATABASE=readiness \
        sh "${REPO_ROOT}/deploy/backup.sh"; then
    echo "backup unexpectedly succeeded when pg_dump failed" >&2
    exit 1
fi

test -s "${FAILURE_ROOT}/.last-failure"
if find "$FAILURE_ROOT" -name 'sacco-*.sql.gz' -type f | grep -q .; then
    echo "failed database dump was published" >&2
    exit 1
fi

echo "Production backup tests passed (validated database/documents and fail-closed pg_dump handling)."
