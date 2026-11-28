# Encrypted Offsite Backup Setup

## Recommended Small-Start Provider

Use a private Backblaze B2 bucket as an independent failure domain from the Hetzner application VPS.
Backblaze currently includes the first 10 GB of storage and supports restricted application keys.
The implementation uses `rclone crypt`, so database contents, document contents, filenames, and
directory names are encrypted on the VPS before upload.

Official references:

- <https://www.backblaze.com/cloud-storage/pricing>
- <https://www.backblaze.com/docs/cloud-storage-integrate-rclone-with-backblaze-b2>
- <https://rclone.org/b2/>
- <https://rclone.org/crypt/>

## Account Setup

1. Create or sign in to a Backblaze account and enable B2 Cloud Storage.
2. Create a private bucket named for production backups, for example `tereka-production-backups`.
3. Create an application key restricted to that bucket. Grant only listing, reading, and writing
   capabilities required by rclone; do not use the account master key.
4. Store the key ID and application key in a password manager before leaving the creation screen.
5. Configure bucket lifecycle retention separately. The upload workflow is intentionally immutable
   and never deletes remote backup history.

## Server Setup

Install the checksum-verified rclone binary without `sudo` and stage the offsite script from the
development workstation:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/install-rclone-user.ps1
```

This installs `/home/deploy/.local/bin/rclone`. It does not configure a provider, upload data, or
write an offsite verification marker.

Run `rclone config` and create:

1. `tereka-b2`, type `b2`, using the restricted application key.
2. `tereka-crypt`, type `crypt`, wrapping
   `tereka-b2:tereka-production-backups/encrypted`.
3. Standard filename encryption and directory-name encryption.
4. A generated encryption password and a separate generated salt.
5. Configuration-file encryption using a separate password.

Save the crypt password, salt, and configuration password in the password manager. Losing them makes
the offsite backups unrecoverable. Do not store the only copy on the Hetzner server.

After rotating the configuration password to a unique value of at least 24 characters, save it
without exposing it in shell history:

```sh
/srv/app/holding/backup-hardening/save-rclone-config-password.sh
```

Then configure and verify the protected password command from the development workstation:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/configure-offsite-runtime.ps1
```

Success prints `OFFSITE_RUNTIME=PASS`. The generated environment contains only the path to a
mode-700 password command; the configuration password remains in its separate mode-600 file. Do
not place the B2 key, crypt password, salt, or configuration password directly in the environment.

## First Verification

From the development workstation run:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/run-offsite-backup.ps1
```

Success must print `OFFSITE_BACKUP=PASS`. The script uploads the latest matched database and document
archives using `--immutable`, downloads them through the crypt remote, verifies the SHA-256 manifest,
and then writes `.offsite-verified`.

Confirm the complete pre-live backup gate:

```sh
/srv/app/holding/backup-hardening/verify-backup-hardening.sh
```

Expected evidence includes `OFFSITE_VERIFICATION=PRESENT` and
`RESTORE_DRILL_VERIFICATION=PRESENT`.

## Schedule

Only after the first manual verification passes, install the idempotent hourly schedule:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/install-offsite-schedule.ps1
```

The job runs at minute 17 of every hour and appends non-secret output to
`/srv/app/backups/tereka/offsite-cron.log`. Check the log the next day and confirm the offsite marker
continues to update after each new daily backup pair.

## Recovery Test

At least quarterly, configure the same crypt remote on a separate trusted machine using credentials
from the password manager, download one matched pair, verify its manifest, and perform the isolated
restore drill. This proves recovery does not depend on access to the application VPS.
