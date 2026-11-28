# Production APK Acceptance — 2026-11-23

## Release Artifacts

| Application | Package | Version | Build | Signing |
| --- | --- | --- | --- | --- |
| Member | `com.methaltech.sacco_member_app` | `0.1.13` | `14` | Production RSA 4096, APK v2 verified |
| Staff | `com.methaltech.sacco_staff_app` | `0.1.31` | `32` | Production RSA 4096, APK v2 verified |
| Proprietor | `com.methaltech.tereka.proprietor` | `1.0.35` | `36` | Production RSA 4096, APK v2 verified |

All three applications target `https://globalntereka.com/api/v1`. SHA-256 checksums are recorded in
`mobile/apk/SHA256SUMS.txt`.

## Automated Verification

- Staff Flutter tests: 50 passed
- Proprietor Flutter tests: 35 passed
- Member Flutter tests: 25 passed
- Existing debug-signed packages removed from the connected test phone
- All production packages installed successfully
- Installed version names and codes matched the release metadata
- All applications launched and remained in the foreground
- No fatal Flutter, Android, TLS, or certificate-verification startup errors
- Production readiness endpoint: `UP`
- Login screens visually reviewed at the device's native resolution
- Proprietor login reported `Connected to Tereka Online`
- Proprietor dashboard figures scale down within narrow metric cards without truncation

## Evidence

- `reports/mobile-acceptance/member-acceptance.png`
- `reports/mobile-acceptance/staff-acceptance.png`
- `reports/mobile-acceptance/proprietor-acceptance.png`
- `reports/mobile-acceptance/proprietor-dashboard-check.png`

## Manual Acceptance Remaining

- Authenticate once with each role using controlled pilot credentials.
- Verify Staff organization-document upload and permission enforcement.
- Verify Proprietor document review, rejection, approval, and SACCO activation.
- Verify Member login, dashboard isolation, password reset, and logout.
- Confirm audit events after each privileged action.

Do not distribute the APKs beyond controlled testing until the production signing directory and its
DPAPI-protected credential inventory have an encrypted offline recovery backup.
