#!/bin/sh
set -eu

RUNNER="${OFFSITE_CRON_RUNNER:-/srv/app/holding/backup-hardening/run-offsite-backup-cron.sh}"
LOG_FILE="${OFFSITE_CRON_LOG:-/srv/app/backups/tereka/offsite-cron.log}"
SCHEDULE="${OFFSITE_CRON_SCHEDULE:-17 * * * *}"
MARKER="# tereka-encrypted-offsite-backup"
temporary_crontab="$(mktemp)"

cleanup() {
    rm -f "$temporary_crontab"
}
trap cleanup EXIT HUP INT TERM

test -x "$RUNNER"
mkdir -p "$(dirname "$LOG_FILE")"
touch "$LOG_FILE"
chmod 600 "$LOG_FILE"

crontab -l 2>/dev/null | grep -Fv "$MARKER" > "$temporary_crontab" || true
printf '%s %s >> %s 2>&1 %s\n' "$SCHEDULE" "$RUNNER" "$LOG_FILE" "$MARKER" >> "$temporary_crontab"
crontab "$temporary_crontab"

installed="$(crontab -l | grep -F "$MARKER")"
test -n "$installed"
echo "OFFSITE_SCHEDULE=PASS"
echo "$installed"
