# SACCO Staff App (Android + iOS)

The Secretary can send SACCO SMS broadcasts to all members with phone numbers or
selected members, optionally email the same message to active members with usable
email addresses, save up to 50 delivery dates and times up to 366 days ahead,
review pending schedules, and cancel individual deliveries before dispatch.

Staff-facing app for SACCO operations on the go. Built toward **full parity**
with the Tereka web admin, delivered in phases. Every feature is gated by the
signed-in user's **permissions** (`module:action`), returned by the backend at
login, so each role sees only what it may act on.

## Stack
Flutter · Riverpod · Dio · go_router · flutter_secure_storage · intl. Mirrors
the member app's architecture; **indigo** brand to distinguish the two apps.

## Architecture
```
lib/
  main.dart / app.dart      bootstrap, router (+ session-expiry redirect), theme
  providers.dart            Riverpod wiring
  core/                     config (env URLs), theme, auth_events, widgets
  data/                     api_client (Dio), session_store (token+permissions),
                            auth_repository (login, MFA verify, me, logout)
  domain/models.dart        StaffSession (permissions + roles), MfaChallenge
  features/
    auth/                   staff login with two-factor (MFA) step
    dashboard/              identity header + permission-gated section grid
    shell/                  (reserved for bottom-nav as sections land)
```

`StaffSession.can('loans:create')` / `canAny([...])` gate the UI; the same
permission strings the backend enforces.

## Auth
`POST /auth/login` with `{saccoCode, username, password}` → token + `permissionIds`
(+ roles, tenant). If the account has MFA, the response is an **MFA challenge**;
the app then calls `POST /auth/mfa/verify` with `{challengeId, code}`. Token and
permissions are stored in the OS keystore.

## Run
Backend must be running on port 18084 (H2 dev; see the repo scripts).

```bash
cd mobile/staff_app
# generate the platform runners (no lib/ is touched):
flutter create --platforms=android,ios --project-name sacco_staff_app .
flutter pub get
flutter run --dart-define=SACCO_ENV=local  # Android emulator via 10.0.2.2
```

To run or install the app on a physical phone against the hosted backend:

```powershell
flutter run --release --dart-define=SACCO_ENV=prod
# Or create an installable Android package:
flutter build apk --release --dart-define=SACCO_ENV=prod
```

Release builds require `SACCO_STAFF_UPLOAD_STORE_FILE`, `SACCO_STAFF_UPLOAD_STORE_PASSWORD`,
`SACCO_STAFF_UPLOAD_KEY_ALIAS`, and `SACCO_STAFF_UPLOAD_KEY_PASSWORD`. Missing values fail the build;
debug-key fallback is prohibited.

Production uses `https://globalntereka.com/api/v1`. Override the endpoint when
needed with `--dart-define=SACCO_API_BASE_URL=https://example.com/api/v1`.

After `flutter create`, the same **dev-only Android cleartext config** the member
app uses is needed to reach `http://10.0.2.2:18084` — add
`android/app/src/main/res/xml/network_security_config.xml` (permit `10.0.2.2`,
`localhost`) and reference it on `<application>` in the manifest. Consider renaming
the package to `com.methaltech.sacco_staff` (distinct from the member app).

Demo staff logins (dev profile) are tenant-scoped by the SACCO code. For SACCO
**GREE**, use `rsembajjwe@gmail.com` / `Chair@123456`,
`rsembajjwe1@gmail.com` / `Treasurer@123456`, or
`rsembajjwe2@gmail.com` / `Secretary@123456`. Production reissues a temporary
password to each registered email and requires it to be changed on first login.

## Roadmap (phased toward full parity)
1. **Foundation (done)** — staff login + MFA, permission gating, dashboard hub,
   SACCO status summary (members, balances, loan portfolio).
2. **Members (done)** — search/list and a financial profile per member:
   savings, shares, welfare and loan balances, loans, next-of-kin capture, and
   beneficiary allocation capture with a server-enforced 100% ceiling.
3. **Loans (done)** — searchable loan book; each loan opens its terms,
   schedule and full payment history, with Treasurer maker-checker cash
   disbursement, configured arrears penalties, and resolution-backed write-offs.
4. **Interest income (done)** — profit from interest booked per year,
   derived from the loan book.
5. **Subscription (done)** — platform subscription status and member
   capacity, with pay-balance and top-up-members (mobile money).
6. **Transactions (done)** — SACCO-wide financial ledger with search and a
   type and contribution filters; treasurer cash-desk capture across system
   and products under fixed Savings, Shares, and Welfare sources with inline validation and copyable receipts; and loan
   repayments with balance validation and atomic cash-book posting.
7. **Reports (done)** — membership, member-fund composition, loan portfolio
   with arrears, interest income, operations, and a regulatory compliance
   snapshot with formatted A4 PDF and Excel file exports. Selected members also
   have A4 PDF summary, monthly savings, and detailed loan-payment reports.
8. **Welfare (done)** — claim submission, approval/rejection, treasurer-only
   cash or bank payout, payment evidence, and status filtering.
9. **Audit log (done)** — recent audit events (who did what, when) with search.
10. **Users & roles (done)** — permission-safe staff and role views; chairperson
    account creation, initial role assignment, suspension, MFA controls,
    password resets, session revocation, role reassignment, and custom roles.
11. **Branches (done)** — branch directory and chairperson branch creation with
    optional manager assignment.
12. **Fund sources (done)** — configurable member funds such as school fees or health.
13. **Cross-cutting** — authenticated staff-device push registration and
    biometric lock, and encrypted tenant-scoped offline read fallback are done.
    Saved reads expire after 24 hours and always display a read-only notice.
14. **Release safety (done)** — startup checks the public server release policy,
    shows optional updates, and blocks login only when the installed build is below
    the configured minimum supported build.

## Accounting operations

Staff financial summaries show authoritative Savings, Shares, and Welfare source totals. Product balances are allocations beneath those totals and are not added again. Cash
and bank remain payment channels and immutable accounting/audit data; they are
not displayed as savings balances or as separate SACCO balance cards.
The dashboard calculates each source total from its active products. Loans are shown as total principal taken on open loans and the current outstanding loan balance.

Reports now links to a permission-aware accounting hub for monthly period creation and close/reopen controls; fixed-asset registration, transfer, revaluation, impairment, maintenance and disposal; and dry-run-gated CSV or Excel imports for members, KYC/contact metadata, opening balances, savings, loans, and repayment history.

## SACCO KYC evidence

Settings provides a consolidated organization-readiness checklist. Authorized staff can upload and preview PDF or image registration certificates, bylaws, supporting local-authority evidence, and bank confirmation documents. Registration certificates capture issuing metadata. Replacements supersede older versions immediately, expired documents never satisfy readiness, and Proprietor verification decisions notify the submitting staff user.
