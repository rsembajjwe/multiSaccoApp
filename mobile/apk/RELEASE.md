# Android APK Release

Built on 2026-11-26 against `https://globalntereka.com/api/v1`.

| APK | Application ID | Version |
| --- | --- | --- |
| `Tereka.apk` | `com.methaltech.sacco_member_app` | `0.1.15` (`16`) |
| `Staff_Tereka.apk` | `com.methaltech.sacco_staff_app` | `0.1.42` (`43`) |
| `Tereka_Proprietor.apk` | `com.methaltech.tereka.proprietor` | `1.0.39` (`40`) |

Checksums are recorded in `SHA256SUMS.txt`. All three APKs use separate 4096-bit production signing
keys and pass APK Signature Scheme v2 verification; Android debug certificates are rejected by the
release build and publication checks.

The Staff dashboard now presents the fixed Savings, Shares, and Welfare sources from their authoritative member totals, plus Loans taken and outstanding Loan balance. School Fees, Development, and other SACCO-defined choices remain products under their configured source.

This release restricts SACCO fund posting to the Treasurer, temporarily disables direct SACCO mobile-money payments while provider configuration is completed, and adds accessible reporting interfaces for Members, Staff, and the Proprietor.

Staff financial summaries now display member savings by configured fund type. Cash and bank remain transaction channels and accounting audit data, but are no longer shown as separate SACCO balance cards or Staff navigation views.

Secretary messaging now supports all members or selected members, optional simultaneous email delivery to active members with usable email addresses, immediate sending, and a saved list of up to 50 delivery dates and times for the same message.

The Proprietor app can now recover a seeded or legacy SACCO that has no staff. A guarded lifecycle action creates all four member-official records, Staff App accounts, role assignments, and temporary-password invitations atomically before activation.

Secretary reports now load SACCO operational totals through the report permission, and the Staff dashboard exposes a dedicated SMS entry for bulk and scheduled messaging.

Member fund-deposit notices now include the SACCO name, member name, fund, amount, and Cash or Mobile money payment mode. Members choose Email, SMS, or Both in Profile; SMS delivery requires personal credits and charges the exact message segments used.

SACCO bulk SMS authority now belongs exclusively to the Secretary. The Staff app supports all-member or selected-member broadcasts, immediate sending, future scheduling up to 366 days, a next-day noon shortcut, schedule review, and cancellation before dispatch.

Staff reports now export purpose-labelled A4 PDF and Excel workbooks and can be shared on Android and iOS. Accounting imports support CSV and multi-sheet Excel selection with file-size controls; reconciliation accepts validated bank-statement batches. Fixed assets retain immutable lifecycle history with balanced revaluation, impairment, and disposal entries. Member, bank, and organization KYC files are malware-scanned before storage, with production uploads failing closed when scanning is unavailable.

Release hardening now rejects stale APK versions in addition to debug or invalid signatures. CI compiles Android artifacts for all three apps and performs a no-sign Staff iOS release compile. Production readiness includes a live ClamAV application health contributor and pre-live container check. Fixed-asset actions are serialized and idempotent, enforce chronological open-period posting, continue depreciation after valuation changes, and fully derecognize cost, depreciation, impairment, and revaluation reserve on disposal.

The Staff app now completes member onboarding contact capture with next-of-kin and beneficiary allocations capped at 100%. Treasurer financial contributions now support savings, shares, welfare, and custom funds with inline validation, current fund balances, contribution-only ledger filtering, atomic cash-book posting, and copyable receipts.

Staff login now submits directly from the password keyboard's **Done** action, dismisses the keyboard before authentication, validates required credentials before sending, and keeps server failures visible both inline and as a notification.

SACCO organization KYC is now evidence-backed. Staff must upload both the registration certificate and SACCO bylaws; local-authority letters are optional supporting evidence. Proprietors can preview and independently verify or reject each document. Activating mobile-money payments requires both mandatory documents, four active and reachable officials with current member KYC, and a confirmed bank account in the SACCO name backed by bank-issued confirmation evidence. General SACCO activation requires the four assigned officials but does not require completed KYC.

The Staff app now lets a SACCO post its group bank account and upload bank-issued evidence. The account remains pending until the Proprietor confirms or rejects it with an auditable decision. Only a confirmed active bank account whose account name matches the SACCO satisfies group KYC.

The Proprietor app now provides platform-wide SACCO and member KYC oversight. SACCO checks require independently verified registration certificates and bylaws, four group leaders with reachable contacts, and a Proprietor-confirmed bank account in the SACCO name with a bank confirmation document. Member checks require a name, National ID or passport evidence, and at least a telephone number or email address. Pesapal merchant verification remains a separate payment-gateway setting.

Member KYC is now evidence-backed. Staff upload managed identity documents, a separate reviewer verifies each document, and an independent approver records the final member KYC decision. Identity changes reset prior approval, imports cannot bypass review, and document validation rejects unsupported or disguised files.

The Proprietor app now records Pesapal's external merchant-KYC outcome and approval reference. Live Pesapal collections remain disabled until merchant KYC is approved, while sandbox testing remains available. Changing the merchant identity invalidates the prior approval and every KYC decision is audited.

The Proprietor app can now grant a free month or a custom complimentary-access extension to a SACCO or an active member. Every grant requires a reason, is audited by the backend, and does not create a cash or Pesapal payment.

SACCO registration now captures four elected officials: Chairperson, Vice Chairperson, Secretary, and Treasurer. The Staff app reserves ordinary loan final approval for the assigned Chairperson. When the Chairperson is the borrower, the assigned Vice Chairperson becomes the sole final approver, preventing self-approval without transferring authority to general administrators.

Chairpersons can rename fund-source codes while the backend prevents duplicate codes within the same SACCO. The Proprietor and Staff home screens use the refined compact card layouts, with one operation card per row from the Operations section downward.

This release lets authenticated users update their registered email address and telephone number. It also shows the masked registered phone number or email used for password-reset delivery. Proprietor SMS resets use the main platform SMS account, Staff resets use the SACCO SMS account, and Member resets use the member's personal SMS account.

Staff member cards now show total savings, outstanding loan balance, and aggregate loan status. Loan posting keeps Save active while checking the borrower, waits visibly when tapped, and reports incomplete fields instead of appearing unresponsive.

Loan saving now remains successful even when a later guarantor request fails, and the exact failure is displayed inside the form. The form also shows whether guarantor cover is required using total repayment (principal, interest, and charges) against the member's savings.

Staff loan posting is now atomic: loan details, signed-form reference, inclusive cover, and required signed guarantors are validated and saved together. If any item is invalid, no partial loan is created.

Staff borrower and guarantor selection now searches while typing, keeps valid selections visible across legacy status formats, marks unavailable members with a reason, prevents duplicate or self-guarantors, clears stale guarantors when the borrower changes, and ignores late search responses.

Loan borrower and guarantor pickers now load active members only. Every candidate displays savings, outstanding personal loan balance, liabilities from guaranteeing other members, and remaining guarantee capacity before selection.

Staff loan repayment now guides the user with the selected member's open loans, total outstanding amount, principal, total payable, amount paid, installment, due date, and arrears. Loan payment history starts with the application or actual disbursement as appropriate, then lists every repayment chronologically through the current date.

Loan approval validation errors now remain visible inside the approval form instead of appearing behind the modal sheet.

Staff member profiles now show authoritative loan and guarantee exposure, including own outstanding debt, guaranteed liabilities, total exposure, guarantee ceiling, committed cover, remaining capacity, and active guarantee commitments. Inactive members are clearly marked as unavailable for new loan and guarantee workflows.

Loan repayments, cash movements, and expenses now keep validation and posting failures visible inside their forms so staff can correct and retry safely. Loan mutations also refresh member exposure immediately.

Dashboard refresh now reloads operational data, and staff with loan access see an arrears warning with the affected loan count and overdue amount.

Member, Staff, and Proprietor login screens now provide an accessible show/hide password control. Staff first-login password and confirmation fields provide separate visibility controls.

The Staff app now keeps successful authenticated GET responses in encrypted, SACCO-scoped storage for up to 24 hours. When connectivity fails it can show the matching saved response, displays a clear offline notice, never shares cached data across SACCOs, and continues to require a live connection for every posting or update.

The Staff app now checks a public server-managed version policy before login. Unsupported builds are blocked with an upgrade message, while newer optional releases are announced without preventing access. Build 25 remains supported during the rollout; the server minimum can be raised to build 26 after distribution is complete.

Staff financial posting now permits active members only, including transactions that were awaiting approval when a member became inactive or suspended. Annual savings-cycle SACCOs can configure an opening date and withdrawal window, while withdrawals preserve savings committed to loan collateral and guarantees.

Staff SMS now supports all-member or selected-member audiences, personalized account-status messages, future scheduling, schedule cancellation, exact segment charging, and automatic refunds for unsent segments. Every send continues to use the SACCO's own SMS-credit wallet.
