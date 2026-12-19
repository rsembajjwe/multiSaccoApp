# saccoApp — Corrected Role → Permission Matrix (post-hardening)

**Date:** 2026-08-26
**Supersedes:** the originally pasted role/function matrix, which predates this security pass.
**Applies to:** the SACCO (tenant) roles as seeded for the demo tenant. Real tenants create their own roles via the Users & Roles screen; this is the reference model those should follow.

> **V200 policy:** `Chairperson` is the single protected SACCO tenant-administrator role. The separate `SACCO Administrator` and `SACCO Administrator / Chairperson` role names are retired and cannot be recreated.

> **Current fund-posting policy.** V204 reserves accounting posting (`accounting:post`) for the Treasurer. V226 grants the Secretary `transactions:create` and `transactions:approve` alongside the Treasurer. The fund-posting endpoint checks both the tenant role and the permission.

> **Current loan workflow.** The Chairperson or Treasurer records a signed form after payment. Existing applications can still use appraisal, final approval, and disbursement. See the [signed paper loan workflow](loan-requisition-workflow.md).

> **V214 communication policy:** only the protected tenant `Secretary` role may hold or exercise `notifications:sms-manage`. The Secretary sends immediate or multi-date scheduled SACCO bulk SMS messages to all or selected members and may simultaneously email active members with usable addresses. The Chairperson retains notification configuration and oversight but cannot send these broadcasts.

> **V249 member-intake policy:** public SACCO registration provisions the four founding officials. Every later direct or bulk member registration requires both `members:create` and the live Secretary assignment linked to the signed-in staff account. A stale/custom permission grant is not sufficient.

This reflects the permission catalog **after migrations V109–V112**. Where a role's authority changed in this pass, it is marked **[changed]**.

---

## What changed in this pass (delta)

| Role | Added | Removed |
|------|-------|---------|
| **Chairperson** | Full SACCO tenant administration, including member KYC and staff/role management | Separate `SACCO Administrator` role retired |
| **Treasurer** | `members:view`, `savings-transfer:approve`, `loans:disburse`, `welfare:view`, `member-subscription:view/manage` | `savings-transfer:manage` (dead) |
| **Secretary** | `welfare:view/manage`, `member-subscription:view/manage`, `savings-transfer:approve`, `savings-transfer:view` | — |
| **Accountant** | `welfare:view` | — |
| **Auditor** | `audit:view` | — |
| **Teller / Cashier** | — | — |
| **Loans Officer** | — | — |

New permissions introduced: `audit:view`, `welfare:view`, `welfare:manage`, `member-subscription:view`, `member-subscription:manage`, `loans:disburse`. Removed: `savings-transfer:manage` (was never enforced).

---

## Key design decisions encoded here

- **Loan approval ≠ loan disbursement.** `loans:approve` decides a loan; the new `loans:disburse` releases the funds. Disbursement stays **two-officer dual control** — **Admin + Treasurer** are the two disbursing officers. The **Chairperson keeps loan *approval*** but can no longer disburse.
- **Savings-transfer approval** moved off the Chairperson to the **Treasurer** (the SACCO's choice) **+ Secretary**. The Secretary is the non-maker second signatory required by the two-distinct-approver **high-value** transfer flow (the Treasurer is the transfer *maker* and cannot approve their own transfer).
- **Welfare** is now its own permission. Claim lifecycle (submit/decide) = `welfare:manage` → **Admin + Secretary**. Viewing = `welfare:view` → Admin, Secretary, **Treasurer, Accountant** (so the officers who *disburse* welfare — payment still on `accounting:post` — can see the queue).
- **Audit logs** are now gated by `audit:view` → **Admin + Auditor** (SACCO side).
- **Member Subscriptions** now their own permission → **Admin + Treasurer + Secretary** (previously the Treasurer could see the menu but got no data).
- **Chairperson is the SACCO tenant administrator.** The separate `SACCO Administrator` role is retired. Existing administrator assignments and permissions migrate to `Chairperson`; maker-checker rules still prevent users from approving their own controlled actions.
- **Final loan approval:** the assigned Chairperson is the only official who may give the final decision on an ordinary member loan. When the borrower is the member linked to the Chairperson office, only the assigned Vice Chairperson may decide it. The narrow substitute authority uses `loans:approve-official-conflict` and does not permit the Vice Chairperson to approve ordinary member loans.

---

## Current SACCO role → permissions

### Chairperson  *(protected SACCO tenant administrator)*
`audit:view` · `accounting:post/view` · `approvals:decide/view` · `complaints:manage/view` · `dashboard:view` · `finance-source:manage/view` · `fund-types:manage/view` · `governance:manage/view` · `loans:approve/create/view/`**`disburse`** · `member-subscription:view/manage` · `members:approve/view` · `notifications:manage/view` · `operations:view` · `reports:view` · `roles:create/view` · `sacco-profile:manage` · `savings-transfer:approve/create/view` · `subscriptions:view` · `tenants:manage/view` · `transactions:approve/create/view` · `users:create/view` · `welfare:view/manage`

### Treasurer  *(finance; transfer maker, disbursing officer)*  **[changed]**
`accounting:post/view` · `approvals:view` · `complaints:view` · `dashboard:view` · `finance-source:manage/view` · `fund-types:view` · `loans:disburse` · `member-subscription:view/manage` · `members:view` · `operations:view` · `reports:view` · `savings-transfer:approve/create/view` · `transactions:approve/create/view` · `welfare:view`

### Secretary  *(governance; welfare & member-subs manager, transfer co-approver)*  **[changed]**
`approvals:view` · `complaints:manage/view` · `dashboard:view` · `finance-source:view` · `fund-types:view` · `governance:manage/view` · `member-subscription:view/manage` · `members:approve/create/view` · `notifications:view/sms-manage` · `reports:view` · `savings-transfer:approve/view` · `welfare:view/manage`

### Historical Chairperson profile *(superseded by V200)*
`approvals:decide/view` · `complaints:view` · `dashboard:view` · `finance-source:manage/view` · `fund-types:manage/view` · `governance:view` · `loans:approve/view` · `members:view` · `notifications:view` · `operations:view` · `reports:view` · `sacco-profile:manage` · `subscriptions:view` · `transactions:view`
*Member accounts are read-only. No `members:create`, `members:approve`, `transactions:create`, `transactions:approve`, `accounting:post`, savings-transfer authority, or `loans:disburse`.*

Fund sources and financial products use the same access boundary: the Chairperson manages products with `fund-types:manage`; Secretary, Treasurer, and other granted staff can read them with `fund-types:view`.
The three source codes `savings`, `shares`, and `welfare` are immutable. School Fees, Development, Burial, Education, and similar SACCO offerings are products under one of those sources. Product deposits update both the product allocation and its parent source total.

### Accountant  *(finance postings)*  **[changed]**
`accounting:post/view` · `dashboard:view` · `fund-types:view` · `operations:view` · `reports:view` · `transactions:create/view` · `welfare:view`

### Auditor  *(read-only oversight)*  **[changed]**
`audit:view` · `accounting:view` · `approvals:view` · `dashboard:view` · `loans:view` · `members:view` · `operations:view` · `reports:view` · `transactions:view`

### Teller / Cashier  *(counter capture)*
`dashboard:view` · `members:view` · `transactions:create/view`

### Loans Officer  *(loan intake)*
`approvals:view` · `complaints:view` · `loans:create/view` · `members:view`

---

## Notes for real (non-demo) tenants

- These grants live in `role_permissions`; a tenant's SACCO Administrator assigns them to that tenant's own roles via Users & Roles. The permission **catalog** (the `permissions` table) is shared, so once V109–V112 have run, every tenant can grant the new permissions.
- Dual-control flows (loan disbursement; high-value savings transfers) require **at least two distinct users** holding the relevant permission. A tenant with a single admin user cannot complete them — ensure at least two staff hold `loans:disburse`, and that transfer approvers outnumber the maker.
- Welfare **payment/disbursement** remains on `accounting:post` (a financial posting), deliberately separate from `welfare:manage` (claim lifecycle) for segregation of duties.
