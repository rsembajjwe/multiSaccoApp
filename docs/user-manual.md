# User Manual

This manual is for SACCO staff and members using the SACCO Management Platform.

## Login

1. Open `/portal/` and choose **Member** or **SACCO Staff**.
2. Enter your SACCO ID, username, and password.
3. For platform administration, open `/AdminPortal/` and enter your username and password.
4. Complete verification if your account requires it, then open the workspace for your role.

Staff users see only records for their SACCO unless they are platform administrators.
Platform administrators can also be limited by assigned platform roles and permissions.

Member and staff lifecycle changes are deliberate actions:

- Editing a member profile cannot activate, suspend, or deactivate the membership.
- Use the separate member status action to confirm and audit a membership status change.
- Linking a staff account never changes membership status automatically.
- Activate the membership first before linking or activating its staff account.
- Deployments and application restarts do not change live membership, staff, or fund records.

## Staff Access

In the SACCO Staff web portal, the **Staff access** menu is visible to accounts with `users:view`.
Read-only users can inspect their SACCO's staff directory. A Chairperson with `users:create` can:

- Invite staff through their registered email address.
- Correct staff profile details.
- Suspend or reactivate another staff account.
- Inspect active sessions and revoke one session or every session.
- Reset another staff member's MFA or email a password-reset code.
- Assign tenant roles.

With `roles:view` and `roles:create`, the Chairperson can also create or edit non-protected custom
roles. Permission choices are limited to permissions the Chairperson already holds. The current
Chairperson cannot suspend or force-logout their own account.

Platform administrators use **Security and audit** in `/AdminPortal/` for equivalent platform staff
controls. Password-reset confirmations show only a masked destination; never ask a staff member to
share a password, MFA code, or reset code.

## Payment Methods

In the Admin Portal, open **Payment methods** to compare cash, mobile money, and other channels for Tereka subscriptions and SMS purchases. The report requires `subscriptions:view`.

- Choose a Kampala date range. If you can view the SACCO directory, you can also filter to one SACCO.
- Compare the UGX amount, number of collected payments, and share of total collections for each method.
- Switch **Records** to **Uncollected attempts** to inspect pending or failed payments separately. Use payment and provider references to trace individual records.
- A Pesapal payment counts as mobile money when the provider identifies a mobile-money method. Other or unidentified channels appear in a separate category.

## SACCO Deposit Channels

In the Admin Portal, open **SACCO deposit channels** with the `reports:view` permission. Choose a Kampala date range and optional fund product, then apply the filters to compare cash and mobile-money deposit counts and amounts by SACCO.

Select **View deposits** to see each matching posted deposit, its fund product, channel, posting date, and available references. The report excludes pending deposits, posted reversals, bank transfers, and platform billing.

## Complimentary Access

In the proprietor app, open **Billing** to grant temporary free access. This action requires the
`subscriptions:manage` permission.

- On a SACCO subscription card, select **Free month** to add 30 days or **Custom extension** to add 1-365 days.
- Under **Complimentary member access**, select the SACCO and an active member, then enter 1-365 days.
- Enter a reason for every grant. The system records the operator, reason, grant time, and resulting expiry in the audit trail.
- A member grant does not mark the UGX 5,000 annual subscription as paid and does not create revenue.
- Member access cannot continue beyond the SACCO's own active subscription expiry.
- Suspended, inactive, and exited members are excluded from the member selector.

## Share Purchases

The Chairperson sets **Share price** in SACCO Settings. A new purchase must equal that price, and each member can buy one share per Kampala calendar day. A pending payment reserves the day's purchase while it is open. The price saved on a purchase stays with that purchase when the Chairperson changes the price.

Members can open the **Share register** from their dashboard to see the share price and their recorded share count and ledger value. The monthly passbook grid shows dates, references, a tick for each purchased share, separate reversal marks, and opening and carry-forward counts. Earlier share balances remain part of the total value. An audited opening quantity counts toward holdings and carry-forward without creating a purchase or changing the balance. A balance with no recorded quantity is shown as unverified.

In the Member web portal, **Overview** shows Savings, Shares, Welfare, and Loan balance. Open the tabs below those totals to see Savings and Welfare products, the Shares passbook, or individual loans. Choose a **Share product** to limit the passbook and its counts to that product.

The **Daily share calendar** marks a share on its purchase date in Kampala time after posting. A reversed purchase has a separate mark. **Opening shares** shows one ticked box for each share carried into the selected period.

Under **Settings → Annual deposit split**, the Chairperson sets the policy year, share product, whether a share is required when the daily slot is available, and the Savings or Welfare percentages for the remainder. The percentages must total 100%. A member who already bought or reserved one share that day receives no second share in a split deposit.

In Treasurer **Collections → Split cash deposit**, select the member and enter the amount actually received. Preview the allocations before posting. This workflow records the product amounts together under one split receipt reference.

To accept prepaid shares, enable them in the annual policy and set the share price, daily maximum and Savings overflow product. A cash deposit of UGX 35,000 at UGX 5,000 per share and one share per day funds seven dates with available slots. Only posted shares are ticked. Cash is recorded when received. The system credits future shares as their dates arrive and sends any amount that does not fit through 31 December to the selected Savings product.

In the Staff web portal, open **Member audit**, select a member, and choose **Open share register** under Shares. Staff with transaction-view access can review the same monthly register within their assigned SACCO and branch scope.

## Member Management

Use **Members** to register and maintain member records.

- Create a member with branch, membership number, contact details, and identity number. New members enter `pending_verification`.
- Update member status when a member is approved, suspended, activated, or exited.
- Member identity-document upload is optional. Retain a copy only where the SACCO's lawful policy requires it; if a file is uploaded, resolve its review before approving KYC.
- A pending membership becomes active automatically when final KYC verification succeeds. Suspended, exited, or otherwise restricted memberships are never reactivated automatically.
- Have a different authorised user inspect the original identity document and complete every manual verification check: consent, member presence (in person or live video), original document inspection, matching identity details, and photo match. Never ask for or record a PIN, fingerprint, or other biometric.
- Complete the member-level KYC decision only after independently reviewing the verified evidence. Rejections and expiries require reasons.
- Under SACCO setup, upload both the registration certificate and SACCO bylaws. Each document requires independent Proprietor verification; a local-authority letter is supporting evidence only and cannot replace either mandatory document.
- Registration-certificate uploads require the certificate number, issuing authority, and issue date. PDF, JPEG, PNG, and WebP evidence is supported. Staff can preview submitted evidence before review.
- Uploading a replacement certificate or bylaws supersedes every earlier version immediately. The SACCO remains unready until the Proprietor verifies the replacement. Expired evidence never satisfies activation readiness, and the submitting staff user receives a deduplicated reminder before dated evidence expires.
- Under SACCO setup, post the bank account held in the group's name and upload a bank statement, account confirmation letter, or equivalent bank-issued image. The account remains pending until the Proprietor confirms it; rejected evidence must be corrected and resubmitted.
- The Organization KYC screen displays one readiness checklist covering organization documents, required officials and their KYC, and bank-confirmation requirements. Submitters receive an in-app notification when evidence is verified or rejected.
- Add one or more next-of-kin contacts during onboarding and identify the primary emergency contact.
- Add beneficiaries with percentage allocations. The Staff app shows the allocated and remaining percentages and prevents the combined allocation from exceeding 100%.
- Download the member import template before preparing bulk uploads.

Member balances are updated by posted financial transactions and loan repayments, not by editing the member record directly.

## Transactions

Use **Transactions** to capture SACCO financial movements.

Supported transaction types include:

- Savings deposits.
- Share purchases.
- Welfare contributions.
- Contributions to any other active SACCO fund configured under Fund Types.
- Withdrawals.

Only the Treasurer can post SACCO funds. In the Staff app, open **Transactions**, choose **New > Financial contribution**, select the member and contribution fund, enter the cash amount and narration, then confirm the posting. The member's fund balance and the Treasurer's cash book update atomically, and the app displays a receipt that can be copied for the member.

Use the **Contributions** transaction filter to review savings, shares, welfare, and custom-fund contributions together. Mobile-money contribution capture remains disabled until provider configuration is completed.

Cash contributions post immediately under the Treasurer's authority. Non-cash transactions that use maker-checker remain `pending_approval` and do not change balances until approved by an authorized checker.

## Approvals

Use **Approvals** to review pending financial postings.

- Approve valid postings to update savings, shares, or welfare balances.
- Reject incorrect postings with a clear reason.
- The maker-checker rule prevents a user from approving their own transaction.

## Receipts, Statements, and Reversals

Posted transactions can produce receipt details for member confirmation.

Member statements show posted movements with running savings, shares, and welfare balances. Portable member reports are generated as formatted A4 PDF files.

If a posted transaction is wrong, create a reversal. A reversal creates a new posted correcting entry and references the original transaction. The original transaction remains in the audit trail.

## Loans and Guarantors

Use **Loans** to submit, review, approve, disburse, and repay member loans.

1. Submit a loan application for an active member.
2. Request guarantors where required.
3. Members accept or reject guarantor requests from the member portal.
4. Approve only when the required guarantee controls are satisfied.
5. Disburse an approved loan.
6. Record repayments against active loans.

The backend rejects overpayments, duplicate repayment references, and disbursements before approval.

Before approval, a Loans Officer records a credit appraisal with the recommended amount, term, and affordability notes. The same officer cannot approve that loan. Approval enforces the SACCO's configured DSR limit and single, dual, or committee signature threshold. Configure these controls under **SACCO setup > Loan credit policy**.

## Reports

In the Staff app dashboard, expand **Oversight** and open **Reports**. The
**Reports** tab provides the SACCO summary with **Export A4 PDF** and **Export
Excel (.xlsx)** actions. Generated files open in the device share/save sheet.
Use **Regulatory** or **Open regulatory report** for the supervisory snapshot.
The **Fund deposits by payment mode** section groups every posted, non-reversed
deposit by fund source and product, then by Cash, Mobile Money, Bank, or Payroll.
Mobile Money is split further into the provider line, including MTN and Airtel.
The same breakdown is included in the A4 PDF and Excel summary exports.

In the Proprietor app, open **Business reports > Deposits**. **Platform revenue
deposits** separates Subscription and SMS revenue by payment mode and provider.
**SACCO fund deposits** shows the corresponding fund/product collection split
for every SACCO. Subscription expiry SMS notifications name the affected SACCO
and consume SMS units from the proprietor platform wallet; failed sends are
refunded to that wallet.
The **Fund deposits by payment mode** section groups every posted, non-reversed
deposit by fund source and product, then by Cash, Mobile Money, Bank, or Payroll.
Mobile Money is split further into the provider line, including MTN and Airtel.
The same breakdown is included in the A4 PDF and Excel summary exports.

In the Proprietor app, open **Business reports > Deposits**. **Platform revenue
deposits** separates Subscription and SMS revenue by payment mode and provider.
**SACCO fund deposits** shows the corresponding fund/product collection split
for every SACCO. Subscription expiry SMS notifications name the affected SACCO
and consume SMS units from the proprietor platform wallet; failed sends are
refunded to that wallet.

For member-specific reports, open **Members**, select the member, and choose
**Member reports**. Authorized staff can export:

- A member summary showing total savings, every fund-type balance, outstanding
  loan balance, guaranteed-loan liabilities, and total exposure.
- A selected-month savings report showing opening balance, deposits,
  withdrawals, closing balance, and each savings transaction.
- Detailed loan payment history showing every loan and chronological repayment
  transactions with references, channels, amounts, and statuses.

Use **Reports** for:

- Chart of accounts.
- Journal entries.
- Reconciliation.
- Regulatory summaries.
- Accounting periods.
- Supplier expenses.
- Fixed assets.
- Governance meetings and resolutions.
- Complaints.
- Mobile-money callbacks.
- Notification deliveries.

### Reconcile statement activity

1. Open **Payments > Reconciliation**. Staff with view access can review coverage, matches, and exceptions.
2. A Treasurer uses **Import line** to record the exact statement reference, signed amount, channel, date, and description. Positive amounts are receipts; negative amounts are withdrawals or charges.
3. In **Exceptions**, use **Attribute account** to confirm the suggested SACCO collection account or select another active SACCO bank account.
4. Refresh the report. The system matches only when tenant, cash account, reference, and signed amount agree; unresolved statement and ledger lines remain visible.
5. Do not force or delete mismatches. Correct the source evidence or post an auditable reversal or correction. Closed accounting periods and duplicate references are rejected by the backend.

Closed accounting periods block ordinary postings, loan disbursements, repayments, expenses, assets, and statement imports for the closed date range.

### Accounting operations

From **Reports**, open **Accounting operations** to create and close monthly periods, register and value fixed assets, and run controlled CSV migration imports. Import Commit remains unavailable until the unchanged CSV passes a backend dry run.

Fixed-asset lifecycle actions require a reason, effective date, and retry-safe idempotency key. Actions cannot be future-dated, backdated before purchase, inserted before a later lifecycle event, or posted into a closed period. Disposal proceeds require the receiving channel. Revalued and impaired assets continue prospective depreciation, and disposal journals derecognize gross cost, accumulated depreciation, impairment, and remaining revaluation reserve without deleting the asset history.

## Subscription and SMS Web Portal

Open `https://globalntereka.com/portal` to manage digital subscriptions and SMS credits.

- **Proprietor:** sign in with platform credentials to review SACCO subscriptions, collect subscription balances and purchase SACCO or member SMS credits.
- **SACCO:** sign in with the SACCO code and an authorized staff account to renew platform access, add paid member capacity and purchase SMS credits.
- **Member:** sign in with the SACCO code and member credentials to purchase annual member access or personal SMS credits for yourself or another active member.
- Pesapal checkout opens in a separate browser tab. Return to the portal and select **Refresh** after payment.
- Mobile applications are consumption-only for these digital purchases: they display subscription and wallet status but do not initiate checkout.

## Member Portal

Members can log in with their membership number, phone, or email. Any staff member whose member profile is linked to an active staff account may use the same staff email or phone and completed staff password in the Member app. Linking or activating an active staff account automatically activates the linked membership; suspend the staff account before suspending or deactivating that membership. Access remains tenant-scoped and is unavailable until the staff first-login password change is complete; MFA-protected staff credentials require a separate member password. Seeded demo member accounts are disabled outside the development/demo profile; live members must use credentials issued during onboarding or password reset.

Members can:

- View their own savings, shares, and welfare balances.
- View their mobile dashboard.
- See loan totals and latest notifications.
- Submit mobile loan applications.
- Accept or reject guarantor requests.
- Save offline complaint drafts and sync them later.

Members cannot view another member's account or SACCO records.

### Signed savings withdrawals

1. Have the member sign the withdrawal authorization form. Keep the signed form in the SACCO records.
2. In the Staff app, the Treasurer opens **Transactions → New entry → Withdrawal**, selects the member and payout channel, and enters the amount and signed form reference.
3. On submission, the system checks the withdrawal window and the member's savings after holds and guarantee liabilities. It reserves the amount immediately. Both statements show the pending withdrawal separately from posted movements.
4. The Chairperson opens the pending withdrawal in **Transactions**, checks the form reference, and approves or rejects it. Approval posts the debit and records a cash payout in the cash book for cash withdrawals. Rejection releases the amount. The maker and the member whose savings are being withdrawn cannot approve their own transaction.

For bulk withdrawals, open **Bulk withdrawals** under **New entry**. Use **Export balances PDF** to download the current savings and maximum withdrawal for each member in your branch scope. The signed authorization register must cover every included member at the reviewed amount. Submission reserves the maximum for each eligible member and creates individual withdrawals for the Chairperson to review. If balances have changed, refresh and review the amounts again before submitting.

#### Withdrawal fee ranges

In Staff, the Chairperson can open **Settings → SACCO controls → Withdrawal fees**. For a fee that applies to every withdrawal, add one range and enter the fee. To charge a different fee from a particular payout amount, add a range and enter the amount where it starts. The app shows the From and To payout amounts for each range and calculates the preceding range end automatically. A fee of zero waives the charge on that range. Removing all ranges disables withdrawal fees.

The Treasurer reviews the payout, fee, and total debit before submitting. The fee stays fixed for the pending request. Approval posts the total to member savings and records the fee as separate income in the journal. Rejection releases the full reservation. For a bulk request, the preview and PDF show the maximum affordable payout and fee for each member, together with the total debit.

The bulk withdrawal PDF menu offers **Fund totals**, **By product**, **Selected products**, and **Withdrawal preview**. Fund totals shows each member's savings, shares, welfare, and combined balance. By product shows product totals and member balances. Selected products limits the report to the checked products. Withdrawal preview lists the maximum payout, fee, and total debit.

## Daily cash closing and loan follow-up

In Staff, open **Daily cash closing** from the dashboard. Choose the cash-book date and compare opening cash, receipts, payouts and expected closing cash. The Treasurer enters the actual amount counted and explains any difference. The Chairperson opens the same date and marks the submitted count as reviewed. Export the A4 PDF from either role. The PDF for a submitted count uses the figures captured at submission. If later cash entries change those figures, the report is marked as stale and the Treasurer can submit a fresh count. Previous counts remain in the audit history.

Each loan in Staff **Loans** and Member **My loans** shows the loan amount, outstanding balance, and disbursement date. Loans without a disbursement date show the date they were recorded.

In Staff **Loans**, select **Loan follow-up and receipts**. Filter outstanding loans by overdue, due within seven days or partially paid. Search an exact receipt reference to see its amount, member, channel, status and date before entering a repayment.

The Staff loan list refreshes its first page every 45 seconds while it is visible, and its refresh button reloads the full list from the first page. The Member app refreshes balances every 45 seconds when Home or Loans is visible. Pull-to-refresh reads the latest data on demand.
### Portal sign-in

- Open `/portal/` for Member and SACCO Staff access. The retired site root is unavailable.
- Use **Forgot password?** after selecting your account type to request a reset code and set a new password.
- Use **Register group** to enter the organization details and all four officials: Chairperson, Vice Chairperson, Secretary, and Treasurer. Each official needs a different active Ugandan mobile number; email is optional. The portal checks the organization name before submitting the registration. Temporary-password SMS costs use the proprietor SMS account rather than the new group's wallet.
- Platform administrators sign in at `/AdminPortal/` with their username and password. A verification code is requested when their account requires it.
