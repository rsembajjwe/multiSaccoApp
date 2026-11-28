#!/bin/sh
set -eu

ENVIRONMENT_FILE="${OFFSITE_ENVIRONMENT_FILE:-/srv/app/config/offsite-backup.env}"
OFFSITE_SCRIPT="${OFFSITE_SCRIPT:-/srv/app/holding/backup-hardening/offsite-backup.sh}"

test -s "$ENVIRONMENT_FILE"
test -x "$OFFSITE_SCRIPT"

set -a
. "$ENVIRONMENT_FILE"
set +a

exec "$OFFSITE_SCRIPT"
