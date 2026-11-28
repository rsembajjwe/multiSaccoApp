#!/bin/sh
set -eu

CONFIG_DIR="${CONFIG_DIR:-/srv/app/config}"
PASSWORD_FILE="${RCLONE_PASSWORD_FILE:-${CONFIG_DIR}/rclone-config-password}"
PASSWORD_COMMAND="${RCLONE_PASSWORD_COMMAND_PATH:-${CONFIG_DIR}/read-rclone-pass.sh}"
ENVIRONMENT_FILE="${OFFSITE_ENVIRONMENT_FILE:-${CONFIG_DIR}/offsite-backup.env}"
RCLONE_CONFIG="${RCLONE_CONFIG:-${HOME}/.config/rclone/rclone.conf}"
RCLONE_BIN="${RCLONE_BIN:-${HOME}/.local/bin/rclone}"
BACKUP_HOST_DIR="${BACKUP_HOST_DIR:-/srv/app/backups/tereka}"
OFFSITE_REMOTE="${OFFSITE_REMOTE:-tereka-crypt:production}"

test -x "$RCLONE_BIN"
test -s "$RCLONE_CONFIG"
test -s "$PASSWORD_FILE"

password_permissions="$(stat -c '%a' "$PASSWORD_FILE")"
password_owner="$(stat -c '%U' "$PASSWORD_FILE")"
current_user="$(id -un)"
if [ "$password_permissions" != "600" ] || [ "$password_owner" != "$current_user" ]; then
    echo "The rclone password file must be mode 600 and owned by ${current_user}." >&2
    exit 1
fi

install -d -m 700 "$CONFIG_DIR"
umask 077

password_command_tmp="${PASSWORD_COMMAND}.partial"
environment_tmp="${ENVIRONMENT_FILE}.partial"
cleanup() {
    rm -f "$password_command_tmp" "$environment_tmp"
}
trap cleanup EXIT HUP INT TERM

printf '%s\n' \
    '#!/bin/sh' \
    'exec cat /srv/app/config/rclone-config-password' \
    > "$password_command_tmp"
chmod 700 "$password_command_tmp"
mv "$password_command_tmp" "$PASSWORD_COMMAND"

printf '%s\n' \
    "BACKUP_HOST_DIR=${BACKUP_HOST_DIR}" \
    "OFFSITE_REMOTE=${OFFSITE_REMOTE}" \
    "RCLONE_CONFIG=${RCLONE_CONFIG}" \
    "RCLONE_BIN=${RCLONE_BIN}" \
    "RCLONE_PASSWORD_COMMAND=${PASSWORD_COMMAND}" \
    > "$environment_tmp"
chmod 600 "$environment_tmp"
mv "$environment_tmp" "$ENVIRONMENT_FILE"

trap - EXIT HUP INT TERM

export RCLONE_CONFIG RCLONE_PASSWORD_COMMAND="$PASSWORD_COMMAND"
remotes="$($RCLONE_BIN listremotes)"
printf '%s\n' "$remotes" | grep -Fx 'tereka-b2:' >/dev/null
printf '%s\n' "$remotes" | grep -Fx 'tereka-crypt:' >/dev/null
$RCLONE_BIN lsf "${OFFSITE_REMOTE%/}" --max-depth 1 >/dev/null

echo "OFFSITE_RUNTIME=PASS"
echo "ENV_PERMISSIONS=$(stat -c '%a %U %G' "$ENVIRONMENT_FILE")"
echo "PASSWORD_COMMAND_PERMISSIONS=$(stat -c '%a %U %G' "$PASSWORD_COMMAND")"
