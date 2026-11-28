# Database backup & restore — Tereka Online

Tereka Online stores members' savings, shares, welfare and loan records, so the database is the
system of record. Production runs an automated backup sidecar (`backup` service in
`docker-compose.prod.yml`, script `deploy/backup.sh`) that takes a compressed logical dump on a
fixed interval.

## What gets produced

- **Location:** `BACKUP_HOST_DIR` on the host (production: `/srv/app/backups/tereka`; bind-mounted into
  the sidecar at `/backups`). Keep it outside `/srv/app/current` and `/srv/app/releases` so release
  symlink changes cannot split backup history.
- **Filename:** `sacco-<db>-<YYYYMMDD-HHMMSS>.sql.gz` (UTC timestamp).
- **Document archive:** `documents-<YYYYMMDD-HHMMSS>.tar.gz`, published only when the matching
  database dump and document archive both validate.
- **Interval:** daily by default (`BACKUP_INTERVAL_SECONDS`, default `86400`).
- **Retention:** dumps older than `BACKUP_RETENTION_DAYS` (default `14`) are pruned automatically.
- **Recovery point objective (RPO):** up to one interval of data loss (≤24h by default). Shorten it
  by lowering `BACKUP_INTERVAL_SECONDS`, or move to continuous archiving (see "Beyond daily dumps").

## Configuration

Set these in the environment used by `docker compose -f docker-compose.yml -f docker-compose.prod.yml`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `BACKUP_INTERVAL_SECONDS` | `86400` | Seconds between dumps |
| `BACKUP_RETENTION_DAYS` | `30` in the Hetzner example | Delete database and document archives older than this |
| `BACKUP_HOST_DIR` | `/srv/app/backups/tereka` in production | Stable host path outside release directories |
| `BACKUP_HEALTH_MAX_AGE_MINUTES` | `1560` | Mark the backup container unhealthy after 26 hours without success |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_DB` | — | Reused for the dump connection |

## Off-site copies (do this)

The local `./backups/` volume protects against DB corruption and bad migrations, **not** against
loss of the host. The supported workflow requires an `rclone crypt` remote so filenames and file
contents are encrypted before leaving the VPS. It uploads the latest matched database/document pair
with `--immutable`, downloads both objects again, verifies their SHA-256 manifest, and only then
writes `.offsite-verified`:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/run-offsite-backup.ps1
```

Install `rclone`, create an underlying provider remote, then create a `crypt` remote over it. Store
only the remote path in `/srv/app/config/offsite-backup.env` using
`deploy/offsite-backup.env.example`; keep provider credentials and crypt passwords in the deployment
user's mode-`600` rclone configuration. Never commit either live file.

See `docs/offsite-backup-setup.md` for the recommended Backblaze B2 setup and the exact first-run,
verification, and scheduling procedure.

After the first manual verification succeeds, schedule the same protected command hourly. Do not use
`rclone sync`: immutable backup history must not be deleted when local retention prunes old files.

```sh
# Upload and verify the latest matched pair every hour.
0 * * * * set -a; . /srv/app/config/offsite-backup.env; set +a; /srv/app/holding/backup-hardening/offsite-backup.sh >> /srv/app/backups/tereka/offsite-cron.log 2>&1
```

## Restore

1. **Stop the backend** so nothing writes during the restore:
   ```sh
   docker compose -f docker-compose.yml -f docker-compose.prod.yml stop backend
   ```
2. **Pick the dump** to restore (newest good one):
   ```sh
   ls -1t "$BACKUP_HOST_DIR"/sacco-*.sql.gz | head
   ```
3. **Recreate the database** (drops all current data — be sure):
   ```sh
   docker compose exec postgres psql -U "$POSTGRES_USER" -d postgres \
     -c "DROP DATABASE IF EXISTS $POSTGRES_DB;" -c "CREATE DATABASE $POSTGRES_DB;"
   ```
4. **Load the dump:**
   ```sh
   gunzip -c "$BACKUP_HOST_DIR"/sacco-<db>-<stamp>.sql.gz | \
     docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"
   ```
5. **Start the backend** and confirm health:
   ```sh
   docker compose -f docker-compose.yml -f docker-compose.prod.yml start backend
   curl -fsS https://$DOMAIN/actuator/health/readiness
   ```
   Flyway will find the schema already at the dumped version and apply nothing new.
6. **Restore KYC documents** from the archive with the same timestamp into a fresh document volume,
   validate ownership and permissions, and confirm an authorized user can open sampled evidence.
   Never overwrite the only surviving document volume during a rehearsal.

## Verify the backups (do this regularly)

A backup you have never restored is not a backup. At least monthly, restore the latest dump into a
throwaway database and inspect its matching document archive. The production-safe automated drill
starts a temporary PostgreSQL container with no network access or published ports, restores the
latest matched pair, validates Flyway, tables, tenants, and document files, then removes the
container:

```powershell
powershell -ExecutionPolicy Bypass -File deploy/run-restore-drill.ps1
```

Only a successful drill writes `.restore-verified`; the pre-live audit rejects a marker older than
30 days. The drill never connects to, stops, or modifies the production PostgreSQL container.

For a manual rehearsal in a non-production environment:

```sh
gunzip -c backups/<latest>.sql.gz | docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres \
  -c "CREATE DATABASE restore_test;" && \
gunzip -c backups/<latest>.sql.gz | docker compose exec -T postgres psql -U "$POSTGRES_USER" -d restore_test
docker compose exec postgres psql -U "$POSTGRES_USER" -d restore_test -c "SELECT count(*) FROM members;"
docker compose exec postgres psql -U "$POSTGRES_USER" -d postgres -c "DROP DATABASE restore_test;"
```

## Beyond daily dumps (lower RPO)

For a near-zero RPO, move to continuous WAL archiving / point-in-time recovery — either a managed
Postgres with PITR, or `pgBackRest` / WAL-G shipping WAL to object storage. The logical dumps here
remain a good, portable belt-and-braces layer alongside PITR.
