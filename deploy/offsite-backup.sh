#!/bin/sh
set -eu

BACKUP_HOST_DIR="${BACKUP_HOST_DIR:-/srv/app/backups/tereka}"
OFFSITE_REMOTE="${OFFSITE_REMOTE:?Set OFFSITE_REMOTE to an rclone crypt path such as tereka-crypt:production}"
RCLONE_CONFIG="${RCLONE_CONFIG:-${HOME}/.config/rclone/rclone.conf}"
RCLONE_BIN="${RCLONE_BIN:-rclone}"
lock_dir="${BACKUP_HOST_DIR}/.offsite-sync.lock"
verify_dir=""

cleanup() {
    [ -n "$verify_dir" ] && rm -rf "$verify_dir"
    rmdir "$lock_dir" >/dev/null 2>&1 || true
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

command -v "$RCLONE_BIN" >/dev/null
command -v sha256sum >/dev/null
test -s "$RCLONE_CONFIG"
if [ "${OFFSITE_ALLOW_INSECURE_CONFIG_PERMISSIONS:-false}" != "true" ] \
    && find "$RCLONE_CONFIG" -perm /077 -print -quit | grep -q .; then
    echo "rclone configuration permissions must not allow group or other access." >&2
    exit 1
fi

remote_name="${OFFSITE_REMOTE%%:*}"
test "$remote_name" != "$OFFSITE_REMOTE"
if ! "$RCLONE_BIN" config show "$remote_name" | grep -Eq '^type = crypt$'; then
    echo "OFFSITE_REMOTE must reference an rclone crypt remote." >&2
    exit 1
fi

if ! mkdir "$lock_dir" 2>/dev/null; then
    echo "Another offsite backup sync is already running." >&2
    exit 1
fi

test -s "${BACKUP_HOST_DIR}/.last-success"
backup_stamp="$(cat "${BACKUP_HOST_DIR}/.last-success")"
database_archive="$(find "$BACKUP_HOST_DIR" -maxdepth 1 -type f -name "sacco-*-${backup_stamp}.sql.gz" -print -quit)"
documents_archive="${BACKUP_HOST_DIR}/documents-${backup_stamp}.tar.gz"
test -n "$database_archive"
test -s "$database_archive"
test -s "$documents_archive"
gzip -t "$database_archive"
gzip -t "$documents_archive"

database_name="$(basename "$database_archive")"
documents_name="$(basename "$documents_archive")"
manifest_name="manifest-${backup_stamp}.sha256"
manifest_path="${BACKUP_HOST_DIR}/${manifest_name}"
manifest_file="${manifest_path}.partial"
evidence_file="${BACKUP_HOST_DIR}/offsite-verification-${backup_stamp}.txt"
remote_root="${OFFSITE_REMOTE%/}"
verify_dir="$(mktemp -d)"
remote_action="UPLOADED"

if [ -s "$manifest_path" ] && [ -s "$evidence_file" ]; then
    (
        cd "$BACKUP_HOST_DIR"
        sha256sum -c "$manifest_name"
    ) >/dev/null
    manifest_file="$manifest_path"
    remote_action="VERIFIED_EXISTING"
else
    (
        cd "$BACKUP_HOST_DIR"
        sha256sum "$database_name" "$documents_name"
    ) > "$manifest_file"

    "$RCLONE_BIN" copyto "$database_archive" "${remote_root}/${database_name}" --immutable
    "$RCLONE_BIN" copyto "$documents_archive" "${remote_root}/${documents_name}" --immutable
    "$RCLONE_BIN" copyto "$manifest_file" "${remote_root}/${manifest_name}" --immutable
fi

"$RCLONE_BIN" copyto "${remote_root}/${database_name}" "${verify_dir}/${database_name}"
"$RCLONE_BIN" copyto "${remote_root}/${documents_name}" "${verify_dir}/${documents_name}"
"$RCLONE_BIN" copyto "${remote_root}/${manifest_name}" "${verify_dir}/${manifest_name}"

(
    cd "$verify_dir"
    sha256sum -c "$manifest_name"
) >/dev/null

verified_at="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
evidence_tmp="${evidence_file}.partial"
{
    echo "OFFSITE_BACKUP=PASS"
    echo "REMOTE_ACTION=${remote_action}"
    echo "VERIFIED_AT=${verified_at}"
    echo "BACKUP_STAMP=${backup_stamp}"
    echo "DATABASE_ARCHIVE=${database_name}"
    echo "DOCUMENT_ARCHIVE=${documents_name}"
    echo "MANIFEST=${manifest_name}"
    echo "ENCRYPTION_REMOTE=${remote_name}"
} > "$evidence_tmp"

if [ "$manifest_file" != "$manifest_path" ]; then
    mv "$manifest_file" "$manifest_path"
fi
mv "$evidence_tmp" "$evidence_file"
printf '%s\n' "$verified_at" > "${BACKUP_HOST_DIR}/.offsite-verified"
cat "$evidence_file"
