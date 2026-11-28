# Pre-Live Data Cutover

Use this runbook before the first real member, KYC, balance, loan, or payment record enters Tereka
Online. Synthetic UAT data may be used before this gate; real personal or financial data may not.

## 1. Freeze a reproducible release

1. Review every modified and untracked file.
2. Run the full local and PostgreSQL-backed test suites.
3. Commit the approved source, push it, and wait for required CI checks.
4. Create a release tag and record the commit SHA in the release evidence pack.
5. Build deployment artifacts only from that tag. Do not deploy a tarball made from an uncommitted
   working directory.

## 2. Sign production mobile applications

Create protected Android upload keystores outside the repository. Keep an encrypted offline backup
and record the certificate fingerprints. Configure all four variables for each application:

- Staff: `SACCO_STAFF_UPLOAD_STORE_FILE`, `SACCO_STAFF_UPLOAD_STORE_PASSWORD`,
  `SACCO_STAFF_UPLOAD_KEY_ALIAS`, `SACCO_STAFF_UPLOAD_KEY_PASSWORD`.
- Proprietor: `TEREKA_PROPRIETOR_UPLOAD_STORE_FILE`, `TEREKA_PROPRIETOR_UPLOAD_STORE_PASSWORD`,
  `TEREKA_PROPRIETOR_UPLOAD_KEY_ALIAS`, `TEREKA_PROPRIETOR_UPLOAD_KEY_PASSWORD`.
- Member: `TEREKA_MEMBER_UPLOAD_STORE_FILE`, `TEREKA_MEMBER_UPLOAD_STORE_PASSWORD`,
  `TEREKA_MEMBER_UPLOAD_KEY_ALIAS`, `TEREKA_MEMBER_UPLOAD_KEY_PASSWORD`.

Release builds fail when signing configuration is incomplete. Verify every artifact before
publication:

```powershell
.\scripts\assert-production-apk-signing.ps1 -ApkPaths @(
  ".\mobile\apk\Tereka.apk",
  ".\mobile\apk\Staff_Tereka.apk",
  ".\mobile\apk\Tereka_Proprietor.apk"
)
```

## 3. Establish stable backups

Set `BACKUP_HOST_DIR=/srv/app/backups/tereka`, create it with access limited to the deployment owner,
and recreate the backup service after deploying the hardened backup script. The backup service must
be healthy and each successful timestamp must have both:

- `sacco-<database>-<timestamp>.sql.gz`
- `documents-<timestamp>.tar.gz`

Copy the directory to encrypted off-server storage. After verifying that the latest pair exists at
the remote destination, record evidence without credentials:

```sh
date -u +%Y-%m-%dT%H:%M:%SZ > /srv/app/backups/tereka/.offsite-verified
```

Restore the latest database and document pair into an isolated rehearsal environment, run health
and row-count checks, open sampled KYC documents, and record measured RPO/RTO. Only then create:

```sh
date -u +%Y-%m-%dT%H:%M:%SZ > /srv/app/backups/tereka/.restore-verified
```

Never create either marker without the corresponding evidence.

## 4. Classify or remove existing records

Export an inventory of every existing SACCO, user, member, financial transaction, loan, document,
and provider request. Assign each record to one of these outcomes:

```sh
cd /srv/app/current
./deploy/pre-live-data-inventory.sh > /srv/app/holding/pre-live-data-inventory.txt
```

The inventory contains SACCO names and aggregate counts but no member PII. Protect it as operational
evidence and assign each listed SACCO to one of these outcomes:

- approved production record with an accountable data owner;
- synthetic UAT record to be removed before cutover;
- historical migration record with reconciled source evidence.

Prefer a clean production database and document volume when test and production records cannot be
proven separable. Keep `SACCO_TENANT_PURGE_ENABLED=false` after the cleanup window. Ordinary tenant
offboarding must use lifecycle status, never physical deletion.

## 5. Validate production configuration

For real-data entry, require:

- `SACCO_DEMO_LOGINS_ENABLED=false`
- `SACCO_PRODUCTION_READINESS_ENABLED=true`
- `SACCO_TENANT_PURGE_ENABLED=false`
- `SACCO_MOBILE_MONEY_REQUIRE_SIGNED_CALLBACKS=true`

For real payment processing, additionally require
`SACCO_MOBILE_MONEY_RECONCILIATION_ENABLED=true` and completed provider sandbox/live evidence.

Run on the server:

```sh
cd /srv/app/current
PRELIVE_REQUIRE_PAYMENTS=false ./deploy/pre-live-audit.sh
```

The result must be `PRELIVE_AUDIT=PASS`. Set `PRELIVE_REQUIRE_PAYMENTS=true` before enabling real
collections.

## 6. Pilot import and reconciliation

1. Start with one approved SACCO.
2. Import members and identity metadata using dry-run validation.
3. Import opening balances, then reconcile every member total to signed source records.
4. Import loans and repayment history, then reconcile principal, paid amount, and outstanding amount.
5. Upload KYC files and verify every database storage key resolves to a managed file.
6. Complete maker-checker review using separate named users.
7. Obtain SACCO data-owner and platform-owner sign-off before opening ordinary posting.

## 7. Cutover and early-life support

Take a fresh validated backup pair, freeze writes during final import, run reconciliation, execute
role-based acceptance tests, and record the release SHA and artifact hashes. Monitor authentication,
5xx errors, database pressure, storage, pending approvals, provider callbacks, and backup health
daily during the first two weeks. Keep real payments disabled until provider acceptance is signed.
