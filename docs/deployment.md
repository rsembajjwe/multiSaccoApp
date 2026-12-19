# Deployment Guide

This guide covers the Java/Spring Boot backend deployment path with PostgreSQL.

## Prerequisites

- Docker Desktop or Docker Engine with Compose.
- Java 17 only if running outside Docker.

## Local Production-Like Stack

Create a local environment file from the tracked example:

```powershell
Copy-Item deploy\backend.env.example .env
```

Edit `.env` and set a strong `POSTGRES_PASSWORD`.

Keep `SACCO_DEMO_LOGINS_ENABLED=false` outside development/demo verification. The production Spring profile defaults seeded staff/member demo logins to disabled unless this environment variable is explicitly enabled.

Production startup must not alter live member, staff, membership, fund, transaction, or loan records.
Demo-seed sanitization is therefore disabled by default and requires both
`SACCO_DEMO_SEED_SANITIZER_ENABLED=true` and the exact confirmation
`SACCO_DEMO_SEED_SANITIZER_CONFIRMATION=SUSPEND_AND_PURGE_DEMO_SEED_DATA`. Take and verify a database
backup and obtain owner approval before setting either value. New Flyway migrations are build-checked and
cannot contain DML against protected operational tables.

Permanent tenant purge is a maintenance-only capability. It defaults to disabled, is always disabled by the production Spring profile, and must never be used for ordinary tenant offboarding. Use `inactive`, `suspended`, or `terminated` lifecycle status so financial and audit history remains available.

For hosted staging preparation, use [Staging Environment and Secrets Guide](staging-environment.md) and start from `deploy\staging.env.example`. Real staging secrets must stay in the host secret store or an untracked `.env`.

For a single-host production deployment, follow the [first deployment runbook](../deploy/first-deploy.md), which specifies a CPX31 or CX32. Allow for the full stack, including ClamAV's 3 GB container limit during signature reloads. Caddy serves the UI and proxies `/api/v1` to the Java backend over HTTPS.

Start PostgreSQL and the Java backend:

```powershell
docker compose up --build
```

Health check:

```text
http://127.0.0.1:8080/actuator/health/readiness
```

API health:

```text
http://127.0.0.1:8080/api/v1/health
```

## Services

- `postgres`: PostgreSQL 16 with persisted `postgres_data` volume.
- `backend`: Java API built from `backend-java/Dockerfile` with `SPRING_PROFILES_ACTIVE=prod`.

## Configuration

The production profile reads these environment variables:

- `SPRING_DATASOURCE_URL`
- `SPRING_DATASOURCE_USERNAME`
- `SPRING_DATASOURCE_PASSWORD`
- `SERVER_PORT`

Compose derives these from:

- `POSTGRES_DB`
- `POSTGRES_USER`
- `POSTGRES_PASSWORD`
- `POSTGRES_PORT`
- `BACKEND_PORT`
- `SACCO_DEMO_LOGINS_ENABLED`
- `SACCO_AUTH_RATE_LIMIT_MAX_FAILURES`
- `SACCO_AUTH_RATE_LIMIT_WINDOW_SECONDS`
- `SACCO_SMS_PROVIDER`
- `SACCO_AFROSMS_EMAIL`
- `SACCO_AFROSMS_PASSWORD`
- `SACCO_AFROSMS_SOURCE`
- `SACCO_EMAIL_PROVIDER`
- `SACCO_GMAIL_SMTP_USERNAME`
- `SACCO_GMAIL_SMTP_PASSWORD`
- `SACCO_GMAIL_SMTP_SSL_TRUST`
- `SACCO_GMAIL_FROM_ADDRESS`
- `SACCO_MOBILE_MONEY_PROVIDER`
- `SACCO_MTN_MOMO_SUBSCRIPTION_KEY`
- `SACCO_MTN_MOMO_API_USER_ID`
- `SACCO_MTN_MOMO_API_KEY`
- `SACCO_MTN_MOMO_TARGET_ENVIRONMENT`
- `SACCO_AIRTEL_MONEY_CLIENT_ID`
- `SACCO_AIRTEL_MONEY_CLIENT_SECRET`
- `SACCO_AIRTEL_MONEY_COUNTRY_CODE`
- `SACCO_MPESA_DARAJA_CONSUMER_KEY`
- `SACCO_MPESA_DARAJA_CONSUMER_SECRET`
- `SACCO_MPESA_DARAJA_BUSINESS_SHORT_CODE`
- `SACCO_MPESA_DARAJA_PASSKEY`
- `SACCO_MPESA_DARAJA_CALLBACK_URL`
- `SACCO_BOOTSTRAP_PLATFORM_ADMIN_FULL_NAME`
- `SACCO_BOOTSTRAP_PLATFORM_ADMIN_EMAIL`
- `SACCO_BOOTSTRAP_PLATFORM_ADMIN_PHONE`
- `SACCO_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD`

## Migrations

Flyway runs automatically on backend startup. Do not edit an applied migration in production; add a new `VNN__description.sql` migration instead.

For a local PostgreSQL verification run:

```powershell
npm.cmd run postgres:check
```

The script uses an isolated Compose project, alternate ports `15432` and `18080`, and a throwaway database volume. It confirms `flyway_schema_history`, runs the API smoke test against the Java backend, then runs the security hardening checks.

Latest local evidence: `npm.cmd run postgres:check` passed on `2026-07-18`, with all `37` Flyway migrations applied successfully in PostgreSQL and the Java/PostgreSQL API smoke plus security hardening checks passing against `http://127.0.0.1:18080/api/v1`.

For a broader local production-readiness pass before a demo or deployment:

```powershell
npm.cmd run ready:check
```

This starts a separate isolated Compose project on ports `15433` and `18082`, then runs Flyway verification, Java/PostgreSQL API smoke tests, security hardening checks, static UI source/sync checks, the Playwright Java-backed browser regression through a frontend proxy on port `5179`, and the browser UAT smoke pass on the next frontend port. The database volume is removed when the script exits.

Latest local production-readiness evidence: `npm.cmd run ready:check` passed on `2026-07-18`. The run completed Java/PostgreSQL API smoke tests against `http://127.0.0.1:18082/api/v1`, static UI source/sync contract checks, Java-backed browser regression through `http://127.0.0.1:5179`, browser UAT against `http://127.0.0.1:5180`, security hardening checks, and Docker stack cleanup.

For a fast deployment evidence check without Docker:

```powershell
npm.cmd run deploy:evidence
```

This reads `.env` by default, runs the staging preflight checks, and writes a redacted Markdown evidence file under `reports/deployment-evidence`. Use `DEPLOYMENT_ENV_FILE=path\to\envfile` to check another file.

When serving the SPA through `server.mjs` outside Compose, set `JAVA_API_BASE` to the Java backend base URL so `/api/v1` requests proxy to the production backend instead of the local demo fallback. In hosted deployment, Caddy normally performs this routing on the same domain.

If a port is already in use, call the script directly with alternate ports:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/check-production-readiness.ps1 -BackendPort 18083 -PostgresPort 15434 -FrontendPort 5180
```

## Backup

Create a database backup:

```powershell
npm.cmd run backup:db
```

By default, backups are written to `backups/` and are ignored by git.

Restore from a backup:

```powershell
npm.cmd run restore:db -- -BackupPath .\backups\sacco_app-YYYYMMDD-HHMASAS.dump -ConfirmRestore
```

Restore is destructive because it runs `pg_restore --clean --if-exists`. Confirm the target environment and backup path before using `-ConfirmRestore`.

Before a staging or production release candidate, rehearse backup and restore on an isolated disposable database:

```powershell
npm.cmd run backup:rehearse
```

Record the generated backup path and pass/fail result in the release evidence. The rehearsal uses a separate Compose project and removes its volume when it finishes.

Latest local backup rehearsal evidence: `npm.cmd run backup:evidence` passed on `2026-08-10`. The isolated rehearsal database created a marker table/row, wrote `backups\rehearsals\sacco_app_backup_rehearsal-20260810-161957.dump`, dropped the table, restored the dump successfully, and removed the disposable Compose stack and volume.

## Load Test

After the backend is running, execute the baseline load check:

```powershell
npm.cmd run load:test
```

Defaults are 100 requests, concurrency 10, and p95 latency below 1,000 ms against `http://127.0.0.1:8080`. For a larger staging check:

```powershell
$env:LOAD_REQUESTS = "1000"
$env:LOAD_CONCURRENCY = "25"
$env:LOAD_P95_MS = "1500"
npm.cmd run load:test
```

## Stop

```powershell
docker compose down
```

To remove the local database volume:

```powershell
docker compose down -v
```
# Production hardening controls

- The production compose stack pins ClamAV to `1.4.7`, persists signatures in `clamav_data`, and applies `no-new-privileges`.
- Backend readiness is `DOWN` when required malware scanning is disabled, unreachable, or does not return an explicit ClamAV `PONG`.
- `deploy/pre-live-audit.sh` verifies both malware-scan environment flags and the ClamAV container health before cutover.
- APK publication verifies production signatures and compares each embedded `versionName`/`versionCode` with its source `pubspec.yaml`; stale APKs are rejected.
- CI compiles every Android app and compiles the Staff iOS release without signing so native plugin and MethodChannel regressions block release.
