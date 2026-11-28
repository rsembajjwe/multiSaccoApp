#!/bin/sh
set -eu

TARGET_DIR="${TARGET_DIR:-/srv/app/config}"
TARGET_FILE="${TARGET_FILE:-${TARGET_DIR}/rclone-config-password}"
temporary_file="${TARGET_FILE}.partial"
terminal_state="$(stty -g < /dev/tty)"
secret=""

cleanup() {
    stty "$terminal_state" < /dev/tty 2>/dev/null || true
    unset secret
    rm -f "$temporary_file"
}
trap cleanup EXIT HUP INT TERM

printf 'Enter the NEW rclone configuration password: ' > /dev/tty
stty -echo < /dev/tty
IFS= read -r secret < /dev/tty
stty "$terminal_state" < /dev/tty
printf '\n' > /dev/tty

if [ "${#secret}" -lt 24 ]; then
    echo "The configuration password must contain at least 24 characters." >&2
    exit 1
fi

mkdir -p "$TARGET_DIR"
chmod 700 "$TARGET_DIR"
umask 077
printf '%s' "$secret" > "$temporary_file"
chmod 600 "$temporary_file"
mv "$temporary_file" "$TARGET_FILE"
unset secret
trap - EXIT HUP INT TERM

permissions="$(stat -c '%a %U %G' "$TARGET_FILE")"
echo "RCLONE_PASSWORD_FILE=PASS"
echo "PERMISSIONS=${permissions}"
