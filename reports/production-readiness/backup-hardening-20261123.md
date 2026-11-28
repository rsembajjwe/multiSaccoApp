# Production Backup Hardening Evidence — 2026-11-23

## Deployment Result

- Deployment target: Hetzner production server
- Scope: backup sidecar and backup bind-mount configuration only
- Result: `BACKUP_HARDENING=PASS`
- Stable host directory: `/srv/app/backups/tereka`
- Backup container health: `healthy`
- Backend remained running and was not recreated
- Public readiness: `UP`

## Verified Backup Pair

- Timestamp: `20261123-063501`
- Compressed database archive: 121,221 bytes
- Uncompressed SQL: 492,098 bytes
- Compressed document archive: 486,602 bytes
- Document archive entries: 11
- Database gzip integrity: passed
- Document gzip and tar integrity: passed

## Rollback

The previous backup script, production Compose override, and Hetzner environment file were retained at:

`/srv/app/holding/backup-hardening/rollback-20261123-063450`

## Restore Drill

- Result: `RESTORE_DRILL=PASS`
- Verified at: `2026-11-23T06:41:38Z`
- Restore isolation: temporary PostgreSQL container with no network access or published ports
- Public tables restored: 85
- Flyway migrations restored: 198
- Failed Flyway migrations: 0
- Tenants restored: 5
- Document files extracted: 3
- Duration: 4 seconds
- Cleanup: passed; no restore-drill containers remained
- Production backend remained running and public readiness stayed `UP`

## Encrypted Offsite Verification

- Result: `OFFSITE_BACKUP=PASS`
- Verified at: `2026-11-23T10:34:55Z`
- Provider: private Backblaze B2 bucket with a bucket-restricted application key
- Client-side encryption: `rclone crypt` with filename and directory-name encryption
- Uploaded pair: `20261123-063501`
- Uploaded objects: database archive, document archive, and SHA-256 manifest
- Verification: all objects downloaded through the crypt remote and matched against the manifest
- Runtime secret handling: separate mode-600 password file and mode-700 password command
- Runtime environment permissions: `600 deploy deploy`
- Schedule: `17 * * * *` for the `deploy` user
- Schedule installation: idempotent marker `tereka-encrypted-offsite-backup`
- Scheduled-run idempotency: an already-verified backup pair is downloaded and checksum-verified
  again with `REMOTE_ACTION=VERIFIED_EXISTING`; immutable remote objects are not overwritten
- Exact cron runner verification: passed at `2026-11-23T10:47:04Z`
- Backend remained running and public readiness stayed `UP`

## Backup Gate

- Local backup creation: passed
- Isolated restore drill: passed
- Encrypted offsite upload and download verification: passed
- `.restore-verified`: present
- `.offsite-verified`: present
- Production backup-readiness gate: open

## Remaining Work

- Review `/srv/app/backups/tereka/offsite-cron.log` after the next scheduled run.
- Perform a quarterly recovery exercise from a separate trusted machine using credentials retained
  in the password manager.
- Monitor Backblaze lifecycle and usage settings without weakening immutable upload behavior.
