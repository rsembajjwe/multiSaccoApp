# Tereka Online

A multi-SACCO operating platform for Uganda described in the requirements document.

The production backend path is Java/Spring Boot in `backend-java`. The Node server is the SPA host and Java API proxy. Its legacy in-memory API is kept only for local development/demo use; in `NODE_ENV=production`, `/api/v1` requires `JAVA_API_BASE` unless `SACCO_NODE_API_ENABLED=true` is set deliberately.

## What is included

- Platform administration dashboard.
- SACCO self-registration and approval workflow.
- Subscription packages, invoices, and payment activation.
- The Admin Portal shows a paginated subscription fleet with one current subscription per SACCO. Search by SACCO name, code, or invoice and open checkout from a result.
- The Admin Portal's searchable SACCO directory includes groups without subscriptions. Each record brings together its membership and SMS totals, lifecycle and officials, setup and KYC, billing receipts, Pesapal checkout history, and SMS wallets. Relworx and SMS use the same paginated SACCO search. Platform audit and security views use the account's existing permissions.
- Tiered annual subscription billing, with UGX 5,000/member for SACCOs up to 250 members and fixed tiers above that.
- Tenant switching with tenant-scoped demo data.
- Platform KYC oversight requiring each SACCO's independently verified registration certificate and bylaws, four leaders with active Ugandan mobile numbers, and a confirmed active bank account in the SACCO name backed by a bank confirmation letter or statement. Official email is optional. Member checks require a name, National ID or passport evidence, and telephone or email.
- Savings, shares, and welfare transaction posting.
- Maker-checker approval queue.
- Loan application and appraisal queue.
- Java-backed dashboard and operations center with live health counts, alerts, release gates, and runbook links.
- Member self-service portal.
- The Secretary can open a member record from the Staff portal to update contact and identity details, review KYC evidence and permitted decisions, and view SACCO dues history with receipt references and payment dates.
- Staff with complaint permissions can work a paginated member support queue, reply privately or publicly, route cases, and resolve or close cases. Complaint paging is performed by the database and respects tenant and assigned-branch access.
- Chairpersons and accounts with SACCO profile management can create and edit branches, including branch status. Member statements support Kampala-date range filtering, print/save, and Excel download.
- Member web Payments uses the SACCO's enabled MTN and Airtel collection options for fund contributions and active loan repayments. Payment history distinguishes provider confirmation, posting to the member account, and a later SACCO accounting reversal.
- On first sign-in for a SACCO with unconfirmed financial setup, the Staff portal opens the Chairperson's first incomplete step. Ordinary Savings, Ordinary Shares, General Welfare and one General Loan are provisioned automatically, so setup only requires reviewing the standard fund sources and saving the withdrawal fee schedule, withdrawal window and default loan administration charge. Explicitly saving no withdrawal fee or a zero loan charge counts. Optional fund and loan products can be added later under Settings. The backend verifies the required policy steps before confirming setup and enabling financial posting.
- Accounts with platform tenant management permission manage and verify SACCO Relworx credentials and enable collections in the Admin Portal.
- The Chairperson, Secretary, and Treasurer web workspaces share the same six SACCO Overview cards and member Summary accounts: total Savings, Shares, Welfare, registered Members with gender counts, outstanding Loan balance, and the Platform amount due. Each permitted fund card opens that member’s focused transaction history; loan history combines loan disbursements, posted or pending repayments, reversals, and the current per-loan balance. It also identifies borrowers the member guaranteed and shows the original guarantee, amount already demanded through posted recovery, and remaining exposure. Normal collection, withdrawal, reversal, and accounting-post controls remain in the Treasurer workspace; Secretary-only member registration and dues duties remain separate. Large registers use server-side search, sorting, 20/50/100-member page sizes, visible result ranges and totals, first/previous/next/last navigation, and direct page entry. The member-list API withholds financial totals and guarantee liabilities from staff without finance visibility, and branch-scoped users cannot see an out-of-scope borrower’s identity. The Staff web portal also links permitted register entries to a member financial audit with product balances and posted movements. Calculated opening amounts and product differences must be checked against opening records.
- The Staff portal’s Loans workspace opens a loan register with an **Active loans / Closed loans** selector. Active rows show each borrower’s name and membership number, original principal, paid amount, outstanding balance, monthly instalment, next due date and arrears status; Closed loans shows fully repaid accounts and their closing date. Portfolio totals, server-side member/product search, sorting, 20/50/100-loan pages and responsive loan details keep large registers usable without loading every loan into the browser.
- Member and staff share registers place every recorded share tick inside its dated calendar cell. Audited opening quantities start on their effective date, skip already occupied member dates, and continue across as many months as required; the register links directly to every month containing share dates.
- The Treasurer’s transaction register supports linked reversals of eligible cash, approved bank-slip, and posted mobile-money entries, plus standalone loan repayments, for officials with transaction posting and approval permissions. Cash corrections use the exact original cash-book entry. Bank and mobile-money reversals correct the SACCO ledger but do not represent an external bank or network refund.
- The Staff portal captures resolutions under Meetings. Other SACCO committee officials confirm in their own accounts, and the meeting records each confirmer and timestamp.
- Under Meetings, staff record attendance by member and submit minutes after completing the meeting. A meeting can only be marked completed once its scheduled time arrives. The Chairperson can return minutes with a note or approve and publish them. Approval locks the minutes and prevents adding resolutions. Members see published AGM and general meeting minutes. The attendance register is for staff.
- SACCO staff can buy credits for their own SACCO wallet or an active member through Pesapal. Staff assigned to manage specific branches can select beneficiaries from those branches.
- Secretaries can schedule SMS and email reminders for selected active members from upcoming meetings. The Scheduled messages list shows delivery status and lets the Secretary cancel pending sends.
- Branch-assigned staff see names from their assigned branches. SACCO-wide messages require a SACCO-wide Secretary account, and a scheduled message can be cancelled only before dispatch claims it.
- Only the staff account linked to the currently assigned Secretary can add or bulk-import members after SACCO registration. Telephone and branch are required, and new records enter the existing approval process. Chairperson, Vice Chairperson, Secretary, and Treasurer records created during public SACCO registration are the founding-member exception.
- In the Treasurer’s portal, Collections records cash deposits and loan repayments with automatic SACCO receipt numbers, records direct bank deposits against the member’s deposit-slip reference for maker-checker approval, starts verified MTN or Airtel payment prompts, and shows the member name on recent cash-book entries and mobile-money requests. Voluntary loan repayments are limited to the demanded outstanding balance and normally start at UGX 500; an exact final balance below UGX 500 remains payable. Split cash deposits display every configured product and let the Treasurer distribute one receipt across eligible Savings, Shares, Welfare and outstanding Loan targets; exact totals, share multiples/dates, loan repayment limits, quote freshness and atomic posting are enforced by the backend. New user-facing identifiers are compact and typed (`LN-…` for loans, `LR-…` for repayments, and `SPL-…-A#` for split allocations), while legacy references remain valid. The bank slip/provider reference remains separate from the internal receipt number. Accounting records expenses, cash transfers with the bank, and statement lines, and shows unmatched entries. Loans and Bulk withdrawals support signed paid loan capture and individual and bulk withdrawal posting. New signed withdrawals post immediately with the validated fee and available balance checks. Withdrawals already pending retain their existing review workflow.
- Signed loan capture uses paginated searches for borrowers and guarantors. Each selected guarantor shows savings, shares, outstanding loans, and existing guarantee commitments.
- The Treasurer’s Registers page provides searchable, paginated cash and transaction histories. Cash totals cover the selected dates, and Collections links directly to cash-in or cash-out entries.
- The Chairperson configures yearly annual or one-time SACCO member dues rates for new and continuing members. The Secretary can prepare a dues request from the member register or post the full cash amount after receiving it; the SACCO dues receipt number is generated automatically. These dues are separate from Tereka access fees.
- Member login with balance viewing.
- Email or SMS password reset in every mobile app; staff SMS resets debit the SACCO wallet while member SMS resets debit the member's personal wallet.
- Member-owned prepaid SMS credits with mobile-money top-up and privacy-preserving selection of phone contacts for personal bulk SMS.
- Proprietor-recorded, receipt-referenced cash SMS purchases for both SACCO and active member wallets.
- Audited proprietor grants for a 30-day free month or a custom 1-365 day access extension for a SACCO or active member without recording false payment revenue.
- Pesapal-only proprietor wallet settings with encrypted merchant credentials, sandbox/live environments, IPN readiness, callback configuration, and consolidated SMS wallet policy access.
- Pesapal setup and integration boundary: `docs/pesapal-proprietor-wallet.md`.
- Dedicated responsive billing portal at `/portal` for proprietor, SACCO and member accounts. The portal owns subscription and SMS-credit checkout; mobile apps show status only and do not open an embedded or external checkout.
- A SACCO chairperson can choose whether to require member KYC review and a National Identification Number (NIN) under web **Settings → Membership → Member KYC** or staff app **Settings → SACCO setup**. Both are optional by default. Telephone is required to register and activate members.
- Reports, compliance snapshot, and audit trail.
- Proprietor SMS broadcasts to all or selected SACCO leadership, restricted to verified telephone numbers and fully delivery-audited.
- Proprietor SMS inventory management with live AfroSMS monetary balance, configurable supply cost and SACCO selling rate, customer-credit liability tracking, margin reporting, and low-stock/overcommitment warnings.
- Staff SMS broadcasts to all or selected members, optional personalized account-status summaries, and audited future scheduling, all limited by the SACCO SMS wallet.
- Continuous or annual savings withdrawal policies with configurable annual windows, active-member enforcement, collateral protection, and guarantee-liability protection.

## How to run

Recommended local development path: run the Java backend, then run the frontend proxy:

```powershell
npm.cmd run java:start
npm.cmd run start:java-api
```

Then open:

```text
http://127.0.0.1:5173
```

This keeps the app at `http://127.0.0.1:5173` while proxying `/api/v1/*` requests to `http://127.0.0.1:8080`.

Legacy demo fallback, for UI demonstrations only:

```powershell
npm.cmd start
```

This starts `server.mjs` without `JAVA_API_BASE`, so `/api/v1` uses the in-memory Node fallback. Do not use this mode for production-style testing.

Check only the Java backend health:

```text
http://127.0.0.1:8080/api/v1/health
```

For production-style local checks, always run the frontend with `JAVA_API_BASE`. Starting `server.mjs` with `NODE_ENV=production` and no Java API now returns `503 JAVA_API_REQUIRED` for `/api/v1/*` instead of silently serving the legacy Node prototype.

If port `8080` is already used locally, run from `backend-java` with:

```powershell
.\mvnw.cmd spring-boot:run -Dspring-boot.run.arguments=--server.port=18080
```

Run the Java backend with PostgreSQL through Docker Compose:

```powershell
Copy-Item deploy\backend.env.example .env
npm.cmd run deploy:backend
```

The main Spring Boot integration suite runs against PostgreSQL through
Testcontainers so Flyway migrations and SQL behavior match production. Start
Docker before running it; when Docker is unavailable, that container-backed
test class is skipped while the remaining unit and slice tests still run.

```powershell
cd backend-java
mvn test
```

The local Java stack launcher automatically imports the ignored root `.env` file. Variables already
set in the launching process take precedence, so CI and explicit shell configuration remain stable.

On Windows networks where antivirus or an enterprise proxy inspects HTTPS, use
`npm.cmd run dev:connected:windows-trust`. Java will still validate TLS, using the Windows trusted-root
store. Do not use an insecure trust-all SSL configuration.

Then open:

```text
http://127.0.0.1:8080/actuator/health/readiness
```

## Developer checks

```powershell
npm.cmd run check
```

This checks the JavaScript syntax for the app and local server, validates mobile contracts, verifies Java proxy-mode forwarding with a mock upstream API, and runs the Java backend tests. GitHub Actions runs this same check on pushes and pull requests to `main`.

CI also runs a separate release-gate job on Ubuntu using Docker Compose. That job executes the production-readiness script against PostgreSQL, API smoke tests, security checks, UI contracts, and the Java-backed browser regression.

```powershell
npm.cmd run postgres:check
npm.cmd run ready:check
```

This starts an isolated Docker Compose stack on PostgreSQL, applies Flyway migrations, smoke-tests login, tenants, members, transactions, loans, reports, and then runs the security hardening checks against the Java API.

`ready:check` is the broader local production-readiness gate. It starts an isolated Java/PostgreSQL stack, confirms Flyway, runs the API smoke test, security hardening checks, static UI source/sync checks, the Java-backed browser regression, and the browser UAT smoke pass. It uses alternate default ports `15433`, `18082`, and `5179` to avoid common local conflicts.

For hosted staging setup, use [docs/staging-environment.md](docs/staging-environment.md) and keep real `.env` values outside git.

SMS, email, and mobile-money provider IDs are environment-managed through `SACCO_SMS_PROVIDER`, `SACCO_EMAIL_PROVIDER`, and `SACCO_MOBILE_MONEY_PROVIDER`. SMS can run through `afrosms`, email through `gmail_smtp`, and mobile-money collections through `mtn_momo`, `airtel_money`, or `mpesa_daraja` when the matching provider credentials are configured; demo values remain the default for local development. The production profile enables `SACCO_PRODUCTION_READINESS_ENABLED=true` by default so startup fails fast if real provider settings are missing.

SACCO mobile-money payment initiation is disabled by default. Before setting `SACCO_MOBILE_MONEY_PAYMENTS_ENABLED=true`, configure the production provider endpoints and verify callback signing. Enable mobile-money collection for each participating SACCO and configure that SACCO’s own MTN or Airtel merchant credentials. The Member app’s Payments screen lists the networks configured for that SACCO and lets members pay into an active fund or repay an active loan. Provider-confirmed payments follow the existing approval workflow. SACCO fund posting requires the tenant Treasurer role.

For Relworx, a platform administrator opens **Manage SACCO → Relworx mobile money** in the Proprietor app. Save the SACCO’s Relworx business account number, API key and webhook authentication key. Copy the displayed webhook URL exactly to that Relworx business account. Verify its UGX wallet, then receive a signed Relworx event for a transaction on that account. Refresh verification and select **Enable MTN and Airtel**. Relworx activation is scoped to that SACCO and works with the legacy direct-collection switch off. The Member app still uses the existing MTN and Airtel options. For a deployment using a different public origin, override `sacco.integrations.relworx.callback-origin` with the public HTTPS origin.

Platform administrators with `tenants:delete` can permanently delete a single SACCO by entering its SACCO code. Finance records and nonzero balances block deletion, including for inactive SACCOs. An unpaid starter subscription and zero-balance wallets are allowed. Bulk purge continues to require `SACCO_TENANT_PURGE_ENABLED=true`.

Member-app self-registration with all four officials (Chairperson, Vice Chairperson, Secretary and Treasurer) activates the new SACCO on its initial trial. Those four people are the only founding member records: the SACCO organization itself is never inserted as a synthetic member, so the Chairperson receives membership number `0001`. Every official must provide a different active Ugandan mobile number; email is optional. The web registration form includes a visible SACCO-name availability check before submission. Temporary staff-password SMS messages are queued after registration commits and consume the proprietor SMS account reserve, never the new SACCO wallet. Officials set a new password at first sign-in in the Staff app. After those four founding members are created, only the staff account linked to the currently assigned Secretary can register or bulk-import another member. Savings, Shares and Welfare sources, their Ordinary Savings, Ordinary Shares and General Welfare defaults, and exactly one General Loan are provisioned during registration. The Chairperson does not add products during first-time setup, but can add optional products later under Settings. A product's expected contribution amount is a normal target, not a maximum; the minimum balance records the SACCO's intended retained balance for that product. The Treasurer and Secretary can post SACCO fund transactions after the Chairperson confirms setup, with a second officer required to approve each posting. Mobile-money activation still requires verified Relworx settings and proprietor approval.

Staff onboarding is provider-backed. The administrator selects email or SMS, the backend generates and sends a temporary password, and no full session is issued until the recipient replaces it. Successful use of the delivered credential verifies the selected contact. Linking or activating staff never changes membership status implicitly; activate the member separately first. To execute the one-time two-SACCO reseed, both `SACCO_TWO_SACCO_RESEED_ENABLED=true` and `SACCO_TWO_SACCO_RESEED_CONFIRMATION=PURGE_ALL_BUT_TWO_SACCOS` are required; the reseed is database-tracked and will not repeat after completion.

If a SACCO official does not receive the original invitation, a proprietor can open **Manage SACCO** and resend a newly generated temporary password by email or SMS. Resending is limited to assigned officials who have not completed first login; the previous temporary password is invalidated only when the replacement delivery succeeds.

Staff and members can sign in with either their registered email address or phone number. Ugandan phone numbers are stored in international format such as `+256700123456`; login also accepts equivalent `0700123456` and `256700123456` formats for compatibility with existing records. Proprietors can view each assigned official's email and phone under **Manage SACCO**.

Secrets and provider credentials must stay outside Git. Use [docs/secrets-management.md](docs/secrets-management.md) for the storage and rotation runbook. `npm.cmd run check` includes a secrets-management contract check that scans deployment example files for real-looking secret values.

Before entering any real member, KYC, financial, loan, or payment data, complete
[docs/pre-live-cutover.md](docs/pre-live-cutover.md) and obtain `PRELIVE_AUDIT=PASS` from the hosted
environment. Debug-signed APKs and uncommitted deployment archives are not approved for real-data use.

The current proprietor mobile capability gaps and recommended delivery order are tracked in [docs/proprietor-mobile-gap-review.md](docs/proprietor-mobile-gap-review.md).

Production PostgreSQL connection-pool settings are explicit and environment-tunable. Use [docs/database-performance.md](docs/database-performance.md) for the HikariCP defaults, Hetzner CX22 starting point, multi-instance pool formula, and N+1/query review guidance.

For staging handoff and UAT, use [docs/staging-handoff-checklist.md](docs/staging-handoff-checklist.md), [docs/release-evidence-template.md](docs/release-evidence-template.md), [docs/uat-findings-template.md](docs/uat-findings-template.md), [docs/uat-data-setup.md](docs/uat-data-setup.md), and [docs/uat-scripts.md](docs/uat-scripts.md). For Phase 2 pilot onboarding imports, use [docs/data-import.md](docs/data-import.md).

```powershell
npm.cmd run uat:setup
npm.cmd run uat:browser
```

```powershell
npm.cmd run security:check
npm.cmd run ui:check
npm.cmd run ui:browser
```

`security:check` expects a running API and uses `API_BASE_URL` when set. `ui:check` protects the Java-backed source, loading, error, and last-sync panels across the main screens.

`ui:browser` runs a Playwright browser regression against the Java-backed UI. It starts the local frontend proxy unless `UI_BASE_URL` is set, expects a Java API at `JAVA_API_BASE` or `http://127.0.0.1:8080`, logs in as the seeded platform admin and member, then verifies Dashboard, SACCO Registration, Subscriptions, Members, Operations, and Member Portal source/sync panels.

```powershell
npm.cmd run java:test
```

This runs the Java/Spring Boot backend tests.

The Java backend now owns the tenant foundation endpoint:

```text
GET http://127.0.0.1:8080/api/v1/tenants
GET http://127.0.0.1:8080/api/v1/tenants/{tenantId}
POST http://127.0.0.1:8080/api/v1/tenants
PATCH http://127.0.0.1:8080/api/v1/tenants/{tenantId}/status
POST http://127.0.0.1:8080/api/v1/auth/login
GET http://127.0.0.1:8080/api/v1/auth/me
POST http://127.0.0.1:8080/api/v1/auth/logout
GET http://127.0.0.1:8080/api/v1/users
POST http://127.0.0.1:8080/api/v1/users
GET http://127.0.0.1:8080/api/v1/audit-events
POST http://127.0.0.1:8080/api/v1/audit-events
GET http://127.0.0.1:8080/api/v1/branches
POST http://127.0.0.1:8080/api/v1/branches
GET http://127.0.0.1:8080/api/v1/members
POST http://127.0.0.1:8080/api/v1/members
GET http://127.0.0.1:8080/api/v1/members/{memberId}
PATCH http://127.0.0.1:8080/api/v1/members/{memberId}/status
POST http://127.0.0.1:8080/api/v1/member-auth/login
GET http://127.0.0.1:8080/api/v1/member-auth/me
POST http://127.0.0.1:8080/api/v1/member-auth/logout
GET http://127.0.0.1:8080/api/v1/financial-transactions
POST http://127.0.0.1:8080/api/v1/financial-transactions
PATCH http://127.0.0.1:8080/api/v1/financial-transactions/{transactionId}/status
GET http://127.0.0.1:8080/api/v1/chart-of-accounts
GET http://127.0.0.1:8080/api/v1/journal-entries
GET http://127.0.0.1:8080/api/v1/accounting-periods
PATCH http://127.0.0.1:8080/api/v1/accounting-periods/{periodId}/status
GET http://127.0.0.1:8080/api/v1/suppliers
POST http://127.0.0.1:8080/api/v1/suppliers
GET http://127.0.0.1:8080/api/v1/expenses
POST http://127.0.0.1:8080/api/v1/expenses
GET http://127.0.0.1:8080/api/v1/assets
POST http://127.0.0.1:8080/api/v1/assets
GET http://127.0.0.1:8080/api/v1/statement-lines
POST http://127.0.0.1:8080/api/v1/statement-lines
GET http://127.0.0.1:8080/api/v1/reconciliation
GET http://127.0.0.1:8080/api/v1/regulatory-report
POST http://127.0.0.1:8080/api/v1/integrations/mobile-money/callback
GET http://127.0.0.1:8080/api/v1/integrations/mobile-money/callbacks
GET http://127.0.0.1:8080/api/v1/notifications/deliveries
GET http://127.0.0.1:8080/api/v1/governance-meetings
POST http://127.0.0.1:8080/api/v1/governance-meetings
POST http://127.0.0.1:8080/api/v1/governance-meetings/{meetingId}/resolutions
GET http://127.0.0.1:8080/api/v1/complaints
POST http://127.0.0.1:8080/api/v1/complaints
PATCH http://127.0.0.1:8080/api/v1/complaints/{complaintId}/status
POST http://127.0.0.1:8080/api/v1/member-auth/mobile-complaints
GET http://127.0.0.1:8080/api/v1/loans
POST http://127.0.0.1:8080/api/v1/loans
PATCH http://127.0.0.1:8080/api/v1/loans/{loanId}/status
POST http://127.0.0.1:8080/api/v1/loans/{loanId}/disburse
GET http://127.0.0.1:8080/api/v1/loans/{loanId}/guarantors
POST http://127.0.0.1:8080/api/v1/loans/{loanId}/guarantors
GET http://127.0.0.1:8080/api/v1/loans/{loanId}/repayments
POST http://127.0.0.1:8080/api/v1/loans/{loanId}/repayments
GET http://127.0.0.1:8080/api/v1/member-auth/guarantor-requests
PATCH http://127.0.0.1:8080/api/v1/member-auth/guarantor-requests/{guarantorId}/status
```

```powershell
npm.cmd run test:api
```

This starts the development server on a test port and verifies the Phase 1 API foundation.

To run the same smoke test against a running Java backend:

```powershell
$env:API_BASE_URL = "http://127.0.0.1:8080/api/v1"
$env:SKIP_RATE_LIMIT_TEST = "1"
npm.cmd run test:api
Remove-Item Env:\API_BASE_URL, Env:\SKIP_RATE_LIMIT_TEST
```

The API smoke test now also covers Phase 2 branch and member onboarding endpoints.

After API login, the Members screen reads backend branches and members and posts new members to `/api/v1/members`.

After Platform Admin API login, the SACCO Registration screen reads backend tenants and posts new SACCO applications to `/api/v1/tenants`.

SACCO Registration also shows a backend-backed onboarding control center for applications, approvals, licence watch, onboarding progress, package coverage, and activation gates.

After Platform Admin API login, the Subscriptions screen reads backend packages/invoices and records subscription payments through `/api/v1/subscriptions/:id/payments`.

Subscriptions also shows a billing control center for invoice totals, paid/outstanding balances, active subscriptions, billable members, per-member tier usage, fixed-tier usage, and payment access.

After SACCO API login, the Transactions screen reads backend financial postings and submits new pending transactions to `/api/v1/financial-transactions`.

Transactions also shows a backend-backed posting control center with posted, pending, reversed, reversible, rejected, and statement-ready totals plus direct receipt, statement, and reversal actions.

After SACCO API login, the Loans screen reads backend loan files and submits new loan applications to `/api/v1/loans`.

Loans also shows a backend-backed control center with portfolio value, outstanding balance, ready-to-disburse loans, repayments, guarantor-pending counts, and DSR watch indicators.

SACCO staff can request loan guarantors, and members can accept or reject guarantee requests from the Member portal.

SACCO staff can approve guaranteed loan applications and disburse approved loans.

SACCO staff can record repayments on active loans, with balances reduced by the backend.

After API login, the Reports screen reads the backend chart of accounts and balanced journal entries.

Reports also shows a backend-backed control center for ledger integrity, reconciliation exceptions, compliance status, governance items, accounting periods, operations exceptions, and operating assets.

Reports also show reconciliation results for imported bank, cash, mobile-money, and payroll statement lines.
The Treasurer can export filtered cash-book, transaction-register, and reconciliation reports to Excel or use the browser’s Print or save PDF action. Exports include all matching rows across pages.
In the Staff portal, Treasurer Accounting shows matched pairs and a searchable exception list with possible duplicates, amount differences, and entries missing a counterpart. The backend remains the source of matching decisions.

Reports include governance meetings, open resolutions, and member/service complaints from the backend.

Reports include formatted A4 PDF and Excel regulatory summaries for supervisory filing.

Reports include accounting periods, and closed periods block ordinary financial postings.

Reports include supplier expenses, and posted expenses feed the accounting ledger.

Reports include a fixed asset register, acquisition journals, and derived depreciation journals.

Reports include mobile-money callback history, and duplicate provider callbacks are idempotent.

Members receive in-app notifications for mobile-money collections and loan repayments.

Reports and Dashboard show simulated SMS/email provider deliveries for member notifications.

Operations shows Java-backed monitoring counts, operational alerts, production readiness gates, and direct links to Phase 7 runbooks after API login.

Dashboard KPIs switch to backend member, transaction, loan, approval, audit, and operations counts after API login.

The app shell shows a status strip for tenant context, staff API session, member session, operations scope, and last backend sync across every screen.

Operations shows a backend-backed command center for release readiness, alert load, exception load, queue pressure, API scope, database status, and runbook coverage.

Members shows backend summary KPIs, balance totals, branch coverage, and direct statement/profile actions after API login.

Member Portal includes a mobile dashboard card with server-confirmed balances, last-updated time, loan totals, notifications, and a demo mobile-money payment action.

Member Portal also shows a self-service control center for total balance, loan exposure, guarantee decisions, notifications, server status, offline drafts, and member/KYC status.

Members can submit a mobile loan application from the Member Portal and see the dashboard refresh after server confirmation.

Members can save offline complaint drafts locally and sync them later from the Member Portal.

The Flutter clients live under `mobile/member_app`, `mobile/staff_app`, and `mobile/proprietor_app`. They provide member self-service, SACCO operations, and platform-owner administration respectively, with production API access defaulting to `https://globalntereka.com/api/v1`.

All API and static responses now include baseline security headers, and public login/callback endpoints include in-memory rate limiting for the development build.

After API login, the Approvals screen reads pending financial postings and posts or rejects them through `/api/v1/financial-transactions/:id/status`.

Approvals also shows a backend-backed control center for pending queue size, pending value, workflow coverage, decision history, corrections, and checker-clear status.

The first screen is a single login form requiring `code`, `username`, and `password`. Use `PLATFORM` for platform administration, `GREE` for A-Z Community Group, or `LAKE` for Mutwe Community Group. The code selects the tenant context, allowing the same official email to be used safely in both SACCOs. A delivered temporary password opens only the mandatory password-change step.

Members can login from **Member portal** using their issued membership number, phone, or email plus password to view their savings, shares, and welfare balances. Staff whose active member record is linked to their active staff account may use the same staff email or phone and completed staff password in the Member app. Activating or linking an active staff account automatically activates its membership, and an active staff account must be suspended before its linked membership can be suspended or deactivated. Tenant scope is enforced, and first-login or MFA-protected staff credentials are not accepted as a member-login fallback. Seeded demo member credentials work only in development/demo mode when `SACCO_DEMO_LOGINS_ENABLED=true`.

## API documentation

The integrator-facing HTTP API is documented in [`openapi.yaml`](openapi.yaml) (OpenAPI 3.0.3). It
covers authentication, member self-service, mobile-money integration (signed callbacks and member
payment requests), and the core financial/loan read and maker-checker approval endpoints, including
the response envelope, error model, bearer/member/callback-signature auth, and rate-limit responses.

When deployed, the file is also served at `/openapi.yaml`. To browse it interactively:

- Paste it into the [Swagger Editor](https://editor.swagger.io/), or
- Run `npx @redocly/cli preview-docs openapi.yaml`, or
- Import it into Postman/Insomnia to generate a request collection.

It is maintained by hand alongside the code; treat the Spring Boot backend as the source of truth if
the two ever diverge.

## High availability

Deployment modes, RPO/RTO targets, Redis shared-state requirements, and failover rehearsal steps are
documented in [`docs/high-availability.md`](docs/high-availability.md). Single-node production keeps
`SACCO_EXPECTED_BACKEND_INSTANCES=1`; any declared multi-instance deployment must provide
`SACCO_RATE_LIMIT_STORE=redis` and `SACCO_REDIS_URL`, or the Java backend fails startup.

## Data protection

Privacy controls and remaining compliance work are documented in
[`docs/data-protection.md`](docs/data-protection.md). Member list/search responses now return masked
phone, email, and national ID values with `privacyScope=summary_masked`; authorized member detail
responses keep full editable data with `privacyScope=detail_full`. Members can also update privacy
notice, SMS, email, mobile-money, and provider data-sharing consent from the member portal, with an
audit event written for each change.

## Demo roles

- Select **Platform Administration** to manage registrations, packages, subscriptions, support, and platform audit events.
- Select a SACCO tenant to manage members, transactions, loans, approvals, and member portal views for that SACCO.

## Production next steps

The Java API, PostgreSQL/Flyway schema, authentication, MFA, RBAC, tenant controls, approval limits,
provider adapters, and automated security/financial tests are implemented. Production completion now
focuses on closing the remaining assurance and architecture gaps:

- Persist immutable journal entries and journal lines, with database-enforced balanced postings.
- Centralize branch authorization across every branch-sensitive module and add PostgreSQL row-level
  security as defence in depth for tenant isolation.
- Generalize member balances and posting rules from the three built-in funds to configurable funds.
- Replace local document storage with encrypted object storage; mandatory ClamAV scanning already fails closed in production and participates in readiness health.
- Complete live provider certification, callback evidence, settlement reconciliation, and operational
  ownership for mobile money, SMS, and email.
- Enforce release signing, device acceptance, accessibility, offline, and hosted-backend smoke tests for
  all Flutter clients before store publication.
- Capture hosted HA, alert routing, centralized logging, off-server backup, restore, RPO, and RTO evidence.
- Expand pagination and OpenAPI coverage across the complete controller surface and enforce dependency,
  container, and static-analysis security scans in CI.

## Planning

- [Development plan](docs/development-plan.md)
- [Requirements trace](docs/requirements-trace.md)
- [Data model](docs/data-model.md)
- [API route map](docs/api-route-map.md)
- [Deployment guide](docs/deployment.md)
- [Staging readiness plan](docs/staging-readiness.md)
- [Monitoring guide](docs/monitoring.md)
- [User manual](docs/user-manual.md)
- [Administrator manual](docs/administrator-manual.md)
- [Technical manual](docs/technical-manual.md)
- [Security review checklist](docs/security-review.md)
- [Member mobile app](mobile/member_app/README.md)
- [Staff mobile app](mobile/staff_app/README.md)
- [Proprietor mobile app](mobile/proprietor_app/README.md)

## Seeded API accounts

- Production proprietor: `rsembajjwe@gmail.com` / configured bootstrap password, changed on first login
- Platform admin: `admin@platform.local` / `Admin@12345`
- SACCO admin: `admin@greenvalley.local` / `Sacco@12345`
- Treasurer: `rsembajjwe1@gmail.com` / temporary password delivered by email
- Secretary: `rsembajjwe2@gmail.com` / temporary password delivered by email
- Chairperson: `rsembajjwe@gmail.com` / temporary password delivered by email
- Member: `GREE-0001` / `Member@12345`

Seeded staff and member credentials are rejected outside development/demo mode by keeping `SACCO_DEMO_LOGINS_ENABLED=false`. Production startup does not suspend members, staff, or alter their funds. Destructive demo-seed cleanup is disabled unless the operator deliberately enables the sanitizer and supplies its exact confirmation phrase.

Development/demo staff login codes:

- Platform admin code: `PLATFORM`
- A-Z Community Group code: `GREE`
- Mutwe Community Group code: `LAKE`
