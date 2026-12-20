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

## SACCO Product Setup

At SACCO registration, the system provides the fixed **Savings**, **Shares**, and **Welfare** fund
sources together with **Ordinary Savings**, **Ordinary Shares**, **General Welfare**, and exactly one
**General Loan** product. The Chairperson does not add products during first-time setup. After setup,
open **Settings → Fund products** or **Settings → Loan products** to add optional products such as
Development Savings or School Fees Savings when the SACCO needs them.

For a fund product, **Expected contribution amount** is the normal amount members are encouraged or
required by the SACCO's policy to pay for that contribution cycle. It is not a maximum, and the
product does not prevent a member from contributing more. Enter zero when the product has no standard
contribution target.

**Minimum balance** records the amount the SACCO intends members to retain in the product. Enter zero
when the SACCO does not use a retained-balance policy. The current withdrawal engine calculates
availability from posted savings, holds, guarantees, and fees; the product minimum remains catalog
metadata until product-specific withdrawal enforcement is introduced.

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

The Chairperson sets **Share price** in SACCO Settings. A share deposit must be an exact multiple of that price with no remainder. Each paid unit is allocated to one Kampala calendar date, so a member receives at most one share per day. A pending payment reserves its date while it is open. The price agreed when a deposit starts remains attached to that deposit if the Chairperson later changes the price.

Members can open the **Share register** from their dashboard to see the share price and their recorded share count and ledger value. The monthly passbook grid shows dates, references, a tick for each purchased share, separate reversal marks, and opening and carry-forward counts. Earlier share balances remain part of the total value. An audited opening quantity is dated from its recorded effective date at one share per available day, skipping dates already occupied by that member and continuing into following months when required. This dates the existing quantity without creating another purchase or changing the balance. A balance with no recorded quantity is shown as unverified.

In the Member web portal, **Overview** shows Savings, Shares, Welfare, and Loan balance. Open the tabs below those totals to see Savings and Welfare products, the Shares passbook, or individual loans. Choose a **Share product** to limit the passbook and its counts to that product.

The **Daily share calendar** contains every tick; there is no separate opening-share tick strip. It marks a posted share on its purchase date in Kampala time and marks each dated opening share on its allocated date. A hollow circle shows a prepaid share that is scheduled for a future date; it becomes a tick after the share posts on that date. A reversed purchase has a separate mark. Use **Months containing share dates** to move directly between all months used by that member's selected share product.

Under **Settings → Annual deposit split**, the Chairperson can maintain the policy year, share product, whether a share is required when the daily slot is available, and the Savings or Welfare percentages used by policy-driven collection clients. The percentages must total 100%.

In Treasurer **Collections → Split cash deposit**, select the member and enter the amount actually received. The portal displays every configured Savings, Shares, Welfare and Loan product. Inactive products and loan products with no outstanding balance remain visible but cannot receive an amount. Enter the exact amount for every product that should receive funds; the allocated total must equal the cash received before preview is allowed.

The preview validates every allocation against the current SACCO products and member loans. Share allocations must be exact multiples of the share price and are assigned distinct available calendar dates at one share per day. A loan allocation must be at least UGX 500 and cannot exceed the selected loan's outstanding balance; if the entire final balance is below UGX 500, pay that exact balance. Posting creates one automated receipt and commits all product transactions, targeted loan repayments, share dates and cash-book entries together. If any line fails, nothing is posted.

Direct share deposits do not depend on the annual deposit-split policy. In Treasurer **Collections**, choose a Shares product and collect either cash or mobile money. A cash deposit of UGX 35,000 at UGX 5,000 per share funds seven available dates: one share posts immediately when today's slot is available, and the remaining shares are scheduled one per day. The schedule skips dates already occupied by that member and continues across year-end until every paid share is allocated. Cash is recorded when received. A mobile-money share deposit is scheduled only after the provider confirms the exact initiated request, including member, product, amount, provider, unit price, and quantity.

Future funded shares post automatically when their Kampala dates arrive. If the service or scheduler was offline, overdue shares catch up after startup or when the member or staff opens the share register. A closed accounting period or inactive member pauses posting without losing the funded schedule; posting retries when the restriction is cleared.

In the Staff web portal, open **Member audit**, select a member, and choose **Open share register** under Shares. Staff with transaction-view access can review the same monthly register within their assigned SACCO and branch scope.

## Member Management

Use **Members** to register and maintain member records.

In the Chairperson, Secretary, and Treasurer workspaces, every Member register entry includes a **Summary account** showing the
member's total Savings, Shares, Welfare, and outstanding Loan balance. When the member has accepted
a loan guarantee, the same entry identifies the borrower and shows the guaranteed amount, the amount
already demanded from the guarantor through posted loan recovery, and the remaining exposure. A
closed guarantee remains visible when a posted demand exists so the recovery history is not hidden.
The Chairperson and Secretary can review these balances and permitted transaction histories. Normal
collection, withdrawal, reversal, and accounting-post controls remain in the Treasurer workspace. The
Secretary's member-registration and SACCO-dues duties remain available separately.

The Chairperson, Secretary, and Treasurer **Overview** shows the same SACCO-wide cards for total Savings, Shares, Welfare, registered
members, outstanding Loan balance, and the current amount demanded by the platform. The Members card
shows male and female counts. Existing or privacy-withheld records without a captured gender remain in
the total and are identified as **Not specified**; the Secretary can update the optional gender field in
the member record.
These totals and guarantee details are financial information and are omitted for staff roles without
member-finance visibility. The web portal presents this expanded summary in the Chairperson,
Secretary, and Treasurer workspaces.
Branch-scoped staff see `Restricted member` instead of a borrower identity that falls outside their
assigned branches. Large registers stay
server-paginated: use the total/range indicator, membership-number, name, status or joining-date
sorting, 20/50/100-member page sizes, and the numbered page jump to reach a specific section without
loading every member into the browser.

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

In the web portal, **Collections** shows the member name with each member-linked item under **Recent cash entries** and **Recent mobile-money requests**. Cash-book entries that do not belong to a member, such as general expenses or bank transfers, continue to show only their reference and purpose.

Use the **Contributions** transaction filter to review savings, shares, welfare, and custom-fund contributions together. Mobile-money contribution capture remains disabled until provider configuration is completed.

Cash contributions post immediately under the Treasurer's authority. Non-cash transactions that use maker-checker remain `pending_approval` and do not change balances until approved by an authorized checker.

### Collection channels and receipt numbers

In Treasurer **Collections**, choose the channel that matches how the member paid:

- **Receive cash deposit** or **Receive cash loan repayment** only after counting the cash. A voluntary loan repayment must be at least UGX 500 and cannot exceed the demanded outstanding balance; an exact final balance below UGX 500 is allowed. Do not type or invent a receipt number. The backend generates a unique internal receipt in the form `RCT-…` after the cash posting succeeds. New repayment references use the compact form `LR-…`, while split receipts use `SPL-…` and append `-A1`, `-A2`, and so on to identify each allocation.
- **Record bank deposit slip** for a member who paid directly into the SACCO bank account. Select the member and Savings or Welfare product, enter the amount, and copy the deposit-slip or bank transaction reference exactly. This external reference is required, is unique within the SACCO, and remains evidence separate from the internal receipt. A second authorized officer approves the pending transaction before its receipt is issued and the member balance changes.
- **Request mobile money** when the Treasurer starts the payment prompt. Members may also initiate an online payment in the Member app. The provider reference is retained for reconciliation; the SACCO receipt is available after the payment has posted.

Cash share purchases continue through the share-deposit scheduler so every paid share receives a calendar date. Provider-confirmed app share purchases use the same dated scheduler.

## Approvals

Use **Approvals** to review pending financial postings.

- Approve valid postings to update savings, shares, or welfare balances.
- Reject incorrect postings with a clear reason.
- The maker-checker rule prevents a user from approving their own transaction.

## Receipts, Statements, and Reversals

Every posted collection has a stable internal receipt number derived from its immutable transaction reference. Reprinting the same posted transaction returns the same receipt number. Bank deposit-slip references and mobile-money provider references appear as supporting evidence and never replace the internal receipt. Loans are shown with a compact `LN-…` code; the longer database key remains internal so links, audit history, and existing records continue to work.

Member statements show posted movements with running savings, shares, and welfare balances. Portable member reports are generated as formatted A4 PDF files.

If a posted transaction is wrong, create a reversal. A reversal creates a new posted correcting entry and references the original transaction. The original transaction remains in the audit trail.

Authorized officials can reverse all collection paths from **Treasurer > Registers > Transactions**:

- A posted **cash deposit** creates the exact opposite cash-book movement and reverses the member fund balance.
- A posted **cash loan repayment** can be reversed from the transaction register or loan receipt follow-up. The correction restores the outstanding loan balance and any savings collateral or guarantee released when the loan was paid off.
- An approved **bank deposit slip** can be reversed after posting. A still-pending slip should instead be rejected in Approvals.
- A posted **mobile-money** contribution or loan repayment can be reversed in the SACCO ledger. Member payment history then displays `Reversed` and explains that this is an accounting correction.

A reversal requires a clear reason and confirmation. The member sees the original entry marked **Reversed**, the linked **Reversal posted** entry, its reference, and the reason in their statement or loan payment history. For bank and mobile-money payments, this action does not send money back through the bank or provider; process any required external refund separately and reconcile that evidence.

## Loans and Guarantors

Use **Loans** to submit, review, approve, disburse, and repay member loans.

The Staff web portal opens **Loans** as the loan register. Use **Loan status** to switch between
**Active loans** and **Closed loans**. Active rows identify the member and membership number and show
the original loan principal, amount paid, outstanding balance, monthly instalment, next due date,
status and arrears. Closed rows show fully repaid (`Paid`) accounts and the date each account closed.
Open **Details** for total payable, interest, charges, term, instalment progress, disbursement date,
purpose and channel. Use member/product search, sorting, 20/50/100-loan page sizes and the page
controls for a large portfolio. The selected status, search and sorting remain together while paging.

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

For bulk withdrawals, open **Bulk withdrawals** under **New entry**. Review the member table and summary totals, then use **Save PDF** or **Download Excel** to export the balances in your branch scope. The PDF opens a print view where you select **Save as PDF**. The Excel file keeps monetary values as numbers and includes report filters. The signed authorization register must cover every included member at the reviewed amount. Submission reserves the maximum for each eligible member and creates individual withdrawals for the Chairperson to review. If balances have changed, refresh and review the amounts again before submitting.

#### Withdrawal fee ranges

In Staff, the Chairperson can open **Settings → SACCO controls → Withdrawal fees**. For a fee that applies to every withdrawal, add one range and enter the fee. To charge a different fee from a particular payout amount, add a range and enter the amount where it starts. The app shows the From and To payout amounts for each range and calculates the preceding range end automatically. A fee of zero waives the charge on that range. Removing all ranges disables withdrawal fees.

The Treasurer reviews the payout, fee, and total debit before submitting. The fee stays fixed for the pending request. Approval posts the total to member savings and records the fee as separate income in the journal. Rejection releases the full reservation. For a bulk request, the preview and PDF show the maximum affordable payout and fee for each member, together with the total debit.

The bulk withdrawal report selector offers **Fund totals**, **By product**, **Selected products**, and **Withdrawal preview**. Fund totals shows each member's savings, shares, welfare, and combined balance. By product shows product totals and member balances. Selected products limits the table, PDF, and Excel file to the chosen products. Withdrawal preview lists savings, maximum payout, fee, and total debit. Every export records the SACCO, balance timestamp, report detail, member counts, and report totals.

## Daily cash closing and loan follow-up

In Staff, open **Daily cash closing** from the dashboard. Choose the cash-book date and compare opening cash, receipts, payouts and expected closing cash. The Treasurer enters the actual amount counted and explains any difference. The Chairperson opens the same date and marks the submitted count as reviewed. Export the A4 PDF from either role. The PDF for a submitted count uses the figures captured at submission. If later cash entries change those figures, the report is marked as stale and the Treasurer can submit a fresh count. Previous counts remain in the audit history.

Each loan in Staff **Loans** and Member **My loans** shows the loan amount, outstanding balance, and disbursement date. Loans without a disbursement date show the date they were recorded.

In Staff **Loans**, select **Loan follow-up and receipts**. Filter outstanding loans by overdue, due within seven days or partially paid. Search an exact receipt reference to see its amount, member, channel, status and date before entering a repayment.

The Staff loan list refreshes its first page every 45 seconds while it is visible, and its refresh button reloads the full list from the first page. The Member app refreshes balances every 45 seconds when Home or Loans is visible. Pull-to-refresh reads the latest data on demand.
### Portal sign-in

- Open `/portal/` for Member and SACCO Staff access. The site home redirects there.
- Use **Forgot password?** after selecting your account type to request a reset code and set a new password.
- Use **Register group** to enter the organization details, the expected total membership (including the four officials), and the Chairperson, Vice Chairperson, Secretary, and Treasurer. Select **Check SACCO name** to see whether the same or a similar name is already registered; the portal also enforces this check on submission. Self-service registration accepts an estimate of 4-250 people and immediately shows the annual planning estimate at UGX 5,000 per person. The SACCO organization is not created as a member: only the four named officials become founding members, beginning with the Chairperson at membership number `0001`. The payable subscription balance follows people actually registered. Each official needs a different active Ugandan mobile number; email is optional. Temporary-password SMS costs use the proprietor SMS account rather than the new group's wallet.
- Public registration creates the four founding officials. Afterward, only the staff account linked to the currently assigned Secretary sees **Register member** and can create or bulk-import another member. An old Secretary or a custom role with a copied permission cannot register members after the official assignment changes.
- Platform administrators sign in at `/AdminPortal/` with their username and password. A verification code is requested when their account requires it.
