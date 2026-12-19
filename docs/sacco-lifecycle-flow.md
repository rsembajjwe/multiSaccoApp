# SACCO Lifecycle: From Registration to Members Depositing

This is the end-to-end flow for onboarding a SACCO on Tereka Online and getting to the point where members can save money. It names the actors, the system steps behind each stage, and the control gates that must pass before money can move.

## Actors

- **Platform Super Admin** — Tereka staff. Registers/approves SACCOs, manages subscriptions and platform settings.
- **Chairperson** — the SACCO's tenant administrator. Sets up officials, members, products, staff, and roles.
- **Treasurer** — records and approves money in/out (the "checker" on deposits).
- **Secretary** — member records, governance, welfare.
- **Member** — the saver/borrower. Can self-serve via the member portal.

Every step is tenant-isolated (one SACCO can never see another's data) and every money action uses `BigDecimal`, immutable posted transactions, and maker≠checker approval.

---

## Stage 1 — SACCO Registration

Two entry points create the SACCO tenant:

1. **Platform-created** — Platform Admin fills the "Register SACCO inside platform" form (`POST /api/v1/tenants`).
2. **Self-registration** — the SACCO registers its Chairperson, Vice Chairperson, Secretary, and Treasurer and starts its initial trial.

On creation the system automatically provisions, in one transaction:

- the **tenant** with a generated 4-letter SACCO code (e.g. `GREE`) and status `pending_review`;
- a **Main Branch** (`ensureMainBranch`);
- the protected **Chairperson role** with SACCO tenant-administrator permissions (`ensureAdministratorRole`);
- the **SACCO profile** (legal name, registration no., contacts);
- an **initial subscription** (billing package);
- the fixed **fund sources** — Savings, Shares, Welfare — and default products beneath them;
- for public self-registration, exactly **four founding member records**, one for each named official. The SACCO organization itself is not a member record;
- *(demo/testing only, platform-created SACCOs)* optional synthetic starter members when the explicit development setting is enabled.

## Stage 2 — Subscription & Payment

The SACCO gets a **one-month setup/testing trial** so it can be configured before paying. Billing is member-based (per-member pricing or a fixed tier).

- **Paid** → subscription marked active; the SACCO can operate fully once approved.
- **Unpaid** → trial continues; data entry stops when the trial ends until the subscription is paid.

The Platform Admin also sets the **allowed collection mode** for the SACCO — `NONE`, `MOBILE_MONEY_ONLY`, `BANK_ONLY`, or `BOTH` — which later governs how members are allowed to deposit.

## Stage 3 — Officials (activation gate)

Before the SACCO can be activated, its governance must be in place. The SACCO Admin, from **SACCO officials** on the SACCO detail:

1. ensures the four founding members exist (see Stage 4 — officials are assigned from registered members);
2. assigns exactly one **Chairperson**, one **Vice Chairperson**, one **Secretary**, and one **Treasurer** (one member per office);
3. optionally clicks **Grant staff access** to give each official a staff login with their office role.

**Gate:** public self-registration creates and assigns all four offices atomically. Other activation paths require the configured official assignments before the SACCO can operate.

## Stage 4 — Members

After the four founding officials, only the currently assigned Secretary registers members (`POST /api/v1/members`):

- each gets a unique **membership number** (`<CODE>-0001`, `-0002`, …);
- members enter `pending_verification`; the registering user cannot make the final KYC decision;
- KYC evidence is uploaded as pending, verified by a different user with `members:approve`, and only then can member KYC be approved;
- membership activation is blocked until evidence-backed KYC is verified with a current review date; rejecting or expiring KYC suspends an active membership;
- each member is attached to a **branch** and given a **mandatory membership subscription** (dues);
- credentials for the member portal can be sent by **SMS or email**.

Members can also be **imported in bulk** from a spreadsheet.

## Stage 5 — Activation

With payment sorted and officials assigned, the Platform Admin sets the SACCO status to **active**. Operating access opens: staff can transact and members can deposit. (Expired/unpaid subscriptions drop the SACCO to read-only.)

---

## Stage 6 — Members Depositing

A member can save into **savings, shares, or welfare**. There are two channels, both of which enforce the same access checks and post through the same immutable ledger.

### Access checks (both channels)
Every deposit first passes `memberDepositAccessCheck`:
- the SACCO's **subscription/operating access** must be active (not expired/read-only, within paid member capacity);
- the requested method must be within the SACCO's **allowed collection mode** — otherwise `403 COLLECTION_METHOD_NOT_ALLOWED`.

### A. Cash / bank deposit (staff-recorded)
1. A **Teller/Treasurer** records the deposit against the member and fund.
2. It is created as **pending** and must be approved by a **second officer** (maker≠checker) — the person who records it cannot also approve it.
3. On approval it is **posted**: an immutable `financial_transaction` (amount in `BigDecimal`, unique reference), which updates the member's **savings/shares/welfare balance** and the **per-fund ledger** (`member_fund_balances`), and writes an **audit** entry.

### B. Mobile money deposit (member self-service)
1. The member initiates a deposit from the **member portal** (mobile money). No PIN is ever collected or stored.
2. The provider sends a **callback**; the system verifies the signature and matches it to the SACCO's **collection account** by network during reconciliation.
3. The incoming payment is recorded as **pending treasurer approval** — it does not credit the member until a treasurer confirms it (guards against duplicate/unmatched callbacks).
4. On approval it posts exactly like a cash deposit above: immutable transaction + balance update + per-fund ledger + audit.

### Corrections
Posted transactions are **never edited or deleted**. A mistake is fixed with a **reversal transaction** that points at the original, preserving a full audit trail.

---

## The flow at a glance

```
Register SACCO ──▶ Provision (branch, admin role, funds, subscription)
      │
      ▼
Trial / Payment ──▶ Platform sets allowed collection mode
      │
      ▼
Add ≥3 Members ──▶ Assign Chairperson + Secretary + Treasurer   ◀── activation gate
      │                         (Grant staff access → office logins)
      ▼
Platform sets SACCO = ACTIVE
      │
      ▼
Member deposits (cash via staff, or mobile money self-service)
      │   • access + collection-mode check
      │   • pending → approved (maker ≠ checker / treasurer)
      ▼
Posted: immutable BigDecimal transaction → savings/shares/welfare balance
        + per-fund ledger + audit   (corrections via reversal only)
```

## Key guarantees along the way

SACCO activation now requires four assigned officials with current evidence-backed KYC, a verified registration
certificate, verified SACCO bylaws, and a confirmed bank account in the SACCO name backed by an uploaded bank
confirmation letter or statement. A local-authority letter is optional supporting evidence and cannot replace either
mandatory organization document. Paying a subscription grants billing coverage but does not bypass organization KYC.

- **Tenant isolation** — SACCOs never share members, funds, or transactions.
- **Governance before money** — activation is blocked until the chairperson, vice chairperson, secretary, and treasurer are assigned.
- **Maker ≠ checker** — deposits are recorded by one person and approved by another.
- **Immutable money** — posted transactions are never deleted; only reversed.
- **No stored PINs** — mobile money never collects or stores customer PINs.
- **Auditability** — every registration, approval, deposit, and reversal is recorded in the audit log.

## Current enforced onboarding and subscription flow

1. Create the SACCO and capture its organization details.
2. Capture the Chairperson, Vice Chairperson, Treasurer and Secretary. The system creates linked staff accounts and sends each official a one-time six-digit password by the selected email or SMS route.
3. The Chairperson configures contribution products under Savings, Shares or Welfare, configures loan products, then confirms the catalog in **Settings > SACCO setup > Funds & products**. New SACCOs cannot post financial activity until this confirmation is recorded.
4. The SACCO uses its free trial or the Chairperson pays immediately for member capacity. The Secretary may then add members, and the subscription summary shows subscribed and awaiting-payment totals.
5. The Chairperson can buy coverage for members that were added without paid capacity.
6. After trial or subscription expiry, staff can still sign in and renew, but cannot post transactions or access protected reports. An unsubscribed member is routed to the member subscription payment screen.
7. Organization KYC remains the gate for enabling mobile-money collection; it does not prevent ordinary SACCO activation while mobile money is disabled.
