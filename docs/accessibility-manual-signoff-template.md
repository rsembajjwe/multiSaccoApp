# Consolidated Portal Manual Accessibility Sign-off

Complete this record against the release candidate. Do not mark a journey as passed unless every
required action can be understood and completed with the named assistive technology.

## Test Record

| Field | Value |
| --- | --- |
| Release/version |  |
| Environment and URL |  |
| Tester |  |
| Test date (Africa/Kampala) |  |
| Operating system/device |  |
| Browser and version |  |
| Assistive technology and version |  |
| Browser zoom/text scaling |  |

## Required Journeys

Record `Pass`, `Fail`, or `Unavailable`. A failure must reference a finding below.

| Journey | Required observations | Result | Finding/reference |
| --- | --- | --- | --- |
| Login and account type | Account-type controls, SACCO ID, username, password, validation, password recovery, and first-login change are announced in a logical order |  |  |
| Public group registration | Group details and Chairperson, Vice Chairperson, Secretary, and Treasurer fieldsets are announced; duplicate contact errors and success instructions are understandable |  |  |
| Keyboard-only navigation | Focus is always visible; navigation, disclosures, forms, confirmation dialogs, and logout are reachable; no keyboard trap exists |  |  |
| Proprietor platform staff | Platform account name is announced with Edit, Suspend, Inspect sessions, Revoke sessions, Reset MFA, and Send password reset actions |  |  |
| Proprietor platform roles | Protected roles are read-only; custom role creation/editing and permission checkboxes are understandable |  |  |
| SACCO staff access | Staff account name is announced with each management action; invitation, profile, role, MFA, password-reset, and suspension feedback is announced |  |  |
| Session management | User agent, IP address, created time, expiry, selective revoke, revoke-all, success, error, and empty states are announced |  |  |
| Member self-service | Balances, statement, inbox, meetings, support, profile, sessions, guarantees, loans, and payments are reachable and understandable |  |  |
| 200% zoom/reflow | No action or text is clipped or overlapped; horizontal scrolling is not required for ordinary page content |  |  |
| Mobile screen reader | TalkBack or VoiceOver can complete login, navigation, one read-only journey, and one form submission |  |  |
| Reduced motion | With reduced motion enabled, no essential information depends on animation |  |  |

## Announcement Checks

| Event | Expected announcement | Observed announcement | Result |
| --- | --- | --- | --- |
| Validation failure | Error and affected field/context |  |  |
| Loading completion | Updated content or status without disruptive repetition |  |  |
| Profile saved | Named account and successful update |  |  |
| Role saved | Role assignment or definition update |  |  |
| MFA reset | Named account and reset success |  |  |
| Password reset sent | Masked destination only; no reset code |  |  |
| Session revoked | Selected or all-session result and remaining state |  |  |
| API failure and retry | Error text and reachable retry/action controls |  |  |

## Findings

| ID | Severity | WCAG criterion | Journey/control | Reproduction steps | Expected | Actual | Owner | Target/retest date | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |  |  |  |  |

Severity and closure rules are defined in
[`accessibility-audit-readiness.md`](accessibility-audit-readiness.md). Never include passwords,
tokens, reset codes, personal member data, or unmasked private contact details in evidence.

## Testing Limitations

| Unavailable technology/journey | Reason | Compensating test | Owner | Expiry date |
| --- | --- | --- | --- | --- |
|  |  |  |  |  |

## Sign-off

| Decision | Name | Date | Notes |
| --- | --- | --- | --- |
| Accessibility tester |  |  |  |
| Product owner |  |  |  |
| Release owner |  |  |  |

Release decision: `Pass` / `Pass with accepted Medium findings` / `Fail`

Open Critical findings:  
Open High findings:  
Accepted Medium findings with owner and expiry:  
Evidence report path:  
