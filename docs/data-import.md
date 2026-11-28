# Pilot Data Import

## Staff app workflow

Open **Reports -> Accounting operations -> Imports**. Choose the import type, select a UTF-8 CSV or Excel workbook (maximum 5 MB), and select the worksheet when the workbook contains more than one populated sheet. Run **Validate** before **Commit**. Commit remains disabled until the exact current data has passed a backend dry run; any edit invalidates that validation.

The Staff app exposes member, member metadata/KYC, opening balance, savings deposit, loan book, and historical loan repayment imports according to the signed-in user's permissions. Imports remain tenant-scoped and backend validation is authoritative.

Phase 2 starts with member onboarding and opening balance imports for pilot SACCO setup. The goal is to let staff validate spreadsheet data before saving it, with no manual database edits.

## Excel Workbook Templates

Excel-ready `.xlsx` templates are available in `docs/import-templates`:

- `members-import-template.xlsx`
- `member-metadata-import-template.xlsx`
- `opening-balances-import-template.xlsx`
- `savings-deposits-import-template.xlsx`
- `loan-book-import-template.xlsx`
- `repayment-history-import-template.xlsx`

Each workbook has:

- `Template` sheet with the exact backend CSV headers and sample rows.
- `Guidance` sheet with the most important validation rules.

The backend import APIs still accept JSON rows parsed from CSV. These workbooks are preparation aids for SACCO staff who prefer Excel before pasting/exporting CSV into the platform.

## Bank statement reconciliation import

Staff with `accounting:post` can open **Reconciliation** and select **Import file**. CSV and Excel files support `externalReference` (or `reference`), `amount`, `statementDate` (or `date`), `description`, and `channel`. Channel defaults to `bank`; date defaults to the import date. Amounts must be signed and non-zero. The app confirms the selected worksheet and row count before sending a maximum of 2,000 lines to the all-or-nothing batch endpoint.

Regenerate and verify the workbooks with:

```powershell
npm.cmd run imports:templates
npm.cmd run imports:check
```

## Member Import Flow

1. Create or approve the SACCO tenant.
2. Create at least one branch for the tenant.
3. Sign in as platform admin or the SACCO's own staff user.
4. Open Members and select `Import members`.
5. Copy or edit the CSV template.
6. Run `Validate`.
7. Run `Import` only after validation passes.
8. Confirm imported members appear as `pending_approval`.

## Required Member Columns

| Column | Rule |
| --- | --- |
| `membershipNo` | Required, unique inside the SACCO and unique within the import file. |
| `branchId` | Required, must belong to the selected SACCO tenant. |
| `fullName` | Required. |
| `memberType` | Optional; defaults to `individual`. Allowed: `individual`, `group`, `institutional`, `corporate`. |
| `phone` | Required. |
| `email` | Optional. |
| `nationalId` | Optional. |
| `kycStatus` | Optional; defaults to `pending_verification`. |
| `joiningDate` | Optional; defaults to current date. |
| `password` | Required temporary member portal password, minimum 8 characters. |

## API Contract

Get the tenant-scoped template:

```http
GET /api/v1/members/import-template?tenantId={tenantId}
```

Validate or import rows:

```http
POST /api/v1/members/import
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "tenantId": "tenant_green",
  "dryRun": true,
  "rows": [
    {
      "membershipNo": "GREE-0100",
      "branchId": "branch_green_main",
      "fullName": "Pilot Member",
      "memberType": "individual",
      "phone": "+256700000000",
      "email": "pilot.member@example.local",
      "nationalId": "CM0000000PILOT",
      "kycStatus": "pending_verification",
      "joiningDate": "2026-07-18",
      "password": "Member@12345"
    }
  ]
}
```

## Member Profile Metadata Import Flow

## Bulk Savings Deposit Import

Use the savings import for historical or recurring deposits. It creates `pending_approval`
financial transactions; it does not directly change member balances. A checker must approve the
transactions through the normal maker-checker workflow.

```http
GET /api/v1/financial-transactions/savings/import-template?tenantId={tenantId}
POST /api/v1/financial-transactions/savings/import
```

Columns:

| Column | Rule |
| --- | --- |
| `membershipNo` | Required and must belong to the selected SACCO and staff branch scope. |
| `amount` | Required positive numeric amount. |
| `postingDate` | Optional `YYYY-MM-DD`; rejected when the accounting period is closed. |
| `reference` | Required and unique in the file and tenant transaction history. |
| `channel` | `cash`, `mobile_money`, `bank`, or `payroll_deduction`. |
| `narration` | Optional audit/member-facing description. |

The request supports `dryRun: true` for row-level validation before posting. A batch is limited to
500 rows, is tenant-scoped, and produces one audit event. Use an idempotent reference per row when
retrying a file.

Use profile metadata import after member records exist. One CSV supports four `recordType` values:

- `kyc_status` updates the member KYC status.
- `document` records KYC/document metadata and storage keys.
- `next_of_kin` records emergency or family contacts.
- `beneficiary` records beneficiary allocation percentages.

Validation is all-or-nothing:

- The member must exist in the selected SACCO.
- `kycStatus` and `verificationStatus` must use supported KYC states.
- `documentType` must be one of the supported document categories.
- Next-of-kin rows require full name, relationship, and phone.
- Beneficiary rows require full name, relationship, and allocation percentage.
- Existing plus imported beneficiary allocations cannot exceed `100`.
- Duplicate metadata rows in the same file are rejected.

## Member Profile Metadata Columns

| Column | Rule |
| --- | --- |
| `recordType` | Required. Allowed: `kyc_status`, `document`, `next_of_kin`, `beneficiary`. |
| `membershipNo` | Required, must already exist in the selected SACCO. |
| `fullName` | Required for `next_of_kin` and `beneficiary`. |
| `relationship` | Required for `next_of_kin` and `beneficiary`. |
| `phone` | Required for `next_of_kin`; optional for `beneficiary`. |
| `address` | Optional next-of-kin address. |
| `primaryContact` | Optional `true`/`false` for `next_of_kin`. |
| `allocationPercent` | Required for `beneficiary`; total allocations cannot exceed `100`. |
| `documentType` | Required for `document`. Allowed: `national_id`, `photo`, `signature`, `bylaws`, `registration_certificate`, `other`. |
| `storageKey` | Required for `document`; points to the file/object-store key. |
| `verificationStatus` | Optional for `document`; defaults to `pending_verification`. |
| `kycStatus` | Required for `kyc_status`. |

Validate or import profile metadata:

```http
POST /api/v1/members/metadata-import
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "tenantId": "tenant_green",
  "dryRun": true,
  "rows": [
    {
      "recordType": "document",
      "membershipNo": "GREE-0100",
      "documentType": "national_id",
      "storageKey": "kyc/GREE-0100/national-id.pdf",
      "verificationStatus": "verified"
    },
    {
      "recordType": "beneficiary",
      "membershipNo": "GREE-0100",
      "fullName": "Sample Beneficiary",
      "relationship": "daughter",
      "phone": "+256700333444",
      "allocationPercent": "50"
    }
  ]
}
```

## Loan Book Import Flow

Use loan book import after members are active and opening balances have been validated.

1. Open Loans.
2. Select `Loan book import`.
3. Copy or edit the CSV template.
4. Run `Validate`.
5. Run `Import` only after validation passes.
6. Confirm the imported loans appear as `active` or `closed`.

Loan book validation checks:

- The member exists in the selected SACCO and is active.
- The product is one of the configured loan products.
- Original amount is greater than zero.
- Outstanding balance is not negative and does not exceed original amount.
- Repayment period is between 1 and 60 months.
- Remaining months are not greater than repayment months.
- Monthly installment times remaining months covers outstanding balance.
- Closed loans have zero outstanding balance.

## Loan Book Columns

| Column | Rule |
| --- | --- |
| `membershipNo` | Required, must belong to an active member in the selected SACCO. |
| `product` | Required. Allowed: `Development Loan`, `Emergency Loan`, `Agriculture Loan`, `School Fees Loan`. |
| `originalAmount` | Required numeric amount greater than `0`. |
| `outstandingBalance` | Required numeric amount between `0` and original amount. |
| `repaymentMonths` | Required whole number from `1` to `60`. |
| `remainingMonths` | Required whole number from `0` to repayment months. |
| `monthlyInstallment` | Required when remaining months are greater than `0`. |
| `disbursedDate` | Optional `YYYY-MM-DD`; defaults to current date. |
| `status` | `active` or `closed`. |
| `purpose` | Optional migration note or loan purpose. |

Validate or import loan book rows:

```http
POST /api/v1/loans/import
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "tenantId": "tenant_green",
  "dryRun": true,
  "rows": [
    {
      "membershipNo": "GREE-0100",
      "product": "Development Loan",
      "originalAmount": "1200000",
      "outstandingBalance": "900000",
      "repaymentMonths": "12",
      "remainingMonths": "9",
      "monthlyInstallment": "100000",
      "disbursedDate": "2026-04-18",
      "status": "active",
      "purpose": "Migrated dairy equipment loan"
    }
  ]
}
```

`dryRun=true` validates without saving. `dryRun=false` saves the whole batch only when every row is valid.

## Repayment History Import Flow

Use repayment history import after the migrated loan book is imported. This import records historical repayments that already happened before go-live.

Important accounting rule: repayment history does not reduce the migrated outstanding balance again. The loan book row already carries the current outstanding balance. Repayment history only creates repayment records up to the already-paid amount, calculated as `originalAmount - outstandingBalance` minus any existing imported repayments.

1. Open Loans.
2. Select `Repayment history`.
3. Copy or edit the CSV template.
4. Run `Validate`.
5. Run `Import` only after validation passes.
6. Confirm loan repayment totals and member statements.

Repayment history validation checks:

- The member exists in the selected SACCO.
- The product matches an imported active or closed loan for that member.
- `loanDisbursedDate` is required when more than one matching loan exists.
- Amount is numeric and greater than zero.
- Channel is one of the supported repayment channels.
- Reference is required, unique in the file, and not already recorded.
- Imported history cannot exceed the paid-to-date amount for the loan.

## Repayment History Columns

| Column | Rule |
| --- | --- |
| `membershipNo` | Required, must belong to a member in the selected SACCO. |
| `product` | Required, must match the imported loan product. |
| `loanDisbursedDate` | Optional `YYYY-MM-DD`; required when the member has multiple matching loans. |
| `amount` | Required numeric amount greater than `0`. |
| `channel` | Required. Allowed: `cash`, `bank`, `mobile_money`, `payroll`. |
| `reference` | Required unique repayment reference. |
| `receivedDate` | Optional `YYYY-MM-DD`; defaults to current date. |
| `narration` | Optional repayment note. |

Validate or import repayment history rows:

```http
POST /api/v1/loans/repayments/import
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "tenantId": "tenant_green",
  "dryRun": true,
  "rows": [
    {
      "membershipNo": "GREE-0100",
      "product": "Development Loan",
      "loanDisbursedDate": "2026-04-18",
      "amount": "300000",
      "channel": "bank",
      "reference": "LRH-GREE-0100-001",
      "receivedDate": "2026-05-18",
      "narration": "Migrated historical repayment"
    }
  ]
}
```

## Validation Evidence

Record these values in the release evidence pack before pilot onboarding:

- Import template version and commit SHA.
- Tenant and branch used for validation.
- Total rows, created rows, skipped rows, and validation errors.
- Confirmation that no cross-tenant branch IDs were accepted.

## Migration Evidence Reconciliation

After running pilot imports, generate a tenant-scoped evidence pack from the Java API:

```powershell
$env:API_BASE_URL = "http://127.0.0.1:8080/api/v1"
$env:MIGRATION_TENANT_ID = "tenant_green"
$env:MIGRATION_ADMIN_EMAIL = "admin@platform.local"
$env:MIGRATION_ADMIN_PASSWORD = "Admin@12345"
npm.cmd run migration:evidence
```

Optional settings:

- `MIGRATION_EVIDENCE_DIR` changes the output directory. Default: `reports/migration-evidence`.
- `MIGRATION_EVIDENCE_FILES_ROOT` checks KYC document storage keys against a local/object-store mounted folder.
- `MIGRATION_EVIDENCE_STRICT=true` exits with failure when reconciliation has `FAIL` checks.

The script writes:

- `summary.md` with pass/warn/fail checks.
- `members.csv` with member balances, KYC metadata, document counts, next-of-kin counts, and beneficiary allocation totals.
- `loans.csv` with loan paid-to-date capacity versus repayment history totals.
- `audit.csv` with import audit coverage by resource type.

The reconciliation flags:

- Member balances that do not match posted transaction movements.
- Members with balances but no opening-balance-style transaction evidence.
- Verified KYC members without verified document metadata.
- KYC document metadata whose storage key cannot be checked or is missing when a file root is supplied.
- Beneficiary allocations above `100%` or partial allocations that need confirmation.
- Migrated loans where imported repayment history exceeds paid-to-date capacity.
- Missing import audit events.

Seeded demo data note:

- Running this against the default H2/demo seed can produce expected balance and import-audit warnings because seeded member balances predate the Phase 2 import flow.
- A pilot migration run should treat `FAIL` checks as blockers unless the release evidence explicitly explains the accepted source of truth.
- For imported pilot SACCO data, use `MIGRATION_EVIDENCE_STRICT=true` so balance, repayment-capacity, and allocation failures stop the gate.

Latest local tool validation:

- On `2026-07-18`, `npm.cmd run migration:evidence` was run against a local H2 Java backend on `http://127.0.0.1:18084/api/v1`.
- The report was generated successfully under `reports/migration-evidence`.
- Expected seeded-data findings were produced: member balance reconciliation failures for seeded balances, opening-balance evidence warnings, and missing import audit coverage for seed data.
- Loan repayment capacity checks passed for the seeded loan records.

## Opening Balance Import Flow

Use opening balances after member records exist and before live posting starts.

1. Open Transactions.
2. Select `Opening balances`.
3. Copy or edit the CSV template.
4. Run `Validate`.
5. Run `Import` only after validation passes.
6. Confirm member balances, posted financial transactions, and member statements.

Opening balances are posted as normal financial transactions:

- `savingsBalance` posts as `savings_deposit`.
- `sharesBalance` posts as `share_purchase`.
- `welfareBalance` posts as `welfare_contribution`.
- Zero-value columns are skipped.
- The whole batch is rejected if any row has validation errors.

## Opening Balance Columns

| Column | Rule |
| --- | --- |
| `membershipNo` | Required, must already exist in the selected SACCO tenant, and cannot repeat in the file. |
| `savingsBalance` | Optional numeric amount; defaults to `0`. |
| `sharesBalance` | Optional numeric amount; defaults to `0`. |
| `welfareBalance` | Optional numeric amount; defaults to `0`. |
| `reference` | Optional base reference; transaction references get `-SAV`, `-SHR`, or `-WEL` suffixes. |
| `postingDate` | Optional `YYYY-MM-DD`; rejected when the accounting period is closed. |
| `narration` | Optional narration copied to posted ledger rows. |

Validate or import opening balances:

```http
POST /api/v1/financial-transactions/opening-balances/import
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "tenantId": "tenant_green",
  "dryRun": true,
  "rows": [
    {
      "membershipNo": "GREE-0100",
      "savingsBalance": "100000",
      "sharesBalance": "50000",
      "welfareBalance": "10000",
      "reference": "OB-GREE-0100",
      "postingDate": "2026-07-18",
      "narration": "Opening balances from pilot data import"
    }
  ]
}
```

## Next Import Slices

- Opening balance import UI/API is implemented; next hardening is accounting journal evidence for each posted opening balance.
- Loan book and repayment history import UI/API are implemented; next hardening is matching imported history to statement evidence.
- Contact, next-of-kin, beneficiary, and KYC document metadata import is implemented; next hardening is file/object-storage reconciliation.
- Spreadsheet `.xlsx` templates are implemented with header checks against Java backend constants.
