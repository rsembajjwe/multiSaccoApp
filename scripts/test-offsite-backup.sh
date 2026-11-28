#!/bin/sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TEST_ROOT="${TMPDIR:-/tmp}/tereka-offsite-test-$$"
BACKUP_ROOT="${TEST_ROOT}/backups"
REMOTE_ROOT="${TEST_ROOT}/remote"
BIN_ROOT="${TEST_ROOT}/bin"
CONFIG_ROOT="${TEST_ROOT}/config"
mkdir -p "$BACKUP_ROOT" "$REMOTE_ROOT" "$BIN_ROOT" "$CONFIG_ROOT"
trap 'rm -rf "$TEST_ROOT"' EXIT

stamp=20261123-120000
printf '%s\n' "$stamp" > "${BACKUP_ROOT}/.last-success"
printf '%s\n' 'CREATE TABLE restore_test (id integer);' | gzip > "${BACKUP_ROOT}/sacco-test-${stamp}.sql.gz"
mkdir -p "${TEST_ROOT}/documents"
printf '%s\n' evidence > "${TEST_ROOT}/documents/kyc.txt"
tar -C "${TEST_ROOT}/documents" -czf "${BACKUP_ROOT}/documents-${stamp}.tar.gz" .
printf '%s\n' '[tereka-crypt]' 'type = crypt' > "${CONFIG_ROOT}/rclone.conf"
chmod 600 "${CONFIG_ROOT}/rclone.conf"

cat > "${BIN_ROOT}/rclone" <<'EOF'
#!/bin/sh
set -eu
command="$1"
shift
case "$command" in
  config)
    test "$1" = show
    printf '%s\n' 'type = crypt'
    ;;
  copyto)
    source_path="$1"
    target_path="$2"
    case "$source_path" in
      *:*) source_path="${FAKE_REMOTE_ROOT}/${source_path#*:}" ;;
    esac
    case "$target_path" in
      *:*)
        if [ "${FAKE_FAIL_UPLOAD:-false}" = "true" ]; then
          exit 1
        fi
        target_path="${FAKE_REMOTE_ROOT}/${target_path#*:}"
        ;;
    esac
    mkdir -p "$(dirname "$target_path")"
    cp "$source_path" "$target_path"
    ;;
  *) exit 1 ;;
esac
EOF
chmod 700 "${BIN_ROOT}/rclone"

PATH="${BIN_ROOT}:$PATH" \
FAKE_REMOTE_ROOT="$REMOTE_ROOT" \
BACKUP_HOST_DIR="$BACKUP_ROOT" \
OFFSITE_REMOTE="tereka-crypt:production" \
RCLONE_CONFIG="${CONFIG_ROOT}/rclone.conf" \
OFFSITE_ALLOW_INSECURE_CONFIG_PERMISSIONS=true \
sh "${ROOT}/deploy/offsite-backup.sh" >/dev/null

test -s "${BACKUP_ROOT}/.offsite-verified"
test -s "${BACKUP_ROOT}/offsite-verification-${stamp}.txt"
test -s "${REMOTE_ROOT}/production/sacco-test-${stamp}.sql.gz"
test -s "${REMOTE_ROOT}/production/documents-${stamp}.tar.gz"
test -s "${REMOTE_ROOT}/production/manifest-${stamp}.sha256"

rm -f "${BACKUP_ROOT}/.offsite-verified"
PATH="${BIN_ROOT}:$PATH" \
FAKE_REMOTE_ROOT="$REMOTE_ROOT" \
FAKE_FAIL_UPLOAD=true \
BACKUP_HOST_DIR="$BACKUP_ROOT" \
OFFSITE_REMOTE="tereka-crypt:production" \
RCLONE_CONFIG="${CONFIG_ROOT}/rclone.conf" \
OFFSITE_ALLOW_INSECURE_CONFIG_PERMISSIONS=true \
sh "${ROOT}/deploy/offsite-backup.sh" >/dev/null
test -s "${BACKUP_ROOT}/.offsite-verified"
grep -Fx 'REMOTE_ACTION=VERIFIED_EXISTING' "${BACKUP_ROOT}/offsite-verification-${stamp}.txt" >/dev/null

failed_stamp=20261123-130000
printf '%s\n' "$failed_stamp" > "${BACKUP_ROOT}/.last-success"
printf '%s\n' 'CREATE TABLE failed_upload (id integer);' | gzip > "${BACKUP_ROOT}/sacco-test-${failed_stamp}.sql.gz"
tar -C "${TEST_ROOT}/documents" -czf "${BACKUP_ROOT}/documents-${failed_stamp}.tar.gz" .
rm -f "${BACKUP_ROOT}/.offsite-verified"
if PATH="${BIN_ROOT}:$PATH" \
    FAKE_REMOTE_ROOT="$REMOTE_ROOT" \
    FAKE_FAIL_UPLOAD=true \
    BACKUP_HOST_DIR="$BACKUP_ROOT" \
    OFFSITE_REMOTE="tereka-crypt:production" \
    RCLONE_CONFIG="${CONFIG_ROOT}/rclone.conf" \
    OFFSITE_ALLOW_INSECURE_CONFIG_PERMISSIONS=true \
    sh "${ROOT}/deploy/offsite-backup.sh" >/dev/null 2>&1; then
    echo "Expected simulated offsite upload failure." >&2
    exit 1
fi
test ! -e "${BACKUP_ROOT}/.offsite-verified"

echo "Encrypted offsite backup test passed (initial upload, idempotent verification, and fail-closed upload handling)."
