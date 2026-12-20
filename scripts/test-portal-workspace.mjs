import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { chromium } from "playwright";

const browser = await launchPortalBrowser();
const localOrigin = process.env.PORTAL_TEST_ORIGIN;
const origin = localOrigin || "https://portal.test";
const portalFiles = { "/portal/": "index.html", "/AdminPortal/": "index.html", "/portal/portal.css": "portal.css",
  "/portal/portal.js": "portal.js", "/portal/admin-workspace.js": "admin-workspace.js" };

async function launchPortalBrowser() {
  try {
    return await chromium.launch({ executablePath: process.env.PORTAL_CHROME || undefined });
  } catch (error) {
    for (const channel of ["chrome", "msedge"]) {
      try {
        return await chromium.launch({ channel });
      } catch {
        // Try the next installed browser.
      }
    }
    throw error;
  }
}

function relativeLuminance(color) {
  const channels = color.match(/[\d.]+/g).slice(0, 3).map(Number).map((channel) => {
    const value = channel / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
}

async function verifyContrast(locator, minimum, label) {
  const colors = await locator.evaluate((element) => {
    let background = "rgb(255, 255, 255)";
    for (let current = element; current; current = current.parentElement) {
      const candidate = getComputedStyle(current).backgroundColor;
      const channels = candidate.match(/[\d.]+/g)?.map(Number) ?? [];
      if (channels.length === 3 || channels[3] > 0) {
        background = candidate;
        break;
      }
    }
    return { foreground: getComputedStyle(element).color, background };
  });
  const lighter = Math.max(relativeLuminance(colors.foreground), relativeLuminance(colors.background));
  const darker = Math.min(relativeLuminance(colors.foreground), relativeLuminance(colors.background));
  const ratio = (lighter + 0.05) / (darker + 0.05);
  assert.ok(ratio >= minimum, `${label} contrast ${ratio.toFixed(2)}:1 is below ${minimum}:1`);
  return ratio;
}

async function verifyLightWorkspace(page, width) {
  await page.setViewportSize({ width, height: 740 });
  const colors = await page.locator(".workspace").evaluate((workspace) => ({
    canvas: getComputedStyle(workspace).backgroundColor,
    card: getComputedStyle(workspace.querySelector(".content-card")).backgroundColor,
    scheme: getComputedStyle(workspace).colorScheme,
    pageWidth: document.documentElement.scrollWidth,
  }));
  assert.deepEqual(colors, { canvas: "rgb(242, 246, 245)", card: "rgb(255, 255, 255)", scheme: "light", pageWidth: width });
}

try {
  const recovery = await browser.newPage({ viewport: { width: 390, height: 740 } });
  let adminWalletVerified = false;
  let adminCollectionsEnabled = false;
  let bankEvidenceConfirmed = false;
  let certificateVerified = false;
  let adminFullSubscriptionLoads = 0;
  let groupRegistrationRequests = 0;
  let platformPermissions = ["tenants:view", "tenants:manage", "subscriptions:view", "subscriptions:manage", "audit:view", "roles:view", "roles:create", "reports:view", "users:view", "users:create"];
  let platformRoleNames = ["Platform Admin"];
  let assignedPlatformRoleIds = [];
  const platformAccounts = [
    { id: "fixture-platform-target", tenantId: "tenant_platform", fullName: "Support User", email: "support@example.test", status: "active", mfaEnabled: true, activeSessionCount: 2 },
    { id: "fixture-platform-admin", tenantId: "tenant_platform", fullName: "Platform Admin", email: "admin@example.test", status: "active", mfaEnabled: true, activeSessionCount: 1 },
  ];
  const platformRoles = [
    { id: "role-platform-support", tenantId: "tenant_platform", name: "Platform Support", protectedRole: true, permissionIds: ["tenants:view"] },
    { id: "role-platform-reviewer", tenantId: "tenant_platform", name: "Platform Reviewer", protectedRole: false, permissionIds: ["tenants:view"] },
  ];
  let platformTargetSessions = [
    { id: "platform-session-browser", ipAddress: "192.0.2.10", userAgent: "Chrome on Windows", createdAt: "2026-12-10T08:00:00Z", expiresAt: "2026-12-11T08:00:00Z" },
    { id: "platform-session-phone", ipAddress: "192.0.2.11", userAgent: "Chrome on Android", createdAt: "2026-12-09T08:00:00Z", expiresAt: "2026-12-10T18:00:00Z" },
  ];
  let staffSessions = [
    { id: "session-current", deviceLabel: "Chrome on Windows", platform: "web", current: true, createdAt: "2026-12-10T08:00:00Z", expiresAt: "2026-12-11T08:00:00Z" },
    { id: "session-phone", deviceLabel: "Samsung phone", platform: "android", current: false, createdAt: "2026-12-09T08:00:00Z", expiresAt: "2026-12-10T18:00:00Z" },
  ];
  const fleet = Array.from({ length: 43 }, (_, index) => {
    const code = String(index + 1).padStart(3, "0");
    return { saccoName: `SACCO Example ${code}`, saccoCode: `S${code}`, subscription: {
      id: `subscription-${code}`, tenantId: `tenant-${code}`, lifecycleState: "active", amount: 25000,
      paid: 0, invoice: `INV-${code}`, billableMembers: 5, paidMemberCapacity: 0, expiry: "2027-12-31",
    } };
  });
  await recovery.route(`${origin}/**`, async (route) => {
    const { pathname, searchParams } = new URL(route.request().url());
    const file = portalFiles[pathname];
    if (file) return localOrigin ? route.continue() : route.fulfill({ path: `portal/${file}` });
    if (pathname.endsWith("/password-reset/request")) {
      assert.deepEqual(route.request().postDataJSON(), { saccoCode: "TEST", identifier: "TEST-001", channel: "email" });
      return route.fulfill({ json: { data: {} } });
    }
    if (pathname.endsWith("/password-reset/confirm")) {
      assert.equal(route.request().postDataJSON().token, "fixture-code");
      return route.fulfill({ json: { data: { reset: true } } });
    }
    if (pathname.endsWith("/group-registrations/name-availability")) {
      groupRegistrationRequests += 1;
      const name = searchParams.get("name");
      assert.ok(["Existing Community SACCO", "Fixture Community Group"].includes(name));
      return route.fulfill({ json: { data: { available: name === "Fixture Community Group" } } });
    }
    if (pathname.endsWith("/group-registrations")) {
      groupRegistrationRequests += 1;
      const data = route.request().postDataJSON();
      assert.equal(data.expectedMemberCount, 40);
      assert.equal(data.viceChairPerson.fullName, "Test Vice Chairperson");
      assert.equal(data.treasurer.phone, "0772000004");
      return route.fulfill({ status: 201, json: { data: {
        organizationCode: "FCT", expectedMemberCount: 40,
        annualMemberPrice: 5000, estimatedAnnualSubscription: 200000,
      } } });
    }
    if (pathname.endsWith("/auth/first-login-password")) {
      assert.deepEqual(route.request().postDataJSON(), {
        saccoCode: "TEST", username: "new.official@example.test",
        temporaryPassword: "Temporary123!", newPassword: "Permanent123!",
      });
      return route.fulfill({ json: { data: { reset: true } } });
    }
    if (pathname.endsWith("/auth/login")) {
      const login = route.request().postDataJSON();
      assert.equal(login.platform, "web");
      assert.match(login.deviceLabel, /^Chrome on (Windows|macOS|Linux|Android|iOS|device)$/);
      if (login.saccoCode === "TEST") {
        return route.fulfill({ json: { data: { passwordChangeRequired: true, verificationChannel: "email" } } });
      }
      assert.equal(login.saccoCode, "PLATFORM");
      return route.fulfill({ json: { data: { mfaRequired: true, challengeId: "fixture-challenge" } } });
    }
    if (pathname.endsWith("/auth/me")) return route.fulfill({ json: { data: {
      user: { id: "fixture-platform-admin", tenantId: "tenant_platform", fullName: "Platform Admin" },
      permissionIds: platformPermissions,
      roleNames: platformRoleNames,
    } } });
    if (pathname.endsWith("/auth/security-summary")) return route.fulfill({ json: { data: {
      mfaEnabled: true, activeSessionCount: staffSessions.length, activeSessions: staffSessions,
    } } });
    if (pathname.endsWith("/auth/sessions/session-phone") && route.request().method() === "DELETE") {
      staffSessions = staffSessions.filter((session) => session.id !== "session-phone");
      return route.fulfill({ json: { data: { revokedCount: 1 } } });
    }
    if (pathname.endsWith("/subscriptions/fleet/summary")) {
      return route.fulfill({ json: { data: { accounts: 43, operating: 43, balanceDue: 1075000, billableMembers: 215 } } });
    }
    if (pathname.endsWith("/subscriptions/fleet")) {
      const term = searchParams.get("search").toLowerCase();
      const number = Number(searchParams.get("page"));
      const size = Number(searchParams.get("size"));
      const matches = (searchParams.get("renewal") === "expiring" ? fleet.slice(0, 1) : fleet)
        .filter((entry) => [entry.saccoName, entry.saccoCode, entry.subscription.invoice]
        .some((value) => value.toLowerCase().includes(term)));
      return route.fulfill({ json: {
        data: matches.slice(number * size, (number + 1) * size),
        page: { number, size, totalElements: matches.length, totalPages: Math.ceil(matches.length / size) },
      } });
    }
    if (pathname.endsWith("/subscriptions/subscription-001/payments")) {
      assert.deepEqual(route.request().postDataJSON(), { channel: "cash", amount: "5000", externalReference: "SUB-CASH-20" });
      return route.fulfill({ json: { data: { payment: { externalReference: "SUB-CASH-20" } } } });
    }
    if (pathname.endsWith("/subscriptions/subscription-043/pesapal-checkout")) {
      assert.equal(route.request().postDataJSON().phone, "+256700123456");
      return route.fulfill({ status: 409, json: { error: { message: "Fixture checkout captured" } } });
    }
    if (pathname.endsWith("/subscriptions")) {
      if (searchParams.get("tenantId") === "fixture") return route.fulfill({ json: { data: [fleet[0].subscription] } });
      adminFullSubscriptionLoads += 1;
      return route.fulfill({ json: { data: [] } });
    }
    if (pathname.endsWith("/tenants/fleet")) {
      const rows = [{ id: "fixture", name: "Example SACCO", saccoCode: "EX", status: "active", subscriptionStatus: "active" },
        { id: "no-sub", name: "Unassigned SACCO", saccoCode: "UN", status: "active", subscriptionStatus: "unassigned" }]
        .filter((row) => row.name.toLowerCase().includes((searchParams.get("search") || "").toLowerCase()));
      return route.fulfill({ json: { data: rows, page: { number: 0, size: 20, totalElements: rows.length, totalPages: rows.length ? 1 : 0 } } });
    }
    if (pathname.includes("/tenants/membership-metrics")) return route.fulfill({ json: { data: {
      totalGroups: 2, totalMembers: 15, activeMembers: 13, inactiveMembers: 2,
      saccoSmsCredits: 100, memberSmsCredits: 20, totalSmsCredits: 120, subscriptionExpiry: "2027-12-31",
    } } });
    if (pathname.endsWith("/tenants/fixture")) return route.fulfill({ json: { data: {
      name: "Example SACCO", abbreviation: "EX", registrationNo: "TEST-123", district: "Hoima", status: "active",
    } } });
    if (pathname.endsWith("/tenants/fixture/profile")) return route.fulfill({ json: { data: { legalName: "Example SACCO" } } });
    if (pathname.endsWith("/tenants/fixture/officials")) return route.fulfill({ json: { data: [
      { office: "chairperson", fullName: "Fixture Chairperson", staffAccessGranted: true },
    ] } });
    if (pathname.endsWith("/financial-products/confirm-setup")) return route.fulfill({ json: {
      data: { confirmed: false, missingSteps: ["loan-charge"] },
    } });
    if (pathname.endsWith("/tenant-kyc-documents/readiness")) return route.fulfill({ json: {
      data: { ready: false, missingRequirements: ["Verified registration certificate"] },
    } });
    if (pathname.endsWith("/tenant-kyc-documents/certificate-fixture/verification")) {
      assert.equal(searchParams.get("tenantId"), "fixture");
      assert.deepEqual(route.request().postDataJSON(), { status: "verified", reason: "" });
      certificateVerified = true;
      return route.fulfill({ json: { data: { id: "certificate-fixture", documentType: "registration_certificate",
        verificationStatus: "verified", reviewedAt: "2026-12-09T09:30:00Z" } } });
    }
    if (pathname.endsWith("/tenant-kyc-documents")) return route.fulfill({ json: { data: [{
      id: "certificate-fixture", documentType: "registration_certificate", originalName: "Fixture certificate.pdf",
      verificationStatus: certificateVerified ? "verified" : "pending_review", submittedByUserId: "fixture-submitter",
      reviewedAt: certificateVerified ? "2026-12-09T09:30:00Z" : null,
    }] } });
    if (pathname.endsWith("/sacco-payment-accounts/bank-fixture/verification")) {
      assert.equal(searchParams.get("tenantId"), "fixture");
      assert.equal(route.request().postDataJSON().status, "confirmed");
      bankEvidenceConfirmed = true;
      return route.fulfill({ json: { data: {} } });
    }
    if (pathname.endsWith("/sacco-payment-accounts")) return route.fulfill({ json: { data: [{
      id: "bank-fixture", channel: "bank", bankName: "Fixture Bank", accountName: "Example SACCO",
      bankDocumentPresent: true, verificationStatus: bankEvidenceConfirmed ? "confirmed" : "pending_review",
    }] } });
    if (pathname.endsWith("/subscriptions/fleet/fixture/payments")) {
      const matches = "receipt-42".includes((searchParams.get("search") || "").toLowerCase());
      return route.fulfill({ json: {
        data: matches ? [{ externalReference: "RECEIPT-42", amount: 5000, channel: "cash" }] : [],
        page: { number: 0, size: 20, totalElements: matches ? 1 : 0, totalPages: matches ? 1 : 0 },
      } });
    }
    if (pathname.endsWith("/subscriptions/fleet/fixture/orders")) return route.fulfill({ json: {
      data: [{ id: "order-test", merchantReference: "PESAPAL-001", status: "pending", trackingId: "TRACK-01", amount: 5000 }],
      page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
    } });
    if (pathname.endsWith("/pesapal-orders/order-test")) return route.fulfill({ json: { data: { status: "pending" } } });
    if (pathname.endsWith("/platform-reports/sacco-deposit-channels")) {
      const drillDown = searchParams.get("tenantId") === "fixture";
      const filtered = searchParams.get("product") === "savings:dev:development";
      const products = [{ key: "savings:dev:development", fundName: "Savings", productCode: "DEV", productName: "Development" }];
      const saccos = [{ tenantId: "fixture", tenantName: "SACCO Example", saccoCode: "HOIM",
        cashCount: filtered ? 1 : 2, cashAmount: filtered ? 300000 : 950000, mobileCount: 1, mobileAmount: 5000 }];
      const deposits = drillDown ? [{ fundName: "Savings", productName: "Development", channel: "mobile_money",
        reference: "HOIM-DEP-1", providerReference: "MM-001", amount: 5000, postedAt: "2026-12-09T08:00:00Z" }] : [];
      return route.fulfill({ json: { data: { products, saccos, deposits, page: 0, size: 20, totalRows: 1 } } });
    }
    if (pathname.endsWith("/platform-billing/payment-methods")) {
      const attempts = searchParams.get("attempts") === "true";
      return route.fulfill({ json: { data: {
        totals: [
          { method: "cash", status: "posted", collected: true, transactions: 1, amount: 5000 },
          { method: "mobile_money", status: "pending", collected: false, transactions: 1, amount: 5000 },
        ],
        rows: [{
          saccoName: "SACCO Example", saccoCode: "HOIM", product: "sacco_subscription",
          method: attempts ? "mobile_money" : "cash", amount: 5000, status: attempts ? "pending" : "posted",
          reference: attempts ? "PAYMENT-PENDING-1" : "CASH-RECEIPT-1",
          occurredAt: "2026-12-09T08:00:00Z",
        }],
        page: 0, size: 20, totalRows: 1,
      } } });
    }
    if (pathname.endsWith("/platform-billing/sms-inventory")) return route.fulfill({ json: { data: {
      provider: "Fixture SMS", providerStatus: "ready", providerBalance: 1000, providerUnitCost: 50, saccoSellingRate: 80,
      lowStockThreshold: 10, alertMessage: "Provider stock is low.",
    } } });
    if (pathname.endsWith("/platform-billing/sms-wallet-sales")) return route.fulfill({ json: { data: [
      { reference: "SMS-30", wallet: "member", quantity: 30, amount: 2400 },
    ] } });
    if (pathname.endsWith("/platform-billing/sms-wallets/fixture/cash-payments")) {
      assert.deepEqual(route.request().postDataJSON(), { smsCount: 20, reference: "CASH-SMS-20" });
      return route.fulfill({ json: { data: { credited: 20 } } });
    }
    if (pathname.endsWith("/audit-events")) return route.fulfill({ json: {
      data: [{ action: "Verified wallet evidence", actorName: "Fixture Admin", tenantId: "fixture" }],
      page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
    } });
    if (pathname.endsWith("/platform-security-policy")) return route.fulfill({ json: { data: { minimumPasswordLength: 12 } } });
    if (pathname.endsWith("/users/platform-accounts")) return route.fulfill({ json: { data: platformAccounts } });
    if (pathname.endsWith("/users/fixture-platform-target/mfa")) {
      assert.equal(route.request().method(), "PATCH");
      assert.deepEqual(route.request().postDataJSON(), { enabled: false });
      platformAccounts[0].mfaEnabled = false;
      return route.fulfill({ json: { data: platformAccounts[0] } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/password-reset")) {
      assert.equal(route.request().method(), "POST");
      return route.fulfill({ json: { data: {
        userId: "fixture-platform-target", resetRequestId: "reset-platform", resetToken: null,
        deliveryChannel: "email", destination: "s***@example.test",
      } } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/status")) {
      assert.equal(route.request().method(), "PATCH");
      assert.deepEqual(route.request().postDataJSON(), { status: "suspended" });
      platformAccounts[0].status = "suspended";
      return route.fulfill({ json: { data: platformAccounts[0] } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/sessions/platform-session-phone/revoke")) {
      assert.equal(route.request().method(), "POST");
      platformTargetSessions = platformTargetSessions.filter((session) => session.id !== "platform-session-phone");
      return route.fulfill({ json: { data: { userId: "fixture-platform-target", revokedSessions: 1 } } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/sessions") && route.request().method() === "GET") {
      return route.fulfill({ json: { data: platformTargetSessions } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/sessions/revoke")) {
      assert.equal(route.request().method(), "POST");
      const revokedSessions = platformTargetSessions.length;
      platformTargetSessions = [];
      platformAccounts[0].activeSessionCount = 0;
      return route.fulfill({ json: { data: { userId: "fixture-platform-target", revokedSessions } } });
    }
    if (pathname.endsWith("/users/fixture-platform-target") && route.request().method() === "PUT") {
      const body = route.request().postDataJSON();
      assert.deepEqual(body, {
        fullName: "Support Specialist", email: "specialist@example.test", phone: "0772000066",
      });
      assert.equal("tenantId" in body, false);
      Object.assign(platformAccounts[0], body);
      return route.fulfill({ json: { data: platformAccounts[0] } });
    }
    if (pathname.endsWith("/users") && route.request().method() === "POST") {
      const body = route.request().postDataJSON();
      assert.deepEqual(body, {
        tenantId: "tenant_platform", fullName: "Platform Operator", email: "operator@example.test",
        phone: "0772000077", deliveryChannel: "email",
      });
      const created = { id: "fixture-platform-created", status: "active", mfaEnabled: false, activeSessionCount: 0, ...body };
      platformAccounts.push(created);
      return route.fulfill({ status: 201, json: { data: created } });
    }
    if (pathname.endsWith("/users/fixture-platform-target/roles")) {
      if (route.request().method() === "PUT") {
        assert.deepEqual(route.request().postDataJSON(), { roleIds: ["role-platform-support"] });
        assignedPlatformRoleIds = ["role-platform-support"];
      }
      return route.fulfill({ json: { data: {
        userId: "fixture-platform-target", tenantId: "tenant_platform", roleIds: assignedPlatformRoleIds,
      } } });
    }
    if (pathname.endsWith("/permissions")) return route.fulfill({ json: { data: [
      { id: "tenants:view", module: "Tenants", action: "view", description: "View SACCO directory" },
      { id: "reports:view", module: "Reports", action: "view", description: "View platform reports" },
    ] } });
    if (pathname.endsWith("/roles/role-platform-reviewer")) {
      assert.equal(route.request().method(), "PATCH");
      assert.deepEqual(route.request().postDataJSON(), { name: "Compliance Reviewer", permissionIds: ["reports:view"] });
      Object.assign(platformRoles[1], route.request().postDataJSON());
      return route.fulfill({ json: { data: platformRoles[1] } });
    }
    if (pathname.endsWith("/roles")) {
      if (route.request().method() === "POST") {
        const body = route.request().postDataJSON();
        assert.deepEqual(body, { tenantId: "tenant_platform", name: "Platform Analyst", permissionIds: ["reports:view"] });
        const created = { id: "role-platform-analyst", protectedRole: false, ...body };
        platformRoles.push(created);
        return route.fulfill({ status: 201, json: { data: created } });
      }
      return route.fulfill({ json: { data: platformRoles } });
    }
    if (pathname.includes("/tenants/fixture/relworx")) {
      if (pathname.endsWith("/verify")) adminWalletVerified = true;
      if (pathname.endsWith("/activation")) adminCollectionsEnabled = route.request().postDataJSON().enabled;
      if (pathname.endsWith("/relworx") && route.request().method() === "PUT") {
        assert.deepEqual(route.request().postDataJSON(), { accountNumber: "TEST-ACCOUNT", apiKey: "fixture-api" });
      }
      return route.fulfill({ json: { data: { accountNumber: "TEST-ACCOUNT",
        apiKeyStored: true, webhookKeyStored: true, apiVerified: adminWalletVerified,
        webhookVerified: true, enabled: adminCollectionsEnabled } } });
    }
    return route.fulfill({ status: 404 });
  });
  await recovery.goto(`${origin}/portal/`);
  await recovery.getByLabel("SACCO ID").fill("TEST");
  await recovery.getByLabel("Email, phone or username").fill("new.official@example.test");
  await recovery.getByLabel("Password", { exact: true }).fill("Temporary123!");
  await recovery.getByRole("button", { name: "Sign in", exact: true }).click();
  const firstLoginDialog = recovery.locator("#accountDialog");
  await firstLoginDialog.getByRole("heading", { name: "Choose a permanent password" }).waitFor();
  await firstLoginDialog.getByLabel("New password", { exact: true }).fill("Permanent123!");
  await firstLoginDialog.getByLabel("Confirm new password").fill("Permanent123!");
  await firstLoginDialog.getByRole("button", { name: "Change password" }).click();
  await recovery.getByText("Password changed. Sign in with your new password.").waitFor();
  await recovery.getByRole("button", { name: "Member", exact: true }).click();
  await recovery.getByRole("button", { name: "Forgot password?" }).click();
  const dialog = recovery.locator("#accountDialog");
  await dialog.getByLabel("SACCO ID").fill("TEST");
  await dialog.getByLabel("Member username").fill("TEST-001");
  await dialog.getByRole("button", { name: "Send reset code" }).click();
  await dialog.getByLabel("Reset code", { exact: true }).fill("fixture-code");
  await dialog.getByLabel("New password", { exact: true }).fill("Fixture12345!");
  await dialog.getByLabel("Confirm new password").fill("Fixture12345!");
  await dialog.getByRole("button", { name: "Reset password" }).click();
  await recovery.getByText("Password reset. Sign in with your new password.").waitFor();
  await recovery.getByRole("button", { name: "Register group" }).click();
  await dialog.getByLabel("SACCO / group name").fill("Fixture Community Group");
  await dialog.getByLabel("Address").fill("Fixture Town");
  await dialog.getByLabel("Expected total members").fill("40");
  await dialog.getByText(/40 expected members.*UGX.*200,000.*estimated per year/).waitFor();
  await dialog.getByText("Each registered person costs UGX 5,000 per year.", { exact: false }).waitFor();
  await dialog.getByText("Temporary-password SMS costs are covered by the proprietor SMS account.").waitFor();
  const registrationOfficials = ["Chairperson", "Vice Chairperson", "Secretary", "Treasurer"];
  for (const [index, role] of registrationOfficials.entries()) {
    const official = dialog.getByRole("group", { name: role, exact: true });
    await official.getByLabel("Full name").fill(`Test ${role}`);
    await official.getByLabel("Active telephone").fill(`077200000${index + 1}`);
  }
  const chairperson = dialog.getByRole("group", { name: "Chairperson", exact: true });
  await chairperson.getByLabel("Active telephone").fill("12345");
  await dialog.getByRole("button", { name: "Register group" }).click();
  await dialog.getByText("Enter an active Ugandan mobile number for the Chairperson, such as 0772123456.").waitFor();
  assert.equal(groupRegistrationRequests, 0);
  await chairperson.getByLabel("Active telephone").fill("0772000001");
  const viceChairperson = dialog.getByRole("group", { name: "Vice Chairperson", exact: true });
  await viceChairperson.getByLabel("Active telephone").fill("+256 772 000 001");
  await dialog.getByRole("button", { name: "Register group" }).click();
  await dialog.getByText("Each group official must have a different telephone number.").waitFor();
  assert.equal(groupRegistrationRequests, 0);
  await viceChairperson.getByLabel("Active telephone").fill("0772000002");
  await chairperson.getByLabel("Email (optional)").fill("official@example.test");
  await viceChairperson.getByLabel("Email (optional)").fill("OFFICIAL@example.test");
  await dialog.getByRole("button", { name: "Register group" }).click();
  await dialog.getByText("Each group official must have a different email address.").waitFor();
  assert.equal(groupRegistrationRequests, 0);
  await viceChairperson.getByLabel("Email (optional)").fill("vice@example.test");
  await dialog.getByLabel("SACCO / group name").fill("Existing Community SACCO");
  await dialog.getByRole("button", { name: "Check SACCO name" }).click();
  await dialog.getByText("A SACCO with the same or a similar name already exists.", { exact: true }).waitFor();
  assert.equal(groupRegistrationRequests, 1);
  await dialog.getByLabel("SACCO / group name").fill("Fixture Community Group");
  await dialog.getByRole("button", { name: "Check SACCO name" }).click();
  await dialog.getByText("This SACCO name is available.", { exact: true }).waitFor();
  assert.equal(groupRegistrationRequests, 2);
  await dialog.getByRole("button", { name: "Register group" }).click();
  await dialog.getByRole("heading", { name: "Group registered" }).waitFor();
  await dialog.getByText("FCT", { exact: true }).waitFor();
  await dialog.getByText(/Planning estimate:.*40 people.*UGX 5,000.*UGX.*200,000 per year/).waitFor();
  await dialog.getByText("Each official should check their active telephone for a temporary password. Email is an optional additional contact.").waitFor();
  await dialog.getByRole("button", { name: "Continue to sign in" }).click();
  await recovery.getByText("Group registered. SACCO ID: FCT.").waitFor();
  assert.equal(await recovery.getByLabel("SACCO ID").inputValue(), "FCT");
  assert.equal(groupRegistrationRequests, 3);
  await recovery.goto(`${origin}/AdminPortal/`);
  await recovery.getByRole("heading", { name: "Platform admin sign in" }).waitFor();
  assert.deepEqual(await recovery.locator("#loginForm input:visible").evaluateAll((fields) => fields.map((field) => field.name)), ["identifier", "password"]);
  await recovery.getByLabel("Username", { exact: true }).fill("fixture-admin");
  await recovery.getByLabel("Password", { exact: true }).fill("Fixture12345!");
  await recovery.getByRole("button", { name: "Sign in", exact: true }).click();
  await recovery.getByRole("heading", { name: "Verification code" }).waitFor();
  await recovery.evaluate(() => {
    sessionStorage.setItem("tereka-portal-token", "fixture-admin-session");
    sessionStorage.setItem("tereka-portal-kind", "staff");
  });
  await recovery.reload();
  await recovery.getByRole("heading", { name: "SACCO subscription fleet" }).waitFor();
  await recovery.getByRole("button", { name: "Active sessions", exact: true }).click();
  await recovery.getByRole("heading", { name: "Signed-in devices" }).waitFor();
  await recovery.getByText("Chrome on Windows").waitFor();
  await recovery.getByText("Samsung phone").waitFor();
  recovery.once("dialog", (confirmation) => confirmation.accept());
  await recovery.locator("#workspaceContent").getByRole("button", { name: "Sign out", exact: true }).click();
  await recovery.getByText("Samsung phone").waitFor({ state: "detached" });
  await recovery.getByRole("button", { name: "Overview", exact: true }).click();
  await recovery.getByRole("heading", { name: "SACCO subscription fleet" }).waitFor();
  await recovery.getByText("1–20 of 43 SACCOs · Page 1 of 3", { exact: true }).waitFor();
  await recovery.getByRole("button", { name: "Next", exact: true }).click();
  await recovery.getByText("21–40 of 43 SACCOs · Page 2 of 3", { exact: true }).waitFor();
  await recovery.getByRole("button", { name: "Subscriptions", exact: true }).click();
  const fleetSearch = recovery.getByRole("searchbox", { name: "Search SACCO subscriptions" });
  await fleetSearch.fill("INV-043");
  await recovery.getByText("1–1 of 1 SACCOs · Page 1 of 1", { exact: true }).waitFor();
  await recovery.locator(".fleet-record summary").click();
  await recovery.getByRole("button", { name: "Pay subscription for SACCO Example 043" }).click();
  await recovery.getByLabel("Payer mobile number").fill("0700 123456");
  await recovery.getByRole("button", { name: "Continue to Pesapal" }).click();
  await recovery.getByText("Fixture checkout captured").waitFor();
  await recovery.locator("#purchaseDialog").getByRole("button", { name: "Cancel", exact: true }).click();
  await fleetSearch.fill("missing example");
  await recovery.getByText("No SACCO subscriptions match your search.").waitFor();
  await fleetSearch.fill("");
  await recovery.getByLabel("Rows per page").selectOption("50");
  await recovery.getByText("1–43 of 43 SACCOs · Page 1 of 1", { exact: true }).waitFor();
  await verifyLightWorkspace(recovery, 390);
  await verifyLightWorkspace(recovery, 1280);
  assert.equal(await recovery.locator(".fleet-mobile").isVisible(), true);
  assert.equal(await recovery.getByRole("table", { name: "SACCO subscriptions" }).count(), 0);
  await verifyLightWorkspace(recovery, 1600);
  assert.equal(await recovery.getByRole("table", { name: "SACCO subscriptions" }).isVisible(), true);
  await recovery.getByLabel("Renewal status").selectOption("expiring");
  await recovery.getByText("1–1 of 1 SACCOs · Page 1 of 1", { exact: true }).waitFor();
  await recovery.setViewportSize({ width: 390, height: 740 });
  await recovery.getByRole("button", { name: "Payment methods", exact: true }).click();
  await recovery.getByText("CASH-RECEIPT-1", { exact: true }).waitFor();
  await recovery.getByText("1 payment · 100% of amount collected", { exact: true }).waitFor();
  await recovery.getByLabel("Records").selectOption("true");
  await recovery.getByRole("button", { name: "Apply filters", exact: true }).click();
  await recovery.getByText("PAYMENT-PENDING-1", { exact: true }).waitFor();
  assert.equal(await recovery.getByText("CASH-RECEIPT-1", { exact: true }).count(), 0);
  await verifyLightWorkspace(recovery, 320);
  await verifyLightWorkspace(recovery, 390);
  await recovery.getByRole("button", { name: "SACCO deposit channels", exact: true }).click();
  await recovery.getByText(/950,000.*2 deposits/).first().waitFor();
  await recovery.getByLabel("Fund product").selectOption("savings:dev:development");
  await recovery.getByRole("button", { name: "Apply filters", exact: true }).click();
  await recovery.getByText(/300,000.*1 deposit/).first().waitFor();
  await recovery.getByRole("button", { name: "View deposits for SACCO Example" }).click();
  await recovery.getByText("HOIM-DEP-1", { exact: true }).waitFor();
  await recovery.getByText("MM-001", { exact: true }).waitFor();
  await verifyLightWorkspace(recovery, 320);
  await verifyLightWorkspace(recovery, 390);
  await recovery.getByRole("button", { name: "Back to all SACCOs" }).click();
  await recovery.getByText(/300,000.*1 deposit/).first().waitFor();
  await recovery.getByRole("button", { name: "SACCOs", exact: true }).click();
  await recovery.getByText("Unassigned SACCO", { exact: true }).waitFor();
  const saccoSearch = recovery.getByRole("searchbox", { name: "Search SACCOs" });
  await saccoSearch.fill("Example");
  await saccoSearch.press("Enter");
  await recovery.getByRole("button", { name: "Open SACCO", exact: true }).click();
  await recovery.getByText("Fixture Chairperson", { exact: true }).waitFor();
  await recovery.getByRole("button", { name: "Setup and KYC" }).click();
  await recovery.getByText("Verified registration certificate").waitFor();
  await recovery.getByText("Set the loan administration charge").waitFor();
  await recovery.locator("[data-review] select").selectOption("verified");
  await recovery.getByRole("button", { name: "Record decision", exact: true }).click();
  await recovery.getByText(/Registration Certificate verified on/).waitFor();
  await recovery.getByRole("button", { name: "Record bank decision" }).click();
  await recovery.locator("[data-bank-evidence]").getByText("Confirmed", { exact: true }).waitFor();
  await recovery.getByRole("button", { name: "Billing and payments" }).click();
  await recovery.getByText("RECEIPT-42", { exact: true }).waitFor();
  await recovery.getByText("Record subscription cash receipt", { exact: true }).click();
  await recovery.getByLabel("Amount received (UGX)").fill("5000");
  await recovery.getByLabel("Receipt reference", { exact: true }).fill("SUB-CASH-20");
  recovery.once("dialog", (event) => event.accept());
  await recovery.getByRole("button", { name: "Record subscription receipt" }).click();
  await recovery.getByText("Cash receipt SUB-CASH-20 recorded.").waitFor();
  await recovery.getByRole("button", { name: "Check Pesapal status" }).click();
  await recovery.getByText("Pesapal status: Pending.").waitFor();
  await recovery.getByRole("button", { name: "SMS wallets" }).click();
  await recovery.getByText("SMS-30", { exact: true }).waitFor();
  await recovery.getByLabel("SMS credits received in cash").fill("20");
  await recovery.getByLabel("Receipt reference", { exact: true }).fill("CASH-SMS-20");
  recovery.once("dialog", (event) => event.accept());
  await recovery.getByRole("button", { name: "Record cash receipt" }).click();
  await recovery.getByText("Cash receipt recorded and credits applied.").waitFor();
  assert.equal(await recovery.evaluate(() => document.documentElement.scrollWidth), 390);
  await recovery.getByRole("button", { name: "Security and audit" }).click();
  await recovery.getByText("Verified wallet evidence").waitFor();
  await recovery.getByText("Platform Support", { exact: true }).waitFor();
  const reviewerRole = recovery.locator("[data-platform-role]").filter({ hasText: "Platform Reviewer" });
  await reviewerRole.getByRole("button", { name: "Edit role" }).click();
  await recovery.getByLabel("Edit platform role name").fill("Compliance Reviewer");
  await recovery.getByRole("checkbox", { name: /tenants:view/ }).uncheck();
  await recovery.getByRole("checkbox", { name: /reports:view/ }).check();
  recovery.once("dialog", (event) => event.accept());
  await recovery.getByRole("button", { name: "Save platform role" }).click();
  await recovery.getByText("Compliance Reviewer role updated.").waitFor();
  await recovery.getByRole("button", { name: "Cancel", exact: true }).click();
  await recovery.locator("summary").filter({ hasText: "Create platform role" }).click();
  await recovery.getByLabel("Platform role name", { exact: true }).fill("Platform Analyst");
  await recovery.getByRole("checkbox", { name: /reports:view/ }).check();
  await verifyContrast(recovery.getByRole("button", { name: "Create platform role", exact: true }), 4.5, "Primary role action");
  await recovery.getByRole("button", { name: "Create platform role", exact: true }).click();
  await recovery.getByText("Platform Analyst role created.").waitFor();
  await verifyContrast(recovery.getByText("Platform Analyst role created."), 4.5, "Success feedback");
  await recovery.getByText("Platform Analyst", { exact: true }).waitFor();
  let supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  const platformEditButton = supportAccount.getByRole("button", { name: "Edit profile" });
  await verifyContrast(platformEditButton, 4.5, "Ghost account action");
  await verifyContrast(supportAccount.locator("small").first(), 4.5, "Account contact text");
  await recovery.keyboard.press("Tab");
  await platformEditButton.focus();
  assert.deepEqual(await platformEditButton.evaluate((button) => ({
    style: getComputedStyle(button).outlineStyle, width: getComputedStyle(button).outlineWidth,
  })), { style: "solid", width: "3px" });
  assert.equal(await recovery.locator("[data-platform-session-panel]").getAttribute("aria-live"), "polite");
  const platformSessionDescription = await supportAccount.getByRole("button", { name: "Inspect sessions" }).getAttribute("aria-describedby");
  assert.equal(await recovery.locator(`#${platformSessionDescription}`).textContent(), "Support User");
  await supportAccount.getByRole("button", { name: "Inspect sessions" }).click();
  await recovery.getByText("Chrome on Android", { exact: true }).waitFor();
  const phoneSession = recovery.locator("[data-platform-session-panel] .admin-result-list li").filter({ hasText: "Chrome on Android" });
  recovery.once("dialog", (event) => event.accept());
  await phoneSession.getByRole("button", { name: "Revoke session" }).click();
  await recovery.getByText("Session revoked.").waitFor();
  await recovery.getByText("Chrome on Windows", { exact: true }).waitFor();
  assert.equal(await recovery.getByText("Chrome on Android", { exact: true }).count(), 0);
  recovery.once("dialog", (event) => event.accept());
  await supportAccount.getByRole("button", { name: "Revoke sessions" }).click();
  await recovery.getByText("1 session(s) revoked for Support User.").waitFor();
  supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  recovery.once("dialog", (event) => event.accept());
  await supportAccount.getByRole("button", { name: "Suspend" }).click();
  await recovery.getByText("Support User is now suspended.").waitFor();
  supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  await supportAccount.getByRole("button", { name: "Reactivate" }).waitFor();
  const currentPlatformAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Platform Admin" });
  assert.equal(await currentPlatformAccount.getByRole("button", { name: "Suspend" }).count(), 0);
  assert.equal(await currentPlatformAccount.getByRole("button", { name: "Revoke sessions" }).count(), 0);
  assert.equal(await currentPlatformAccount.getByRole("button", { name: "Reset MFA" }).count(), 0);
  assert.equal(await currentPlatformAccount.getByRole("button", { name: "Send password reset" }).count(), 0);
  assert.equal(await currentPlatformAccount.getByRole("button", { name: "Edit profile" }).count(), 1);
  recovery.once("dialog", (event) => event.accept());
  await supportAccount.getByRole("button", { name: "Send password reset" }).click();
  await recovery.getByText("Password-reset code sent to s***@example.test.").waitFor();
  supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  recovery.once("dialog", (event) => event.accept());
  await supportAccount.getByRole("button", { name: "Reset MFA" }).click();
  await recovery.getByText("MFA reset for Support User.").waitFor();
  supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  await supportAccount.getByText("MFA not enabled", { exact: false }).waitFor();
  assert.equal(await supportAccount.getByRole("button", { name: "Reset MFA" }).count(), 0);
  await recovery.locator("summary").filter({ hasText: "Invite platform staff" }).click();
  await recovery.getByLabel("Platform staff full name").fill("Platform Operator");
  await recovery.getByLabel("Platform staff email").fill("operator@example.test");
  await recovery.getByLabel("Platform staff telephone (optional)").fill("0772000077");
  await recovery.getByRole("button", { name: "Invite platform staff", exact: true }).click();
  await recovery.getByText("Invitation created for Platform Operator.").waitFor();
  await recovery.getByText("Platform Operator", { exact: true }).waitFor();
  supportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support User" });
  await supportAccount.getByRole("button", { name: "Edit profile" }).click();
  await recovery.getByLabel("Platform profile full name").fill("Support Specialist");
  await recovery.getByLabel("Platform profile email").fill("specialist@example.test");
  await recovery.getByLabel("Platform profile telephone").fill("0772000066");
  await recovery.getByRole("button", { name: "Save platform profile" }).click();
  await recovery.getByText("Profile updated for Support Specialist.").waitFor();
  await recovery.getByText("Support Specialist", { exact: true }).waitFor();
  await recovery.getByLabel("Platform account").selectOption({ label: "Support User (support@example.test)" });
  await recovery.getByRole("group", { name: "Assigned roles" }).waitFor();
  await recovery.getByRole("checkbox", { name: "Platform Support" }).check();
  recovery.once("dialog", (event) => event.accept());
  await recovery.getByRole("button", { name: "Save role assignments" }).click();
  await recovery.getByText("Role assignments saved.").waitFor();
  assert.deepEqual(assignedPlatformRoleIds, ["role-platform-support"]);
  await recovery.getByRole("button", { name: "SMS credits", exact: true }).click();
  await recovery.getByText("Provider stock is low.").waitFor();
  assert.equal(adminFullSubscriptionLoads, 0);
  await recovery.getByRole("button", { name: "Relworx mobile money", exact: true }).click();
  await recovery.locator(".admin-result-list li").filter({ hasText: "Example SACCO" })
    .getByRole("button", { name: "Select SACCO" }).click();
  await recovery.getByLabel("API key", { exact: true }).fill("fixture-api");
  await recovery.getByRole("button", { name: "Save Relworx settings" }).click();
  await recovery.getByText("Relworx settings saved.").waitFor();
  assert.equal(await recovery.getByLabel("API key", { exact: true }).inputValue(), "");
  assert.equal(await recovery.getByRole("button", { name: "Enable collections" }).isEnabled(), false);
  await recovery.getByRole("button", { name: "Verify wallet" }).click();
  await recovery.getByRole("button", { name: "Enable collections" }).click();
  await recovery.getByText("Collections enabled.").waitFor();
  await verifyLightWorkspace(recovery, 390);
  await verifyLightWorkspace(recovery, 1280);
  platformPermissions = ["subscriptions:view"];
  await recovery.reload();
  await recovery.getByRole("button", { name: "SMS credits", exact: true }).waitFor();
  assert.equal(await recovery.getByRole("button", { name: "SACCOs", exact: true }).isVisible(), false);
  await recovery.getByRole("button", { name: "SMS credits", exact: true }).click();
  await recovery.getByText("Provider stock is low.").waitFor();
  assert.equal(await recovery.getByRole("heading", { name: "SACCO and member SMS wallets" }).count(), 0);
  platformPermissions = ["roles:view"];
  await recovery.reload();
  await recovery.getByRole("button", { name: "Security and audit", exact: true }).click();
  await recovery.getByRole("heading", { name: "Platform roles" }).waitFor();
  await recovery.getByRole("heading", { name: "Password and lockout policy" }).waitFor();
  assert.equal(await recovery.getByRole("heading", { name: "Audit history" }).count(), 0);
  assert.equal(await recovery.getByLabel("Platform account").count(), 0);
  assert.equal(await recovery.locator("summary").filter({ hasText: "Create platform role" }).count(), 0);
  assert.equal(await recovery.getByRole("button", { name: "Edit role" }).count(), 0);
  platformPermissions = ["audit:view"];
  await recovery.reload();
  await recovery.getByRole("button", { name: "Security and audit", exact: true }).click();
  await recovery.getByRole("heading", { name: "Audit history" }).waitFor();
  await recovery.getByText("Verified wallet evidence").waitFor();
  assert.equal(await recovery.getByRole("heading", { name: "Platform roles" }).count(), 0);
  assert.equal(await recovery.getByRole("heading", { name: "Password and lockout policy" }).count(), 0);
  platformPermissions = ["users:view"];
  await recovery.reload();
  await recovery.getByRole("button", { name: "Security and audit", exact: true }).click();
  await recovery.getByRole("heading", { name: "Platform staff" }).waitFor();
  await recovery.getByText("Support Specialist", { exact: true }).waitFor();
  const readOnlySupportAccount = recovery.locator("[data-admin-users] .admin-result-list li").filter({ hasText: "Support Specialist" });
  await readOnlySupportAccount.getByText(/0 active session\(s\).*MFA not enabled/).waitFor();
  assert.equal(await recovery.locator("summary").filter({ hasText: "Invite platform staff" }).count(), 0);
  assert.equal(await recovery.getByRole("button", { name: "Edit profile" }).count(), 0);
  assert.equal(await recovery.getByRole("heading", { name: "Audit history" }).count(), 0);
  assert.equal(await recovery.getByRole("heading", { name: "Platform roles" }).count(), 0);
  assert.equal(await recovery.getByRole("heading", { name: "Password and lockout policy" }).count(), 0);
  await recovery.close();

  for (const width of [320, 390, 768, 1280]) {
    const page = await browser.newPage({ viewport: { width, height: 740 } });
    await page.route(`${origin}/**`, (route) => {
      if (localOrigin) return route.continue();
      const pathname = new URL(route.request().url()).pathname;
      const file = portalFiles[pathname];
      return file ? route.fulfill({ path: `portal/${file}` }) : route.fulfill({ status: 404 });
    });
    await page.goto(`${origin}/portal/`);
    assert.equal(await page.getByLabel("SACCO ID").getAttribute("placeholder"), null);
    await page.getByRole("button", { name: "Member", exact: true }).click();
    assert.equal(await page.getByLabel("SACCO ID").getAttribute("placeholder"), null);
    assert.equal(await page.getByLabel("Member username").getAttribute("placeholder"), "e.g. HOIM-0001");
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    assert.equal(await page.locator("body").evaluate((body) => getComputedStyle(body).backgroundColor),
      width <= 520 ? "rgb(19, 34, 28)" : "rgb(220, 235, 227)");
    assert.equal(await page.locator("#loginButton").evaluate((button) => getComputedStyle(button).backgroundColor),
      width <= 520 ? "rgb(97, 189, 176)" : "rgb(23, 102, 79)");
    if (width > 520) {
      assert.match(await page.locator(".login-copy").evaluate((panel) => getComputedStyle(panel).backgroundImage), /rgb\(16, 37, 30\)/);
    }
    await page.getByRole("button", { name: "Show password" }).click();
    assert.equal(await page.locator("#password").getAttribute("type"), "text");
    await page.close();
  }
  for (const [kind, role, width] of [["member", "", 320], ["member", "", 1440], ["staff", "Treasurer", 320], ["staff", "Chairperson", 390]]) {
    const page = await browser.newPage({ viewport: { width, height: 720 } });
    await page.addInitScript(() => {
      if (window !== window.top) window.print = () => {};
    });
    page.on("dialog", (dialog) => dialog.accept());
    let closing = role === "Chairperson" ? { id: "fixture-count", actual: 201000 } : null;
    const notice = { id: "notice-1", title: "SACCO meeting", body: "The meeting starts at 9 AM.", createdAt: "2026-12-05T06:00:00Z" };
    const complaints = [];
    const supportCases = [{ id: "support-1", tenantId: "fixture", memberId: "m1", category: "service", subject: "Payment question",
      description: "Please check my payment.", channel: "web", priority: "medium", status: "open", createdAt: "2026-12-05T06:00:00Z",
      messages: [{ senderType: "member", senderName: "Sample Member", senderRole: "Member", visibility: "member_visible", message: "Please check my payment." }] }];
    const branchRows = [{ id: "branch-1", code: "MAIN", name: "Main Branch", address: "Kampala", status: "active" }];
    const staffMeetings = [];
    const registeredMembers = [];
    const financialRegisterMember = { id: "m1", fullName: "Sample Member", membershipNo: "TEST-001", status: "active",
      savingsBalance: 450000, sharesBalance: 125000, welfareBalance: 35000, loanBalance: 80000,
      guaranteeCount: 1, guaranteeExposureAmount: 7500000, guaranteeDemandedAmount: 2500000,
      guarantees: [{
        guaranteeId: "guarantee-1", loanId: "borrower-loan-1", borrowerName: "Borrower Example",
        borrowerMembershipNo: "TEST-099", product: "Development Loan", guaranteedAmount: 10000000,
        demandedAmount: 2500000, remainingExposure: 7500000, loanBalance: 8000000,
        loanStatus: "active", guaranteeStatus: "accepted",
      }] };
    const financialRegisterMembers = [financialRegisterMember, ...Array.from({ length: 44 }, (_, index) => ({
      id: `member-${String(index + 2).padStart(3, "0")}`,
      fullName: `Member ${String(index + 2).padStart(3, "0")}`,
      membershipNo: `TEST-${String(index + 2).padStart(3, "0")}`,
      status: index % 8 === 0 ? "pending_approval" : "active",
      savingsBalance: 10000000,
      sharesBalance: 10000000,
      welfareBalance: 10000000,
      loanBalance: 10000000,
    }))];
    const memberListRequests = [];
    const loanListRequests = [];
    const followUpMember = { id: "follow-up", branchId: "branch-1", membershipNo: "EX-0010", memberType: "individual",
      fullName: "Follow-up Example", phone: "+256772000010", nationalId: "EXAMPLE-ID", status: "active", kycStatus: "pending_verification" };
    const followUpEvidence = { id: "evidence-1", documentType: "national_id", verificationStatus: "pending_verification", uploadedByUserId: "fixture-other" };
    let reversalPosted = false;
    let memberCollectionsEnabled = false;
    let setupConfirmed = role !== "Chairperson";
    const savedSetupSteps = new Set();
    const configuredProducts = [
      { id: "dev", productType: "savings", code: "DEV", status: "active", ledgerCode: "development", name: "Development" },
      ...(role === "Treasurer" ? [{ id: "shares", productType: "shares", code: "SHR", status: "active",
        ledgerCode: "shares", name: "Ordinary Shares" }] : []),
      { id: "general", productType: "loan", code: "GENERAL_LOAN", status: "active",
        ledgerCode: "general_loan", name: "General Loan", interestRate: 0 },
    ];
    const setupStatus = () => ({
      confirmed: setupConfirmed,
      missingSteps: ["fund-sources", "withdrawal-fees", "withdrawal-window", "loan-charge"]
        .filter((step) => !savedSetupSteps.has(step)),
    });
    const memberPaymentRequests = [];
    let fixtureSharePrice = role === "Treasurer" ? 5000 : null;
    let splitCashReceipt = null;
    const duesRates = [];
    const collectionRequests = [{ id: "collection-existing", memberId: "m1", memberName: "Amina Nakitende",
      externalReference: "MM-EXISTING-1", purpose: "development_contribution", amount: 5000, status: "posted" }];
    const reminderSchedules = [];
    const reminderTime = new Date(Math.floor(Date.now() / 60000) * 60000 + 86400000);
    const kampalaInput = new Intl.DateTimeFormat("sv-SE", { dateStyle: "short", timeStyle: "short", timeZone: "Africa/Kampala" });
    let staffRole = role;
    let staffId = "fixture-staff";
    let staffLoanAccess = true;
    let staffTransactionCreateAccess = true;
    let staffTransactionViewAccess = true;
    let staffAccountingViewAccess = role === "Treasurer";
    let staffAccountingPostAccess = role === "Treasurer";
    const tenantStaffUsers = [
      { id: "fixture-staff", tenantId: "fixture", fullName: "Staff Example", email: "chair@example.test", status: "active", activeSessionCount: 1, mfaEnabled: true },
      { id: "fixture-clerk", tenantId: "fixture", fullName: "SACCO Clerk", email: "clerk@example.test", status: "active", activeSessionCount: 2, mfaEnabled: true },
    ];
    const tenantRoles = [
      { id: "role-chairperson", name: "Chairperson", protectedRole: true, permissionIds: ["users:view", "users:create", "roles:view", "roles:create"] },
      { id: "role-secretary", name: "Secretary", protectedRole: true, permissionIds: ["members:view"] },
    ];
    let tenantClerkSessions = [
      { id: "clerk-session-browser", ipAddress: "198.51.100.10", userAgent: "Firefox on Windows", createdAt: "2026-12-10T08:00:00Z", expiresAt: "2026-12-11T08:00:00Z" },
      { id: "clerk-session-phone", ipAddress: "198.51.100.11", userAgent: "Chrome on Android", createdAt: "2026-12-09T08:00:00Z", expiresAt: "2026-12-10T18:00:00Z" },
    ];
    let clerkRoleIds = [];
    const member = { id: "fixture-member", fullName: "Member Example", membershipNo: "TEST-001", phone: "+256700000001", email: "before@example.test", status: "active" };
    let memberSessions = [
      { id: "member-current", deviceLabel: "Chrome on Windows", platform: "web", current: true, createdAt: "2026-12-10T08:00:00Z", expiresAt: "2026-12-11T08:00:00Z" },
      { id: "member-phone", deviceLabel: "Member phone", platform: "android", current: false, createdAt: "2026-12-09T08:00:00Z", expiresAt: "2026-12-10T18:00:00Z" },
    ];
    let memberSessionFailures = 1;
    const channels = { email: true, sms: false, whatsapp: false, push: false };
    const depositRoute = { mode: "email", smsCreditBalance: 5, emailAvailable: true, smsAvailable: true };
    const photo = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a7eoAAAAASUVORK5CYII=", "base64");
    let photoUploaded = false;
    const guarantees = [
      { id: "g1", guaranteedAmount: 50000, capacity: 200000, status: "pending", loan: { product: "Test Development Guarantee", amount: 150000 } },
      { id: "g2", guaranteedAmount: 20000, status: "pending", loan: { product: "Test Emergency Guarantee", amount: 60000 } },
    ];
    await page.addInitScript((role) => {
      sessionStorage.setItem("tereka-portal-token", "fixture");
      sessionStorage.setItem("tereka-portal-kind", role);
      window.print = () => { document.documentElement.dataset.printCalled = "true"; };
    }, kind);
    await page.route(`${origin}/**`, async (route) => {
      const { pathname } = new URL(route.request().url());
      if (localOrigin && !pathname.startsWith("/api/v1/")) return route.continue();
      const file = portalFiles[pathname];
      if (file) return route.fulfill({ path: `portal/${file}` });
      const bundle = { "/": "index.html", "/tereka-classic-app.js": "tereka-classic-app.js", "/styles.css": "styles.css" }[pathname];
      if (bundle) return route.fulfill({ path: `dist-vite/${bundle}` });
      if (!pathname.startsWith("/api/v1/")) return route.fulfill({ status: 404 });
      if (pathname.endsWith("/users/fixture-clerk/status")) {
        assert.equal(route.request().method(), "PATCH");
        assert.deepEqual(route.request().postDataJSON(), { status: "suspended" });
        tenantStaffUsers[1].status = "suspended";
        return route.fulfill({ json: { data: tenantStaffUsers[1] } });
      }
      if (pathname.endsWith("/users/fixture-clerk/sessions/clerk-session-phone/revoke")) {
        assert.equal(route.request().method(), "POST");
        tenantClerkSessions = tenantClerkSessions.filter((session) => session.id !== "clerk-session-phone");
        return route.fulfill({ json: { data: { userId: "fixture-clerk", revokedSessions: 1 } } });
      }
      if (pathname.endsWith("/users/fixture-clerk/sessions") && route.request().method() === "GET") {
        return route.fulfill({ json: { data: tenantClerkSessions } });
      }
      if (pathname.endsWith("/users/fixture-clerk/sessions/revoke")) {
        assert.equal(route.request().method(), "POST");
        const revokedSessions = tenantClerkSessions.length;
        tenantClerkSessions = [];
        tenantStaffUsers[1].activeSessionCount = 0;
        return route.fulfill({ json: { data: { userId: "fixture-clerk", revokedSessions } } });
      }
      if (pathname.endsWith("/users/fixture-clerk/mfa")) {
        assert.equal(route.request().method(), "PATCH");
        assert.deepEqual(route.request().postDataJSON(), { enabled: false });
        tenantStaffUsers[1].mfaEnabled = false;
        return route.fulfill({ json: { data: tenantStaffUsers[1] } });
      }
      if (pathname.endsWith("/users/fixture-clerk/password-reset")) {
        assert.equal(route.request().method(), "POST");
        return route.fulfill({ json: { data: {
          userId: "fixture-clerk", resetRequestId: "reset-fixture", resetToken: null,
          deliveryChannel: "email", destination: "c***@example.test",
        } } });
      }
      if (pathname.endsWith("/users/fixture-invited")) {
        assert.equal(route.request().method(), "PUT");
        const body = route.request().postDataJSON();
        assert.deepEqual(body, { fullName: "Updated Officer", email: "updated@example.test", phone: "0772000088" });
        assert.equal("tenantId" in body, false);
        Object.assign(tenantStaffUsers.find((user) => user.id === "fixture-invited"), body);
        return route.fulfill({ json: { data: tenantStaffUsers.find((user) => user.id === "fixture-invited") } });
      }
      if (pathname.endsWith("/users/fixture-clerk/roles")) {
        if (route.request().method() === "PUT") {
          assert.deepEqual(route.request().postDataJSON(), { roleIds: ["role-secretary"] });
          clerkRoleIds = ["role-secretary"];
        }
        return route.fulfill({ json: { data: { userId: "fixture-clerk", tenantId: "fixture", roleIds: clerkRoleIds } } });
      }
      if (pathname.endsWith("/users")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          assert.deepEqual(body, {
            fullName: "Invited Officer", email: "officer@example.test", phone: "0772000099", deliveryChannel: "email",
          });
          assert.equal("tenantId" in body, false);
          const created = { id: "fixture-invited", tenantId: "fixture", ...body, status: "active", activeSessionCount: 0 };
          tenantStaffUsers.push(created);
          return route.fulfill({ status: 201, json: { data: created } });
        }
        return route.fulfill({ json: { data: tenantStaffUsers } });
      }
      if (pathname.endsWith("/permissions")) return route.fulfill({ json: { data: [
        { id: "members:view", module: "Members", action: "view", description: "View members" },
        { id: "users:view", module: "Identity", action: "view", description: "View staff accounts" },
      ] } });
      if (pathname.endsWith("/roles/role-custom")) {
        assert.equal(route.request().method(), "PATCH");
        assert.deepEqual(route.request().postDataJSON(), { name: "Loan Officer", permissionIds: ["members:view"] });
        Object.assign(tenantRoles[2], route.request().postDataJSON());
        return route.fulfill({ json: { data: tenantRoles[2] } });
      }
      if (pathname.endsWith("/roles")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          assert.deepEqual(body, { name: "Loan Assistant", permissionIds: ["members:view"] });
          assert.equal("tenantId" in body, false);
          const created = { id: "role-custom", tenantId: "fixture", protectedRole: false, ...body };
          tenantRoles.push(created);
          return route.fulfill({ status: 201, json: { data: created } });
        }
        return route.fulfill({ json: { data: tenantRoles } });
      }
      if (pathname.endsWith("/loans/collection-loan/repayments")) {
        if (route.request().method() === "GET") {
          return route.fulfill({ json: { data: [{
            id: "loan-payment-fixture", loanId: "collection-loan", memberId: "m1", amount: 80000,
            channel: "cash", reference: "LOAN-PAY-FIXTURE", receiptNo: "RCT-LOAN-PAY-FIXTURE",
            status: "posted", receivedAt: "2026-12-18T08:00:00Z",
          }] } });
        }
        assert.deepEqual(route.request().postDataJSON(), { amount: "1000", channel: "cash", narration: "" });
        return route.fulfill({ status: 201, json: { data: {
          reference: "EX-LR-AUTO-001", receiptNo: "RCT-EX-LR-AUTO-001", status: "posted"
        } } });
      }
      if (pathname.endsWith("/loans") && new URL(route.request().url()).searchParams.get("search") === "m1") {
        return route.fulfill({ json: { data: [{
          id: "collection-loan", memberId: "m1", product: "Emergency Loan", status: "active",
          amount: 100000, totalPayable: 110000, repaymentTotal: 80000, balance: 30000,
          signedFormReference: "LOAN-FORM-FIXTURE", disbursedAt: "2026-11-18T08:00:00Z",
        }], page: { number: 0, size: 100, totalElements: 1, totalPages: 1 } } });
      }
      if (pathname.endsWith("/loans/products")) {
        return route.fulfill({ json: { data: [{ id: "general", code: "GENERAL_LOAN", name: "General Loan" }] } });
      }
      if (pathname.endsWith("/loans") && route.request().method() === "POST") {
        const body = route.request().postDataJSON();
        assert.equal(body.applicationSource, "staff_recorded_paid_form");
        assert.equal(body.product, "general");
        assert.equal(body.treasurerConfirmedEligibility, true);
        assert.equal(body.paperSignerOffice, "chairperson");
        assert.equal(body.signedFormReference, "PAID-FIXTURE");
        assert.equal(body.memberId, "m1");
        assert.deepEqual(body.guarantorMemberIds, ["m2", "m3"]);
        return route.fulfill({ status: 201, json: { data: { status: "active" } } });
      }
      if (pathname.endsWith("/loans/member-candidates")) {
        const query = new URL(route.request().url()).searchParams;
        assert.equal(query.get("size"), "10");
        if (query.get("guarantorOnly") === "false") {
          assert.equal(query.get("search"), "TEST-001");
          return route.fulfill({ json: { data: [{ memberId: "m1", fullName: "Sample Member", membershipNo: "TEST-001" }], page: { totalPages: 1 } } });
        }
        assert.equal(query.get("excludeMemberId"), "m1");
        assert.equal(query.get("search"), "Guarantor");
        const secondPage = query.get("page") === "1";
        return route.fulfill({ json: { data: [{
          memberId: secondPage ? "m3" : "m2", fullName: secondPage ? "Second Guarantor" : "First Guarantor",
          membershipNo: secondPage ? "TEST-003" : "TEST-002",
          savingsBalance: 175000, sharesBalance: 80000, openLoanBalance: 25000, committedGuarantees: 30000
        }], page: { totalPages: 100 } } });
      }
      if (pathname.endsWith("/staff-collections/options")) return route.fulfill({ json: { data: {
        networks: ["mtn", "airtel"], shareUnitPrice: 5000, funds: [
          { purpose: "development_contribution", name: "Development", category: "savings" },
          { purpose: "share_purchase", name: "Ordinary Shares", category: "shares" },
        ]
      } } });
      if (pathname.endsWith("/treasurer-overview")) return route.fulfill({ json: { data: {
        totalSavings: 12500000, totalShares: 4200000, totalWelfare: 1600000,
        totalMembers: 40, maleMembers: 18, femaleMembers: 20, genderNotSpecified: 2,
        loanBalance: 7300000, platformAmountDue: 750000,
      } } });
      if (pathname.endsWith("/staff-collections")) {
        const body = route.request().postDataJSON();
        assert.equal(body.memberId, "m1");
        assert.ok(["development_contribution", "share_purchase"].includes(body.purpose));
        assert.equal(body.network, "airtel");
        assert.equal(body.amount, body.purpose === "share_purchase" ? "10000" : "5000");
        assert.match(body.reference, /^SC-[a-f0-9]{32}$/);
        const payment = { id: "collection-1", memberId: body.memberId, memberName: "Amina Nakitende",
          externalReference: body.reference, purpose: body.purpose,
          amount: Number(body.amount), status: "pending_provider_callback" };
        collectionRequests.push(payment);
        return route.fulfill({ status: 202, json: { data: payment } });
      }
      if (pathname.endsWith("/payment-requests/collection-1/provider-status")) {
        const payment = collectionRequests.find((entry) => entry.id === "collection-1");
        payment.status = "pending_approval";
        return route.fulfill({ json: { data: payment } });
      }
      if (pathname.endsWith("/integrations/mobile-money/payment-options")) {
        const enabled = memberCollectionsEnabled;
        memberCollectionsEnabled = true;
        return route.fulfill({ json: { data: enabled ? {
          networks: ["mtn", "airtel"], funds: [{ category: "savings", name: "Development", purpose: "development_contribution" }]
        } : { networks: [], funds: [] } } });
      }
      if (pathname.endsWith("/payment-requests/member-payment-1/provider-status")) {
        memberPaymentRequests[0].status = "posted";
        return route.fulfill({ json: { data: memberPaymentRequests[0] } });
      }
      if (pathname.endsWith("/integrations/mobile-money/payment-requests")) {
        if (route.request().method() !== "POST") {
          return route.fulfill({ json: { data: kind === "member" ? memberPaymentRequests : collectionRequests } });
        }
        const { externalReference, ...body } = route.request().postDataJSON();
        assert.match(externalReference, /^[a-f0-9-]{36}$/);
        const isLoan = memberPaymentRequests.length === 1;
        assert.deepEqual(body, isLoan
          ? { provider: "mtn", payerPhone: "+256772123456", amount: "3000", purpose: "loan_repayment", loanId: "active-loan" }
          : { provider: "mtn", payerPhone: "+256772123456", amount: "5000", purpose: "development_contribution" });
        const payment = { ...body, externalReference, id: `member-payment-${memberPaymentRequests.length + 1}`,
          status: isLoan ? "paid_pending_callback" : "pending_provider_callback" };
        memberPaymentRequests.push(payment);
        return route.fulfill({ status: 202, json: { data: payment } });
      }
      if (pathname.endsWith("/chart-of-accounts")) return route.fulfill({ json: { data: [
        { code: "5030", type: "expense", name: "Office costs" }
      ] } });
      if (pathname.endsWith("/expenses")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          assert.equal(body.accountCode, "5030");
          assert.equal(body.amount, "1000");
          assert.equal(body.reference, "COST-FIXTURE");
        }
        return route.fulfill({ json: { data: [] } });
      }
      if (pathname.endsWith("/reconciliation")) return route.fulfill({ json: { data: {
        summary: { matched: 1, matchedAmount: 5000, unmatchedStatementLines: 2, unmatchedStatementAmount: 12000,
          unmatchedLedgerLines: 1, unmatchedLedgerAmount: 8000 },
        matches: [{
          statementLine: { accountCode: "1010", externalReference: "MATCH-FIXTURE", channel: "bank", amount: 5000 },
          ledgerLine: { accountCode: "1010", reference: "MATCH-FIXTURE", accountName: "Bank", amount: 5000 }
        }],
        unmatchedStatementLines: [
          { accountCode: "1010", externalReference: "MATCH-FIXTURE", channel: "bank", amount: 5000, statementDate: "2026-12-02" },
          { accountCode: "1010", externalReference: "DIFF-FIXTURE", channel: "bank", amount: 7000, statementDate: "2026-12-04" }
        ],
        unmatchedLedgerLines: [{ accountCode: "1010", reference: "DIFF-FIXTURE", accountName: "Bank", amount: 8000 }]
      } } });
      if (pathname.endsWith("/statement-lines")) {
        const body = route.request().postDataJSON();
        assert.equal(body.channel, "bank");
        assert.equal(body.amount, "-1000");
        assert.equal(body.externalReference, "BANK-FIXTURE");
        return route.fulfill({ status: 201, json: { data: {} } });
      }
      if (pathname.endsWith("/treasury/cash-entries")) return route.fulfill({ json: { data: {
        cashOnHand: 5000, totalIn: 5000, totalOut: 0, entries: [
          { id: "cash-member-1", memberId: "m1", memberName: "Amina Nakitende", direction: "in",
            purpose: "collection", amount: 5000, reference: "RCT-CASH-MEMBER-1", entryDate: "2026-12-10" }
        ]
      } } });
      if (pathname.endsWith("/treasury/cash-register")) {
        const query = new URL(route.request().url()).searchParams;
        assert.equal(query.get("direction"), "out");
        assert.equal(query.get("size"), "20");
        if (query.has("from")) {
          assert.equal(query.get("from"), "2026-12-01");
          assert.equal(query.get("to"), "2026-12-31");
          assert.equal(query.get("search"), "FIXTURE");
        }
        return route.fulfill({ json: { data: {
          totals: { opening: 10000, received: 5000, paidOut: 3000, closing: 12000 },
          register: { data: [{ id: "cash-out", date: "2026-12-04", direction: "out",
            type: "loan_disbursement", amount: 3000, reference: "OUT-FIXTURE" }],
          page: { totalPages: 1, totalElements: 1 } }
        } } });
      }
      if (pathname.endsWith("/treasury/transaction-register")) {
        const query = new URL(route.request().url()).searchParams;
        if (query.has("channel")) {
          assert.equal(query.get("channel"), "cash");
          assert.equal(query.get("member"), "TEST-001");
          assert.equal(query.get("type"), "development_contribution");
        }
        const next = query.get("page") === "1";
        return route.fulfill({ json: { data: [{ id: "txn-1", date: "2026-12-04T10:00:00Z",
          type: "development_contribution", channel: "cash", status: "posted",
          amount: 5000, reference: next ? "NEXT-TXN-FIXTURE" : "TXN-FIXTURE", memberId: "m1",
          memberName: "Sample Member", membershipNo: "TEST-001",
          reversalReference: reversalPosted ? "NEXT-TXN-FIXTURE-REV" : null },
        { id: "txn-legacy-repayment", date: "2026-12-03T10:00:00Z", entryKind: "loan_repayment",
          type: "loan_repayment", channel: "cash", status: "reversed", amount: 5000,
          reference: "MYTE-LR-85E8488536", memberId: "m1", memberName: "Sample Member", membershipNo: "TEST-001" },
        { id: "txn-legacy-split", date: "2026-12-02T10:00:00Z", type: "savings_deposit",
          channel: "cash", status: "reversed", amount: 5000,
          reference: "SPLIT-EC075A93794531F68E824B4B-A2", memberId: "m1", memberName: "Sample Member", membershipNo: "TEST-001" }],
          page: { totalPages: 2, totalElements: 21 } } });
      }
      if (pathname.endsWith("/financial-transactions/txn-1/reversal")) {
        assert.equal(route.request().method(), "POST");
        assert.deepEqual(route.request().postDataJSON(), { reason: "Duplicate fixture receipt" });
        reversalPosted = true;
        return route.fulfill({ status: 201, json: { data: { reference: "NEXT-TXN-FIXTURE-REV" } } });
      }
      if (pathname.endsWith("/withdrawals/fees")) {
        if (route.request().method() === "PUT") {
          const { tiers } = route.request().postDataJSON();
          if (setupConfirmed) assert.deepEqual(tiers, tiers.length === 1 ? [{ minimumPayout: 0, upperLimit: null, fee: "1500" }] : [
            { minimumPayout: "0", upperLimit: "10000", fee: "1000" },
            { minimumPayout: "10000", upperLimit: null, fee: "2000" },
          ]);
          if (!setupConfirmed) assert.deepEqual(tiers, []);
          savedSetupSteps.add("withdrawal-fees");
        }
        return route.fulfill({ json: { data: [{ minimumPayout: 0, upperLimit: null, fee: 1000 }] } });
      }
      if (pathname.endsWith("/tenants/fixture/profile")) {
        if (route.request().method() === "PATCH") {
          if (setupConfirmed) assert.deepEqual(route.request().postDataJSON(), { savingsCyclePeriod: "annual", savingsCycleStartMonth: 4,
            savingsCycleStartDay: 1, savingsWithdrawalWindowDays: 20 });
          savedSetupSteps.add("withdrawal-window");
        }
        return route.fulfill({ json: { data: { savingsCyclePeriod: "continuous" } } });
      }
      if (pathname.endsWith("/loans/default-charge")) {
        const updated = route.request().method() === "PUT";
        if (updated && setupConfirmed) assert.deepEqual(route.request().postDataJSON(), { amount: "2500" });
        if (updated && !setupConfirmed) {
          assert.deepEqual(route.request().postDataJSON(), { amount: "0" });
          savedSetupSteps.add("loan-charge");
        }
        return route.fulfill({ json: { data: { amount: updated ? 2500 : 1500 } } });
      }
      if (pathname.endsWith("/tenants/fixture/relworx") || pathname.endsWith("/tenants/fixture/relworx/verify")) {
        const verified = pathname.endsWith("/verify");
        if (verified) assert.equal(route.request().method(), "POST");
        if (route.request().method() === "PUT") {
          assert.deepEqual(route.request().postDataJSON(), { accountNumber: "TEST-ACCOUNT", apiKey: "fixture-api" });
        }
        return route.fulfill({ json: { data: { accountNumber: "TEST-ACCOUNT", apiKeyStored: true, webhookKeyStored: true,
          apiVerified: verified, webhookVerified: false, enabled: false, webhookUrl: "https://example.test/relworx/webhook" } } });
      }
      if (pathname.endsWith("/members/m1/fund-balances")) return route.fulfill({ json: { data: [
        { fundCode: "development", fundSource: "savings", fundName: "Development", balance: 300000 },
        { fundCode: "school", fundSource: "savings", fundName: "School Fees", balance: 650000 },
        { fundCode: "shares", fundSource: "shares", fundName: "Ordinary Shares", balance: 125000 },
        { fundCode: "welfare", fundSource: "welfare", fundName: "General Welfare", balance: 35000 }
      ] } });
      if (pathname.endsWith("/members/m1/share-register")) {
        const month = new URL(route.request().url()).searchParams.get("month") || "2026-12";
        return route.fulfill({ json: { data: {
          month, unitPrice: 500, shareCount: 2, balance: 1000, legacyValue: 0,
          openingShares: 0, openingDated: 1, bought: 1, reversed: 0, closingShares: 2,
          openingDays: [{ date: `${month}-08`, reference: "TEST-STAFF-OPENING", amount: 500,
            productName: "Ordinary Shares", sequence: 1, total: 1 }],
          purchaseDays: [{ date: `${month}-09`, reversed: false }], calendarMonths: [month],
          entries: [{ date: `${month}-09`, reference: `TEST-STAFF-SHARE-${month}`, amount: 500, units: 1 }],
        } } });
      }
      if (pathname.endsWith("/members/m1/statement")) return route.fulfill({ json: { data: {
        memberName: "Sample Member", membershipNo: "TEST-001",
        openingBalances: { savings: 0, shares: 0, welfare: 0 },
        closingBalances: { savings: 950000, shares: 125000, welfare: 35000 },
        lines: [
          { fundCode: "development", fundSource: "savings", fundName: "Development", savingsMovement: 300000,
            reference: "DEV-AUDIT", postedAt: "2026-12-16T08:00:00Z" },
          { fundCode: "school", fundSource: "savings", fundName: "School Fees", savingsMovement: 650000,
            reference: "SCHOOL-AUDIT", postedAt: "2026-12-17T08:00:00Z" },
          { fundCode: "shares", fundSource: "shares", fundName: "Ordinary Shares", sharesMovement: 125000,
            reference: "SHARE-AUDIT", postedAt: "2026-12-18T08:00:00Z" },
          { fundCode: "welfare", fundSource: "welfare", fundName: "General Welfare", welfareMovement: 35000,
            reference: "WELFARE-AUDIT", postedAt: "2026-12-19T08:00:00Z" }
        ]
      } } });
      if (pathname.endsWith("/fund-types")) return route.fulfill({ json: { data: [{ name: "Savings", code: "savings" }] } });
      if (pathname.endsWith("/financial-products/confirm-setup/fund-sources")) {
        assert.equal(route.request().method(), "POST");
        savedSetupSteps.add("fund-sources");
        return route.fulfill({ json: { data: setupStatus() } });
      }
      if (pathname.endsWith("/financial-products/confirm-setup")) {
        if (route.request().method() === "POST") {
          assert.deepEqual(setupStatus().missingSteps, []);
          setupConfirmed = true;
        }
        return route.fulfill({ json: { data: setupStatus() } });
      }
      if (pathname.endsWith("/financial-products")) {
        if (route.request().method() === "POST") {
          const product = { ...route.request().postDataJSON(), id: "new-loan", status: "active" };
          configuredProducts.push(product);
          return route.fulfill({ status: 201, json: { data: product } });
        }
        return route.fulfill({ json: { data: configuredProducts } });
      }
      if (pathname.endsWith("/financial-transactions") && route.request().method() === "POST") {
        const body = route.request().postDataJSON();
        if (body.type === "withdrawal") {
          assert.equal(body.expectedFee, 500);
          assert.equal(body.authorizationReference, "SINGLE-001");
          return route.fulfill({ status: 201, json: { data: { status: "posted" } } });
        }
        if (body.channel === "bank") {
          assert.deepEqual(body, { memberId: "m1", type: "development_contribution", amount: "7000",
            channel: "bank", externalReference: "BANK-SLIP-700", narration: "Counter deposit" });
          return route.fulfill({ status: 201, json: { data: {
            reference: "EX-TX-BANK-001", externalReference: "BANK-SLIP-700", status: "pending_approval"
          } } });
        }
        assert.deepEqual(body, { memberId: "m1", type: "development_contribution", amount: "5000", channel: "cash", narration: "" });
        return route.fulfill({ status: 201, json: { data: {
          reference: "CASH-FIXTURE", receiptNo: "RCT-CASH-FIXTURE", status: "posted"
        } } });
      }
      if (pathname.endsWith("/withdrawals/quote")) return route.fulfill({ json: { data: { payout: 1000, fee: 500 } } });
      if (pathname.endsWith("/governance-meetings") && !pathname.includes("/member-auth/")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          assert.equal(body.meetingType, "agm");
          assert.equal(body.chairMemberId, "m1");
          assert.equal(body.scheduledAt, "2026-12-05T07:00:00.000Z");
          assert.match(body.minutes, /Attendance: 5/);
          staffMeetings.push({ id: "meeting-fixture", ...body });
          return route.fulfill({ status: 201, json: { data: staffMeetings[0] } });
        }
        return route.fulfill({ json: { data: staffMeetings } });
      }
      if (pathname.endsWith("/governance-meetings/meeting-fixture")) {
        assert.equal(route.request().method(), "PATCH");
        const body = route.request().postDataJSON();
        assert.equal(body.status, "completed");
        assert.match(body.minutes, /Minutes: annual report reviewed/);
        Object.assign(staffMeetings[0], body);
        return route.fulfill({ json: { data: staffMeetings[0] } });
      }
      if (pathname.endsWith("/meeting-fixture/attendance")) {
        assert.equal(route.request().method(), "PATCH");
        const { entries } = route.request().postDataJSON();
        assert.deepEqual(entries, { m1: "present" });
        staffMeetings[0].attendance = entries;
        return route.fulfill({ json: { data: staffMeetings[0] } });
      }
      if (pathname.endsWith("/notifications/messages/sms")) {
        const body = route.request().postDataJSON();
        assert.equal(route.request().method(), "POST");
        assert.equal(body.sendEmail, true);
        assert.deepEqual(body.memberIds, ["m1"]);
        assert.deepEqual(body.scheduledAtList, [reminderTime.toISOString(), new Date(+reminderTime + 3600000).toISOString()]);
        assert.match(body.title, /Upcoming AGM/);
        reminderSchedules.push(...body.scheduledAtList.map((scheduledAt, index) => ({
          id: `reminder-${index}`, ...body, scheduledAt, status: "scheduled", emailEnabled: true, estimatedCredits: 1
        })));
        return route.fulfill({ status: 202, json: { data: { scheduleCount: reminderSchedules.length, schedules: reminderSchedules } } });
      }
      if (pathname.endsWith("/notifications/sms-schedules")) return route.fulfill({ json: { data: reminderSchedules } });
      if (pathname.endsWith("/notifications/sms-schedules/reminder-0/cancel")) {
        assert.equal(route.request().method(), "PATCH");
        reminderSchedules[0].status = "cancelled";
        return route.fulfill({ json: { data: reminderSchedules[0] } });
      }
      if (pathname.endsWith("/meeting-fixture/minutes/submit")) {
        assert.equal(route.request().method(), "POST");
        Object.assign(staffMeetings[0], { minutesState: "submitted", minutesSubmittedBy: staffId });
        return route.fulfill({ json: { data: staffMeetings[0] } });
      }
      if (pathname.endsWith("/meeting-fixture/minutes/review")) {
        assert.equal(route.request().method(), "POST");
        assert.deepEqual(route.request().postDataJSON(), { publish: true, note: "" });
        assert.notEqual(staffId, staffMeetings[0].minutesSubmittedBy);
        staffMeetings[0].minutesState = "published";
        return route.fulfill({ json: { data: staffMeetings[0] } });
      }
      if (pathname.endsWith("/meeting-fixture/resolutions")) {
        assert.equal(route.request().method(), "POST");
        const body = route.request().postDataJSON();
        assert.equal(body.title, "Adopt annual report");
        assert.equal(body.ownerName, "Secretary");
        assert.equal(body.dueDate, "2026-12-15");
        const resolution = { ...body, id: "resolution-fixture", createdByUserId: staffId, updatedAt: "2026-12-05T08:00:00Z", confirmations: [] };
        staffMeetings[0].resolutions = [resolution];
        return route.fulfill({ status: 201, json: { data: resolution } });
      }
      if (pathname.endsWith("/resolution-fixture/confirm")) {
        assert.equal(route.request().method(), "POST");
        const resolution = staffMeetings[0].resolutions[0];
        assert.equal(route.request().postDataJSON().reviewedAt, resolution.updatedAt);
        assert.notEqual(staffId, resolution.createdByUserId);
        resolution.confirmations.push({ userId: staffId, name: "Chair Example", confirmedAt: "2026-12-05T09:00:00Z" });
        return route.fulfill({ json: { data: resolution } });
      }
      if (pathname.endsWith("/financial-transactions/share-price")) {
        if (route.request().method() === "PUT") {
          assert.equal(staffRole, "Chairperson");
          fixtureSharePrice = Number(route.request().postDataJSON().unitPrice);
          assert.equal(fixtureSharePrice, 5000);
        }
        return route.fulfill({ json: { data: { unitPrice: fixtureSharePrice } } });
      }
      if (pathname.includes("/financial-transactions/annual-deposit-policy/")) {
        const policy = route.request().method() === "PUT" ? route.request().postDataJSON() : null;
        if (policy) {
          assert.equal(staffRole, "Chairperson");
          assert.deepEqual(policy.prepaid, { price: "5000", dailyLimit: 1, overflowPurpose: "development_contribution" });
          assert.deepEqual(policy.lines, [{ purpose: "development_contribution", percentage: 100 }]);
        }
        return route.fulfill({ json: { data: { year: Number(pathname.split("/").at(-1)), policy, products: [
          { category: "shares", purpose: "share_purchase", name: "Ordinary Shares" },
          { category: "savings", purpose: "development_contribution", name: "Development" },
        ] } } });
      }
      if (pathname.endsWith("/split-cash-deposits/options")) {
        assert.equal(new URL(route.request().url()).searchParams.get("memberId"), "follow-up");
        return route.fulfill({ json: { data: { products: [
          { target: "product:savings", productId: "savings", purpose: "savings_deposit", name: "Member Savings",
            category: "savings", status: "active", eligible: true },
          { target: "product:shares", productId: "shares", purpose: "share_purchase", name: "Ordinary Shares",
            category: "shares", status: "active", eligible: true, unitPrice: 5000 },
          { target: "product:welfare", productId: "welfare", purpose: "welfare_contribution", name: "Welfare",
            category: "welfare", status: "active", eligible: true },
          { target: "product:loan", productId: "loan", purpose: "loan_repayment", name: "Development Loan",
            category: "loan", status: "active", eligible: false,
            unavailableReason: "This member has no outstanding balance for this loan product.", maximumAmount: 0 },
        ] } } });
      }
      if (pathname.endsWith("/split-cash-deposits/receipts")) {
        assert.equal(new URL(route.request().url()).searchParams.get("memberId"), "follow-up");
        return route.fulfill({ json: { data: splitCashReceipt ? [splitCashReceipt] : [] } });
      }
      if (pathname.endsWith("/split-cash-deposits/quote")) {
        const request = route.request().postDataJSON();
        assert.deepEqual(request, { memberId: "follow-up", amount: "35000", includeShare: false, allocations: [
          { target: "product:savings", amount: "25000" },
          { target: "product:shares", amount: "10000" },
        ] });
        return route.fulfill({ json: { data: {
          amount: 35000, allocated: 35000, unallocated: 0,
          allocations: [
            { target: "product:savings", purpose: "savings_deposit", name: "Member Savings", category: "savings", amount: 25000,
              shareSlots: [] },
            { target: "product:shares", purpose: "share_purchase", name: "Ordinary Shares", category: "shares", amount: 10000,
              unitPrice: 5000, shareSlots: [{ date: "2026-12-10" }, { date: "2026-12-11" }] },
          ], quoteToken: "e".repeat(64),
        } } });
      }
      if (pathname.endsWith("/split-cash-deposits") && route.request().method() === "POST") {
        const request = route.request().postDataJSON();
        assert.deepEqual({ memberId: request.memberId, amount: request.amount, includeShare: request.includeShare,
          allocations: request.allocations, quoteToken: request.quoteToken }, {
          memberId: "follow-up", amount: "35000", includeShare: false, allocations: [
          { target: "product:savings", amount: "25000" },
          { target: "product:shares", amount: "10000" },
        ], quoteToken: "e".repeat(64) });
        assert.match(request.reference, /^SPL-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{10}$/);
        splitCashReceipt = {
          reference: request.reference, receiptNo: `RCT-${request.reference}`, amount: 35000,
          createdAt: "2026-12-10T09:00:00Z", status: "posted", reversedAt: null, reversalReason: null,
        };
        return route.fulfill({ status: 201, json: { data: {
          reference: request.reference, receiptNo: `RCT-${request.reference}`, amount: 35000,
        } } });
      }
      if (/\/split-cash-deposits\/SPL-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{10}\/reversal$/.test(pathname)) {
        assert.equal(route.request().method(), "POST");
        assert.equal(route.request().postDataJSON().reason, "Allocated to the wrong products");
        assert.ok(splitCashReceipt);
        splitCashReceipt.status = "reversed";
        splitCashReceipt.reversedAt = "2026-12-10T09:05:00Z";
        splitCashReceipt.reversalReason = route.request().postDataJSON().reason;
        return route.fulfill({ status: 201, json: { data: {
          reference: splitCashReceipt.reference, receiptNo: splitCashReceipt.receiptNo, amount: 35000,
          reversedAt: splitCashReceipt.reversedAt, reversedTransactions: 2, cancelledShareSlots: 1,
        } } });
      }
      if (pathname.endsWith("/share-deposits/quote")) {
        const request = route.request().postDataJSON();
        const shares = Number(request.amount) / 5000;
        assert.equal(Number.isInteger(shares), true);
        assert.equal(request.purpose, "share_purchase");
        return route.fulfill({ json: { data: { date: "2026-12-10", purpose: "share_purchase", amount: request.amount,
          unitPrice: 5000, shareUnits: shares,
          slots: Array.from({ length: shares }, (_, index) => ({ date: `2026-12-${10 + index}` })),
          quoteToken: "f".repeat(64),
        } } });
      }
      if (pathname.endsWith("/share-deposits") && route.request().method() === "POST") {
        const request = route.request().postDataJSON();
        assert.deepEqual({ memberId: request.memberId, purpose: request.purpose, amount: request.amount,
          quoteToken: request.quoteToken }, { memberId: "m1", purpose: "share_purchase", amount: "10000",
          quoteToken: "f".repeat(64) });
        assert.match(request.reference, /^SHARE-[A-F0-9]{24}$/);
        return route.fulfill({ status: 201, json: { data: {
          reference: request.reference, receiptNo: `RCT-${request.reference}`, amount: 10000
        } } });
      }
      if (pathname.endsWith("/member-auth/share-register")) {
        const product = new URL(route.request().url()).searchParams.get("product") || "";
        const products = [{ code: "shares", name: "Ordinary Shares" }, { code: "premium", name: "Premium Shares" }];
        if (product === "shares") return route.fulfill({ json: { data: {
          month: "2026-12", unitPrice: 500, shareCount: 0, balance: 130000, legacyValue: 130000, products, productCode: product,
          openingShares: 0, openingDated: 0, bought: 0, reversed: 0, closingShares: 0, entries: [],
          openingDays: [], calendarMonths: [],
        } } });
        if (product === "premium") return route.fulfill({ json: { data: {
          month: "2026-12", unitPrice: 500, shareCount: 1, balance: 500, legacyValue: 0, products, productCode: product,
          openingShares: 0, openingDated: 0, bought: 1, reversed: 0, closingShares: 1,
          purchaseDays: [{ date: "2026-12-08", reversed: false }],
          entries: [{ date: "2026-12-08", reference: "TEST-PREMIUM-SHARE", amount: 500, units: 1, productName: "Premium Shares" }],
          openingDays: [], calendarMonths: ["2026-12"],
        } } });
        return route.fulfill({ json: { data: {
          month: "2026-12", unitPrice: 500, shareCount: 31, balance: 15500, legacyValue: 0,
          products, productCode: product,
          openingShares: 23, openingDated: 3, bought: 6, reversed: 1, closingShares: 31,
          purchaseDays: [8, 7, 5, 4, 3, 1].map((day) => ({ date: `2026-12-0${day}`, reversed: day === 7 })),
          scheduledDays: [10, 11].map((day) => ({ date: `2026-12-${day}` })),
          openingDays: [12, 13, 14].map((day, index) => ({ date: `2026-12-${day}`, reference: "OPENING-26",
            amount: 500, productName: "Ordinary Shares", sequence: 24 + index, total: 26 })),
          calendarMonths: ["2026-11", "2026-12"],
          entries: [
            { date: "2026-12-09", reference: "TEST-REV-1", amount: -500, units: -1 },
            ...[8, 7, 5, 4, 3, 1].map((day) => ({
              date: `2026-12-0${day}`, reference: `TEST-SHARE-${day}`, amount: 500, units: 1,
            })),
          ],
        } } });
      }
      if (pathname.endsWith("/member-auth/membership")) return route.fulfill({ json: { data: {
        status: "active", planName: "Member app annual access", amount: 5000, paid: 5000, balanceDue: 0, expiry: "2027-12-31",
      } } });
      if (pathname.endsWith("/member-auth/sessions/revoke-others")) {
        const revokedCount = memberSessions.filter((session) => !session.current).length;
        memberSessions = memberSessions.filter((session) => session.current);
        return route.fulfill({ json: { data: { revokedCount } } });
      }
      if (pathname.endsWith("/member-auth/sessions")) {
        if (memberSessionFailures > 0) {
          memberSessionFailures -= 1;
          return route.fulfill({ status: 503, json: { error: { message: "Session service temporarily unavailable." } } });
        }
        return route.fulfill({ json: { data: memberSessions } });
      }
      if (pathname.endsWith("/member-auth/sms/wallet")) return route.fulfill({ json: { data: { balance: 0, unitPrice: 80 } } });
      if (pathname.endsWith("/member-auth/guarantor-requests")) return route.fulfill({ json: { data: guarantees } });
      if (pathname.includes("/member-auth/guarantor-requests/")) {
        assert.fail("The web portal must not submit online guarantor decisions.");
      }
      if (pathname.endsWith("/member-auth/profile-photo")) {
        if (route.request().method() === "POST") {
          assert.match(route.request().headers()["content-type"], /^multipart\/form-data; boundary=/);
          assert.match(route.request().postData(), /name="file"; filename="member.png"/);
          photoUploaded = true;
          return route.fulfill({ status: 201, json: { data: { id: "photo" } } });
        }
        return photoUploaded ? route.fulfill({ contentType: "image/png", body: photo }) : route.fulfill({ status: 404 });
      }
      if (pathname.endsWith("/member-auth/notification-preferences")) {
        if (route.request().method() === "PUT") {
          assert.deepEqual(route.request().postDataJSON(), { channel: "push", enabled: true });
          channels.push = true;
        }
        return route.fulfill({ json: { data: channels } });
      }
      if (pathname.endsWith("/member-auth/deposit-notification-route")) {
        if (route.request().method() === "PUT") {
          assert.deepEqual(route.request().postDataJSON(), { mode: "both" });
          depositRoute.mode = "both";
        }
        return route.fulfill({ json: { data: depositRoute } });
      }
      if (pathname.endsWith("/member-auth/profile")) {
        assert.equal(route.request().method(), "PATCH");
        assert.deepEqual(route.request().postDataJSON(), { email: "after@example.test" });
        member.email = "after@example.test";
        return route.fulfill({ json: { data: member } });
      }
      if (pathname.endsWith("/member-auth/complaints")) return route.fulfill({ json: { data: complaints } });
      if (pathname.endsWith("/member-auth/mobile-complaints")) {
        assert.equal(route.request().method(), "POST");
        const dayComplaint = route.request().postDataJSON();
        assert.deepEqual(dayComplaint, { category: "loan", subject: "Payment question", description: "Please check receipt 1004.", priority: "medium" });
        complaints.push({ ...dayComplaint, status: "open", messages: [
          { visibility: "member_visible", message: "We are checking the receipt." },
          { visibility: "internal", message: "Internal fixture note." },
        ] });
        return route.fulfill({ status: 201, json: { data: complaints[0] } });
      }
      if (pathname.endsWith("/member-auth/governance-meetings")) return route.fulfill({ json: { data: [
        { title: "Annual General Meeting", meetingType: "agm", scheduledAt: "2026-12-05T13:00:00Z", minutes: "Members approved the annual report.\nNext meeting in March." },
        { title: "Special General Meeting", meetingType: "general" },
      ] } });
      if (pathname.endsWith("/member-auth/notifications")) return route.fulfill({ json: { data: [notice] } });
      if (pathname.endsWith("/member-auth/notifications/notice-1/acknowledge")) {
        assert.equal(route.request().method(), "PATCH");
        notice.readAt = "2026-12-05T06:05:00Z";
        return route.fulfill({ json: { data: notice } });
      }
      if (pathname.endsWith("/member-auth/fund-balances")) return route.fulfill({ json: { data: [
        { fundCode: "savings", productName: "Ordinary Savings", balance: 1230000 },
        { fundCode: "dev", category: "savings", productName: "Development", balance: 300000 },
        { fundCode: "school", category: "savings", productName: "School Fees", balance: 650000 },
        { fundCode: "ordinary_shares", category: "shares", productName: "Ordinary Shares", balance: 130000 },
        { fundCode: "welfare", category: "welfare", productName: "General Welfare", balance: 40000 },
      ] } });
      if (pathname.endsWith("/member-auth/statement")) {
        const query = new URL(route.request().url()).searchParams;
        const rows = [
          { description: "Deposit narration", type: "dev_contribution", fundSource: "savings", productName: "Development", credit: 1000, runningBalance: 1000, status: "posted", reference: "ST-1", postedAt: "2026-12-05T07:00:00Z" },
          { description: "Withdrawal narration", type: "withdrawal", fundSource: "savings", amount: 100, withdrawalFee: 10, status: "pending_approval", reference: "ST-2" },
        ];
        const pageNumber = Number(query.get("page"));
        return route.fulfill({ json: query.has("page")
          ? { data: [rows[pageNumber]], page: { totalPages: 2 } }
          : { data: rows } });
      }
      if (pathname.endsWith("/members/names")) return route.fulfill({ json: { data: [{ id: "m1", name: "Sample Member" }] } });
      if (pathname === "/api/v1/branches" || pathname.endsWith("/branches")) {
        if (route.request().method() === "POST") {
          const created = { id: `branch-${branchRows.length + 1}`, ...route.request().postDataJSON() };
          branchRows.push(created);
          return route.fulfill({ status: 201, json: { data: created } });
        }
        return route.fulfill({ json: { data: branchRows } });
      }
      if (pathname === "/api/v1/complaints") return route.fulfill({ json: {
        data: supportCases, page: { number: Number(new URL(route.request().url()).searchParams.get("page") || 0), size: 20, totalElements: supportCases.length, totalPages: 1 }
      } });
      if (pathname.startsWith("/api/v1/complaints/") && pathname.endsWith("/workflow")) {
        const body = route.request().postDataJSON();
        supportCases[0].status = body.action === "resolve" ? "resolved" : "in_progress";
        supportCases[0].messages.push({ senderType: "staff", senderName: "Staff Example", senderRole: "Chairperson", visibility: body.action === "internal_note" ? "internal" : "member_visible", message: body.message });
        return route.fulfill({ json: { data: supportCases[0] } });
      }
      if (pathname.endsWith("/member-dues-policy")) return route.fulfill({ json: { data: duesRates } });
      if (pathname.endsWith("/member-dues-overview")) return route.fulfill({ json: { data: [
        { fullName: "Paid Example", membershipNo: "EX-PAID", status: "paid", amount: 15000 },
        { fullName: "Pending Example", membershipNo: "EX-PENDING", status: "pending", amount: 15000 },
        { fullName: "No Record Example", membershipNo: "EX-NONE" },
      ] } });
      if (pathname.endsWith("/members/follow-up")) {
        if (route.request().method() === "PATCH") {
          const body = route.request().postDataJSON();
          assert.equal(body.branchId, "branch-1");
          assert.equal(body.email, "fixture@example.test");
          assert.equal(body.status, undefined);
          assert.equal(body.kycStatus, undefined);
          Object.assign(followUpMember, body);
        }
        return route.fulfill({ json: { data: followUpMember } });
      }
      if (pathname.endsWith("/follow-up/sacco-dues")) return route.fulfill({ json: { data: [
        { id: "paid-dues", year: 2026, frequency: "annual", amount: 15000, paymentMethod: "cash", status: "paid", receipt: "DUE-100", paidAt: "2026-12-05T09:00:00Z" },
        { id: "pending-dues", year: 2025, frequency: "annual", amount: 12000, paymentMethod: "mobile_money", status: "pending" }
      ] } });
      if (pathname.endsWith("/follow-up/documents")) return route.fulfill({ json: { data: [followUpEvidence] } });
      if (pathname.endsWith("/follow-up/documents/evidence-1/verification")) {
        const body = route.request().postDataJSON();
        assert.deepEqual(body, { status: "verified", reason: "", verificationMethod: "manual", presenceMethod: "in_person",
          consentConfirmed: true, originalDocumentSeen: true, identityDetailsMatch: true, photoMatch: true });
        followUpEvidence.verificationStatus = "verified";
        return route.fulfill({ json: { data: followUpEvidence } });
      }
      if (pathname.endsWith("/follow-up/kyc-status")) {
        const body = route.request().postDataJSON();
        assert.deepEqual(body, { status: "verified", reason: "", verificationMethod: "manual", presenceMethod: "in_person",
          consentConfirmed: true, originalDocumentSeen: true, identityDetailsMatch: true, photoMatch: true, independentReviewConfirmed: true });
        followUpMember.kycStatus = "verified";
        return route.fulfill({ json: { data: followUpMember } });
      }
      if (pathname.endsWith("/members/new-member/sacco-dues")) {
        assert.equal(staffRole, "Secretary");
        if (route.request().method() === "GET") return route.fulfill({ json: { data: [] } });
        assert.deepEqual(route.request().postDataJSON(), { method: "cash", cashAmount: "15000" });
        return route.fulfill({ json: { data: { amount: 15000, status: "paid", receipt: "RCT-EX-DUES-AUTO" } } });
      }
      if (pathname.endsWith("/member-auth/sacco-dues")) return route.fulfill({ json: { data: [
        { id: "dues-fixture", year: 2026, frequency: "annual", amount: 15000, paymentMethod: "mobile_money", status: "pending" }
      ] } });
      if (pathname.endsWith("/sacco-dues/dues-fixture/payment-requests")) {
        assert.deepEqual(route.request().postDataJSON(), { network: "mtn", phone: "0700940858" });
        return route.fulfill({ json: { data: { checkoutPrompt: "Check your phone for the fixture prompt." } } });
      }
      if (pathname.endsWith("/member-dues-policy/2027")) {
        assert.equal(staffRole, "Chairperson");
        assert.equal(route.request().method(), "PUT");
        const body = route.request().postDataJSON();
        assert.deepEqual(body, { frequency: "once", newMemberAmount: "15000", continuingMemberAmount: "8000" });
        const rate = { year: 2027, ...body };
        duesRates.push(rate);
        return route.fulfill({ json: { data: rate } });
      }
      if (pathname.endsWith("/members")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          assert.equal(body.fullName, "Registration Example");
          assert.equal(body.gender, "female");
          assert.equal(body.phone, "+256700940858");
          assert.equal(body.branchId, "branch-1");
          assert.equal(body.nationalId, "");
          const member = { id: "new-member", fullName: body.fullName, membershipNo: "EX-0001", status: "pending_approval" };
          registeredMembers.push(member);
          return route.fulfill({ status: 201, json: { data: member } });
        }
        const memberUrl = new URL(route.request().url());
        const query = memberUrl.searchParams.get("search") || "";
        const pageNumber = Number(memberUrl.searchParams.get("page") || 0);
        const pageSize = Number(memberUrl.searchParams.get("size") || 20);
        const sort = memberUrl.searchParams.get("sort") || "membershipNo";
        const direction = memberUrl.searchParams.get("direction") || "asc";
        memberListRequests.push({ query, pageNumber, pageSize, sort, direction });
        const officialRegisterMembers = ["Treasurer", "Chairperson", "Secretary"].includes(staffRole)
          ? [...financialRegisterMembers, ...registeredMembers]
          : registeredMembers;
        let matches = query === "EX-0010" ? [followUpMember]
          : officialRegisterMembers
            .filter((entry) => `${entry.fullName} ${entry.membershipNo}`.toLowerCase().includes(query.toLowerCase()));
        matches = [...matches].sort((left, right) => String(left[sort] ?? "").localeCompare(String(right[sort] ?? "")));
        if (direction === "desc") matches.reverse();
        const totalPages = matches.length ? Math.ceil(matches.length / pageSize) : 0;
        return route.fulfill({ json: {
          data: matches.slice(pageNumber * pageSize, (pageNumber + 1) * pageSize),
          page: { number: pageNumber, size: pageSize, totalElements: matches.length, totalPages },
        } });
      }
      if (pathname.endsWith("/loans/follow-up")) return route.fulfill({ json: { data: [
        { overdue: true, partiallyPaid: true, loan: { memberId: "m1", product: "Overdue development loan", balance: 5000, arrearsAmount: 1000, repaymentTotal: 1000 } },
        { dueSoon: true, loan: { memberId: "m1", product: "Upcoming loan", balance: 3000 } },
      ] } });
      if (pathname.endsWith("/loans/repayment-receipts")) {
        assert.equal(new URL(route.request().url()).searchParams.get("reference"), "1004");
        return route.fulfill({ json: { data: [{ reference: "1004", memberId: "m1", amount: 166500, channel: "cash", status: "posted", receivedAt: "2026-11-24T00:00:00Z" }] } });
      }
      if (pathname.endsWith("/withdrawals/preview")) return route.fulfill({ json: { data: [
        { memberId: "m1", membershipNo: "TEST-001", memberName: "Sample Member", savingsBalance: 5000, sharesBalance: 1000, welfareBalance: 500, maximumWithdrawal: 4900, fee: 100, totalDebit: 5000, products: [{ code: "dev", name: "Development", amount: 5000 }] },
        { memberId: "m2", membershipNo: "TEST-002", memberName: "Ineligible Member", maximumWithdrawal: 0, fee: 0, totalDebit: 0 },
      ] } });
      if (pathname.endsWith("/withdrawals/bulk")) {
        assert.deepEqual(route.request().postDataJSON(), { authorizationReference: "REG-001", channel: "bank", expectedAmounts: { m1: 4900 }, expectedFees: { m1: 100 } });
        return route.fulfill({ json: {} });
      }
      if (pathname.includes("/treasury/daily-closing")) {
        if (route.request().method() === "POST") {
          const body = route.request().postDataJSON();
          if (pathname.endsWith("/review")) {
            assert.equal(body.closingId, closing.id);
            closing.reviewedAt = "2026-12-05T06:00:00Z";
          } else {
            assert.equal(body.ledgerMarker, "fixture-ledger");
            assert.equal(body.actualCash, "201000");
            closing = { id: "fixture-count", actual: 201000 };
          }
        }
        return route.fulfill({ json: {
          opening: 200000, receipts: 1000, payouts: 0, expected: 201000,
          ledgerMarker: "fixture-ledger", closing, variance: 0,
        } });
      }
      if (pathname.endsWith("/loans/portfolio-summary")) return route.fulfill({ json: { data: {
        openCount: 21, disbursedOpen: 210000000, outstandingOpen: 168000000, arrearsCount: 4, arrearsAmount: 2000000,
      } } });
      const activeLoan = {
        id: "active-development-loan", memberId: "m1", memberName: "Sample Member", membershipNo: "TEST-001",
        applicationNo: "LN-ABCDE12345",
        product: "Development Loan", amount: 10000000, balance: 8000000, repaymentTotal: 3000000, totalPayable: 11000000,
        monthlyInstallment: 1833333, interestRate: 10, interestAmount: 1000000, chargeFee: 0, repaymentMonths: 6,
        scheduledInstallments: 6, paidInstallments: 1, arrearsInstallments: 1, arrearsAmount: 500000,
        oldestArrearsDays: 12, nextDueDate: "2026-12-20", disbursedAt: "2026-11-17T00:00:00Z",
        status: "overdue", purpose: "Business expansion", channel: "cash",
      };
      const closedLoan = {
        ...activeLoan,
        id: "closed-development-loan",
        balance: 0,
        repaymentTotal: 11000000,
        paidInstallments: 6,
        arrearsInstallments: 0,
        arrearsAmount: 0,
        oldestArrearsDays: 0,
        nextDueDate: null,
        status: "paid",
        updatedAt: "2026-12-16T12:00:00Z",
      };
      if (pathname.endsWith("/loans")) {
        const loanUrl = new URL(route.request().url());
        const pageNumber = Number(loanUrl.searchParams.get("page") || 0);
        const pageSize = Number(loanUrl.searchParams.get("size") || 20);
        const query = loanUrl.searchParams.get("search") || "";
        const sort = loanUrl.searchParams.get("sort") || "balance";
        const direction = loanUrl.searchParams.get("direction") || "desc";
        const status = loanUrl.searchParams.get("status");
        assert.ok(["open", "paid"].includes(status));
        loanListRequests.push({ query, pageNumber, pageSize, sort, direction, status });
        const closed = status === "paid";
        return route.fulfill({ json: {
          data: [closed ? closedLoan : activeLoan],
          page: { number: pageNumber, size: pageSize, totalElements: closed || query ? 1 : 21,
            totalPages: closed || query ? 1 : 2 },
        } });
      }
      const loan = { id: "member-development-loan", applicationNo: "LN-MEMBE00001", product: "Development Loan", amount: 150000, balance: 0, disbursedAt: "2026-11-17", status: "paid" };
      const payload = pathname.endsWith("/me")
        ? { member, user: { id: staffId, fullName: "Staff Example" }, tenant: { id: "fixture", name: "Example SACCO" }, roleNames: [staffRole], permissionIds: kind === "staff" ? ["members:view", ...(staffLoanAccess ? ["loans:view"] : []), ...(staffTransactionViewAccess ? ["transactions:view"] : []), ...(staffAccountingViewAccess ? ["accounting:view"] : []), ...(staffAccountingPostAccess ? ["accounting:post"] : []), "governance:view", "governance:manage", "notifications:sms-manage", ...(staffRole === "Secretary" ? ["members:create", "members:approve"] : []), ...(staffRole === "Chairperson" ? ["sacco-profile:manage", "complaints:view", "complaints:manage", "complaints:route", "users:view", "users:create", "roles:view", "roles:create"] : []), ...(staffRole === "Treasurer" ? [...(staffTransactionCreateAccess ? ["transactions:create"] : []), "transactions:approve", "loans:create"] : [])] : [], balances: {} }
        : pathname.endsWith("/mobile-dashboard") ? { loans: [{ ...loan, balance: 45000 },
          { id: "active-loan", product: "Emergency Loan", amount: 30000, balance: 12000, status: "active" }],
          balances: { savings: 1230000, shares: 130000, welfare: 40000, availableSavings: 1220000, savingsHold: 10000 } }
        : [];
      return route.fulfill({ json: payload });
    });
    await page.goto(`${origin}/portal/`);

    if (role === "Chairperson") {
      await page.getByRole("heading", { name: "Set up your SACCO" }).waitFor();
      await page.getByRole("heading", { name: "Fund sources" }).waitFor();
      await verifyLightWorkspace(page, 1280);
      await verifyLightWorkspace(page, width);
      await page.getByRole("button", { name: "Continue", exact: true }).click();
      await page.getByRole("heading", { name: "Withdrawal fees" }).waitFor();
      assert.equal(await page.getByRole("heading", { name: "Fund products" }).count(), 0);
      assert.equal(await page.getByRole("heading", { name: "Loan products" }).count(), 0);
      await page.getByRole("combobox", { name: "Fee method" }).selectOption("none");
      await page.getByRole("button", { name: "Save withdrawal fees" }).click();
      await page.getByRole("heading", { name: "Withdrawal window" }).waitFor();
      await page.reload();
      await page.getByRole("heading", { name: "Set up your SACCO" }).waitFor();
      await page.getByRole("heading", { name: "Withdrawal window" }).waitFor();
      assert.equal(await page.getByRole("heading", { name: "Fund sources" }).count(), 0);
      await page.getByRole("button", { name: "Save withdrawal window" }).click();
      await page.getByLabel("Default loan charge (UGX)").fill("0");
      await page.getByRole("button", { name: "Save loan charge" }).click();
      await page.getByRole("button", { name: "Finish setup" }).click();
      await page.getByRole("heading", { name: "Welcome, Staff" }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.reload();
      await page.getByRole("heading", { name: "Welcome, Staff" }).waitFor();
      await page.getByRole("button", { name: "Settings", exact: true }).click();
      await page.getByRole("tab", { name: "Loan products Optional", exact: true }).click();
      await page.getByText("General Loan GENERAL_LOAN", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Add loan product", exact: true }).waitFor();
      await page.getByRole("tab", { name: "Share price Not set", exact: true }).click();
      await page.getByLabel("Single share value (UGX)").fill("5000");
      await page.getByRole("button", { name: "Save share price" }).click();
      await page.getByText("Share price saved.", { exact: true }).waitFor();
      await page.getByRole("tab", { name: "Annual deposit split Not set", exact: true }).click();
      await page.locator('#annualDepositForm select[name="sharePurpose"]').selectOption("share_purchase");
      await page.getByLabel("Allow deposits to prepay future share dates").check();
      await page.getByLabel("Share price (UGX)").fill("5000");
      await page.locator('#annualDepositForm select[name="overflowPurpose"]').selectOption("development_contribution");
      await page.getByRole("button", { name: "Save annual deposit split" }).click();
      await page.getByText("Annual deposit split saved.", { exact: true }).waitFor();
    }
    if (kind === "member") {
      const overviewCards = page.locator(".member-overview-cards .metric-card");
      await overviewCards.first().waitFor();
      assert.deepEqual(await overviewCards.locator("span").allTextContents(), ["Savings", "Shares", "Welfare", "Loan balance"]);
      await page.getByRole("tabpanel", { name: "Savings" }).getByText("Development", { exact: true }).waitFor();
      await page.getByRole("tab", { name: "Shares" }).click();
      const passbook = page.locator("#memberShareRegister .share-passbook");
      await passbook.getByText("31 recorded shares", { exact: true }).waitFor();
      await passbook.getByText("TEST-SHARE-1", { exact: true }).waitFor();
      assert.equal(await passbook.getByRole("img", { name: "One share bought" }).count(), 6);
      assert.equal(await passbook.getByRole("img", { name: "One share reversed" }).count(), 1);
      const calendar = page.getByRole("table", { name: "Daily share calendar for December 2026" });
      assert.equal(await calendar.getByRole("img", { name: "Posted share purchase" }).count(), 5);
      assert.equal(await calendar.getByRole("img", { name: "Scheduled share purchase" }).count(), 2);
      assert.equal(await calendar.getByRole("img", { name: "Dated opening share" }).count(), 3);
      const boughtBox = calendar.locator('td:has(time[datetime="2026-12-08"])');
      const emptyBox = calendar.locator('td:has(time[datetime="2026-12-06"])');
      assert.equal(await boughtBox.getByRole("img", { name: "Posted share purchase" }).innerText(), "✓");
      assert.equal(await emptyBox.getByRole("img").count(), 0);
      assert.equal(await passbook.locator(".share-passbook-grid .share-passbook-slot.share-passbook-mark").count(), 10);
      assert.equal(await passbook.getByRole("region", { name: "Opening shares" }).count(), 0);
      assert.equal(await passbook.getByRole("img", { name: "One opening share dated" }).count(), 3);
      const shareMonths = passbook.getByRole("navigation", { name: "Months containing share dates" });
      await shareMonths.getByRole("button", { name: "November 2026" }).waitFor();
      await shareMonths.getByRole("button", { name: "December 2026" }).waitFor();
      assert.equal(await calendar.locator('td:has(time[datetime="2026-12-07"])').getByRole("img", { name: "Reversed share purchase" }).count(), 1);
      if (process.env.PORTAL_SHARE_PREVIEW) {
        await passbook.screenshot({ path: `${process.env.PORTAL_SHARE_PREVIEW}/share-passbook-${width}.png` });
      }
      await passbook.getByLabel("Share product").selectOption("premium");
      await passbook.getByText("TEST-PREMIUM-SHARE", { exact: true }).waitFor();
      assert.equal(await calendar.getByRole("img", { name: "Posted share purchase" }).count(), 1);
      assert.equal(await passbook.getByRole("region", { name: "Opening shares" }).count(), 0);
      assert.equal(await passbook.getByText("TEST-SHARE-1", { exact: true }).count(), 0);
      await passbook.getByLabel("Share product").selectOption("shares");
      await passbook.getByText("Share count unverified", { exact: true }).waitFor();
      await passbook.getByText(/130,000.*earlier balances/).waitFor();
      await passbook.getByText("Recorded shares carried forward", { exact: true }).waitFor();
      await page.getByRole("tab", { name: "Welfare" }).click();
      await page.getByRole("tabpanel", { name: "Welfare" }).getByText("General Welfare", { exact: true }).waitFor();
      await page.getByRole("tab", { name: "Loans" }).click();
      await page.getByRole("tabpanel", { name: "Loans" }).getByRole("heading", { name: "Emergency Loan" }).waitFor();
      await page.getByRole("heading", { name: "Welcome, Member" }).waitFor();
      assert.equal(await page.locator("#viewTitle").evaluate((heading) => getComputedStyle(heading).outlineStyle), "none");
      assert.equal(await page.getByRole("button", { name: "Purchase my subscription" }).isEnabled(), false);
      await page.getByRole("heading", { name: "Payment protection" }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      if (width === 1440) {
        const rail = await page.locator(".side-card").boundingBox();
        const workspace = await page.locator(".workspace").boundingBox();
        assert.equal(rail.width, 220);
        assert.equal(workspace.x, 220);
        await page.getByText("Member Example", { exact: true }).first().waitFor();
      }
      await page.getByRole("button", { name: "Buy SMS credits for myself" }).click();
      await page.getByRole("dialog").waitFor();
      await page.getByRole("button", { name: "Cancel", exact: true }).click();
      await page.getByRole("button", { name: "Subscriptions", exact: true }).click();
      await page.getByRole("button", { name: "Pay SACCO dues", exact: true }).click();
      const duesDialog = page.locator("#accountDialog");
      await duesDialog.getByLabel("Mobile-money phone", { exact: true }).fill("0700940858");
      await duesDialog.getByRole("button", { name: "Request mobile-money payment", exact: true }).click();
      await page.getByText("Check your phone for the fixture prompt.", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Payments", exact: true }).click();
      const pay = page.getByRole("button", { name: "Make payment", exact: true });
      await pay.waitFor();
      assert.equal(await pay.isEnabled(), false);
      await page.getByRole("button", { name: "Overview", exact: true }).click();
      await page.getByRole("button", { name: "Payments", exact: true }).click();
      const paymentForm = page.locator("#memberPaymentForm");
      await paymentForm.locator('[name="provider"]').selectOption("mtn");
      await paymentForm.getByLabel("Mobile-money phone").fill("0772123456");
      await paymentForm.locator('[name="category"]').selectOption("savings");
      await paymentForm.locator('[name="target"]').selectOption("development_contribution");
      await paymentForm.getByLabel("Amount (UGX)").fill("5000");
      await pay.click();
      await page.getByText("Payment request sent. Check your phone.").waitFor();
      await page.locator("#memberPaymentHistory").getByText(/Posted to your account/).waitFor();
      await paymentForm.locator('[name="category"]').selectOption("loan_repayment");
      await paymentForm.locator('[name="target"]').selectOption("active-loan");
      await paymentForm.getByText(/Outstanding balance.*12,000/).waitFor();
      assert.equal(await paymentForm.getByLabel("Amount (UGX)").getAttribute("max"), "12000");
      assert.equal(await paymentForm.getByLabel("Amount (UGX)").getAttribute("min"), "500");
      await paymentForm.getByLabel("Amount (UGX)").fill("499");
      assert.equal(await paymentForm.getByLabel("Amount (UGX)").evaluate((input) => input.checkValidity()), false);
      await paymentForm.getByLabel("Amount (UGX)").fill("3000");
      await pay.click();
      await page.locator("#memberPaymentHistory").getByText(/Provider confirmed/).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    }
    const assertSaccoFinancialOverview = async () => {
      const overview = page.getByRole("region", { name: "SACCO financial overview" });
      await overview.getByText("Total savings", { exact: true }).waitFor();
      assert.deepEqual(await overview.locator(".metric-card > span").allTextContents(), [
        "Total savings", "Total shares", "Total welfare", "Members", "Loan balance", "Platform amount due",
      ]);
      await overview.getByText(/12,500,000/).waitFor();
      await overview.getByText("Male 18 · Female 20 · Not specified 2", { exact: true }).waitFor();
      await overview.getByText(/750,000/).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    };
    if (kind === "staff") {
      await page.getByRole("button", { name: "Overview", exact: true }).click();
      await assertSaccoFinancialOverview();
    }
    await page.getByRole("button", { name: "Loans", exact: true }).click();
    await page.getByText(kind === "staff" ? "LN-ABCDE12345 · TEST-001 · Development Loan" : "Development Loan", { exact: true }).waitFor();
    assert.equal(await page.locator("body").evaluate((body) => getComputedStyle(body).colorScheme), "light");
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    if (kind === "staff") {
      await page.getByRole("heading", { name: "Loan register" }).waitFor();
      await page.getByText("Sample Member", { exact: true }).waitFor();
      await page.getByText("LN-ABCDE12345 · TEST-001 · Development Loan", { exact: true }).waitFor();
      assert.doesNotMatch(await page.locator("body").innerText(), /active-development-loan/);
      await page.getByText("Outstanding balance", { exact: true }).first().waitFor();
      const activeLoanRow = page.getByRole("row").filter({ hasText: "Sample Member" });
      await activeLoanRow.getByText(/10,000,000/).waitFor();
      await activeLoanRow.getByText(/8,000,000/).waitFor();
      await activeLoanRow.getByText(/3,000,000/).waitFor();
      await activeLoanRow.getByText("Details", { exact: true }).click();
      await activeLoanRow.getByText("Business expansion", { exact: true }).waitFor();
      const loanFilters = page.locator("#staffLoanSearch");
      await loanFilters.getByLabel("Find a loan").fill("Sample Member");
      await loanFilters.getByLabel("Sort by").selectOption("amount");
      await loanFilters.getByLabel("Order").selectOption("asc");
      await loanFilters.getByLabel("Loans per page").selectOption("50");
      await loanFilters.getByRole("button", { name: "Search", exact: true }).click();
      await page.getByText("1–1 of 1 active loans", { exact: true }).waitFor();
      assert.deepEqual(loanListRequests.at(-1), {
        query: "Sample Member", pageNumber: 0, pageSize: 50, sort: "amount", direction: "asc", status: "open",
      });
      await loanFilters.getByLabel("Loan status").selectOption("closed");
      await page.getByText("1–1 of 1 closed loans", { exact: true }).waitFor();
      const closedLoanRow = page.getByRole("row").filter({ hasText: "Sample Member" });
      await closedLoanRow.getByText("Paid", { exact: true }).waitFor();
      await closedLoanRow.getByText("16 Dec 2026", { exact: true }).first().waitFor();
      assert.deepEqual(loanListRequests.at(-1), {
        query: "Sample Member", pageNumber: 0, pageSize: 50, sort: "amount", direction: "asc", status: "paid",
      });
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Meetings", exact: true }).click();
      await page.getByRole("button", { name: "New meeting", exact: true }).click();
      const meeting = page.locator("#accountDialog");
      await meeting.getByLabel("Meeting title").fill("Sample AGM");
      await meeting.getByLabel("Meeting type").selectOption("agm");
      await meeting.getByLabel("Scheduled time (Kampala)").fill("2026-12-05T10:00");
      await meeting.getByLabel("Meeting chairperson").selectOption("m1");
      await meeting.getByLabel("Attendance and minutes").fill("Attendance: 5");
      await meeting.getByRole("button", { name: "Save meeting" }).click();
      await page.getByRole("heading", { name: "Sample AGM" }).waitFor();
      await page.getByRole("button", { name: "Edit meeting" }).click();
      await meeting.getByLabel("Status").selectOption("completed");
      await meeting.getByLabel("Scheduled time (Kampala)").fill("2099-12-05T10:00");
      await meeting.getByRole("button", { name: "Save meeting" }).click();
      await meeting.getByText("A meeting can be completed once its scheduled time has arrived.", { exact: true }).waitFor();
      await meeting.getByLabel("Scheduled time (Kampala)").fill("2026-12-05T10:00");
      await meeting.getByLabel("Attendance and minutes").fill("Attendance: 5\nMinutes: annual report reviewed\n2) Next meeting in March");
      await meeting.getByRole("button", { name: "Save meeting" }).click();
      await page.locator("#workspaceContent").getByText("Completed", { exact: true }).waitFor();
      const notes = page.locator("details.meeting-notes");
      assert.equal(await notes.getByText("Attendance: 5", { exact: true }).isVisible(), false);
      await notes.getByText("Attendance and minutes", { exact: true }).click();
      await notes.getByText("Attendance: 5", { exact: true }).waitFor();
      assert.deepEqual(await notes.locator("ol li").allTextContents(), ["annual report reviewed", "Next meeting in March"]);
      await page.getByRole("button", { name: "Add resolution" }).click();
      await meeting.getByLabel("Resolution title").fill("Adopt annual report");
      await meeting.getByLabel("Decision").fill("The committee adopted the annual report.");
      await meeting.getByLabel("Responsible person").fill("Secretary");
      await meeting.getByLabel("Due date").fill("2026-12-15");
      await meeting.getByRole("button", { name: "Save resolution" }).click();
      await page.getByText("Awaiting committee confirmation", { exact: true }).waitFor();
      await page.getByRole("region", { name: "Resolutions" }).getByText("The committee adopted the annual report.").waitFor();
      await page.getByRole("region", { name: "Resolutions" }).getByText(/Due 15 Dec 2026/).waitFor();
      await page.getByRole("button", { name: "Record attendance" }).click();
      await meeting.locator('select[name="m1"]').selectOption("present");
      await meeting.getByRole("button", { name: "Save attendance" }).click();
      await page.getByText("Attendance saved.", { exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Confirm resolution", exact: true }).count(), 0);
      await page.getByRole("button", { name: "Members", exact: true }).click();
      await page.getByText("Only the currently assigned Secretary can register a new member.", { exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Register member", exact: true }).count(), 0);
      if (role === "Chairperson") {
        assert.equal(await page.getByRole("button", { name: "Record dues", exact: true }).count(), 0);
        assert.equal(await page.locator('[data-view="collections"]').isHidden(), true);
        assert.equal(await page.locator('[data-view="bulk-withdrawals"]').isHidden(), true);
      }
      if (["Treasurer", "Chairperson"].includes(role)) {
        const account = page.getByRole("region", { name: "Sample Member account summary" });
        await account.getByRole("heading", { name: "Summary account" }).waitFor();
        for (const name of ["Savings", "Shares", "Welfare", "Loan balance"]) {
          await account.getByText(name, { exact: true }).waitFor();
          await account.getByRole("button", {
            name: `View ${name} transactions for Sample Member`, exact: true,
          }).waitFor();
        }
        for (const amount of ["450,000", "125,000", "35,000", "80,000"]) {
          await account.getByText(new RegExp(amount)).waitFor();
        }
        await account.getByRole("button", { name: "View Savings transactions for Sample Member", exact: true }).click();
        await page.getByRole("heading", { name: "Sample Member · TEST-001" }).waitFor();
        await page.getByRole("heading", { name: "Savings transactions", exact: true }).waitFor();
        await page.locator("#auditEntries").getByText("DEV-AUDIT", { exact: false }).waitFor();
        await page.locator("#auditEntries").getByText("SCHOOL-AUDIT", { exact: false }).waitFor();
        assert.equal(await page.locator("#auditEntries").getByText("SHARE-AUDIT", { exact: false }).count(), 0);
        await page.getByRole("button", { name: "Back to member register", exact: true }).click();
        await page.getByRole("heading", { name: "Member register" }).waitFor();
        await account.getByRole("button", { name: "View Loan balance transactions for Sample Member", exact: true }).click();
        await page.getByRole("heading", { name: "Loan transactions", exact: true }).waitFor();
        await page.getByRole("heading", { name: "Loan accounts", exact: true }).waitFor();
        await page.getByText("Emergency Loan", { exact: true }).first().waitFor();
        await page.locator("#auditEntries").getByText("RCT-LOAN-PAY-FIXTURE", { exact: false }).waitFor();
        await page.locator("#auditEntries").getByText("Loan disbursed", { exact: false }).waitFor();
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
        await page.getByRole("button", { name: "Back to member register", exact: true }).click();
        await page.getByRole("heading", { name: "Member register" }).waitFor();
        const guarantees = account.getByRole("region", { name: "Sample Member loan guarantees" });
        await guarantees.getByRole("heading", { name: "Loan guarantees" }).waitFor();
        await guarantees.getByText("Borrower Example", { exact: true }).waitFor();
        await guarantees.getByText("TEST-099 · Development Loan", { exact: true }).waitFor();
        await guarantees.getByText(/10,000,000/).waitFor();
        await guarantees.getByText(/2,500,000/).first().waitFor();
        await guarantees.getByText(/7,500,000/).first().waitFor();
        const largeAccount = page.getByRole("region", { name: "Member 002 account summary" });
        assert.equal(await largeAccount.getByText(/10,000,000/).count(), 4);
        await page.getByText("1–20 of 45 members", { exact: true }).waitFor();
        await page.getByText("Page 1 of 3", { exact: true }).waitFor();
        const memberPager = page.getByRole("navigation", { name: "Member register pages" });
        await memberPager.getByLabel("Go to page").fill("3");
        await memberPager.getByRole("button", { name: "Go", exact: true }).click();
        await page.getByText("41–45 of 45 members", { exact: true }).waitFor();
        await page.getByText("Page 3 of 3", { exact: true }).waitFor();
        assert.deepEqual(memberListRequests.at(-1), {
          query: "", pageNumber: 2, pageSize: 20, sort: "membershipNo", direction: "asc",
        });
        const memberFilters = page.locator("#staffMemberSearch");
        await memberFilters.getByLabel("Sort by").selectOption("fullName");
        await memberFilters.getByLabel("Order").selectOption("desc");
        await memberFilters.getByLabel("Members per page").selectOption("50");
        await memberFilters.getByRole("button", { name: "Search", exact: true }).click();
        await page.getByText("1–45 of 45 members", { exact: true }).waitFor();
        await page.getByText("Page 1 of 1", { exact: true }).waitFor();
        assert.deepEqual(memberListRequests.at(-1), {
          query: "", pageNumber: 0, pageSize: 50, sort: "fullName", direction: "desc",
        });
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      }
      staffRole = "Secretary";
      await page.reload();
      await page.getByRole("button", { name: "Overview", exact: true }).click();
      await assertSaccoFinancialOverview();
      assert.equal(await page.locator('[data-view="collections"]').isHidden(), true);
      assert.equal(await page.locator('[data-view="bulk-withdrawals"]').isHidden(), true);
      await page.getByRole("button", { name: "Member dues", exact: true }).click();
      await page.getByText("No member dues rates have been set.", { exact: true }).waitFor();
      const duesOverview = page.locator("#duesOverviewRows");
      await duesOverview.getByText(/EX-NONE/).waitFor();
      await page.getByRole("combobox", { name: "Dues status" }).selectOption("paid");
      await page.getByRole("button", { name: "Apply dues filters" }).click();
      await duesOverview.getByText(/EX-PAID/).waitFor();
      assert.equal(await duesOverview.getByText(/EX-PENDING|EX-NONE/).count(), 0);
      assert.equal(await page.getByRole("button", { name: "Set yearly rates" }).count(), 0);
      await page.getByRole("button", { name: "Members", exact: true }).click();
      const secretaryAccount = page.getByRole("region", { name: "Sample Member account summary" });
      await secretaryAccount.getByRole("heading", { name: "Summary account" }).waitFor();
      for (const name of ["Savings", "Shares", "Welfare", "Loan balance"]) {
        await secretaryAccount.getByText(name, { exact: true }).waitFor();
        await secretaryAccount.getByRole("button", {
          name: `View ${name} transactions for Sample Member`, exact: true,
        }).waitFor();
      }
      for (const amount of ["450,000", "125,000", "35,000", "80,000"]) {
        await secretaryAccount.getByText(new RegExp(amount)).waitFor();
      }
      await secretaryAccount.getByRole("button", { name: "View Savings transactions for Sample Member", exact: true }).click();
      await page.getByRole("heading", { name: "Savings transactions", exact: true }).waitFor();
      await page.locator("#auditEntries").getByText("DEV-AUDIT", { exact: false }).waitFor();
      await page.getByRole("button", { name: "Back to member register", exact: true }).click();
      await page.getByRole("heading", { name: "Member register" }).waitFor();
      await page.getByRole("button", { name: "Register member", exact: true }).click();
      await meeting.getByLabel("Full name", { exact: true }).fill("Registration Example");
      await meeting.locator('select[name="gender"]').selectOption("female");
      await meeting.getByLabel("Telephone", { exact: true }).fill("0700 940858");
      await meeting.getByRole("button", { name: "Save registration", exact: true }).click();
      await page.getByText("Registered EX-0001. Approval is pending.", { exact: true }).waitFor();
      await page.getByText("Registration Example", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Record dues", exact: true }).click();
      await page.getByText(/Chairperson needs to set the .* SACCO dues rates first/).waitFor();
      duesRates.push({ year: Number(new Intl.DateTimeFormat("en-UG", { year: "numeric", timeZone: "Africa/Kampala" }).format()),
        frequency: "annual", newMemberAmount: 15000, continuingMemberAmount: 15000 });
      await page.getByRole("button", { name: "Record dues", exact: true }).click();
      await meeting.locator('select[name="method"]').selectOption("cash");
      await meeting.getByLabel("Cash received (UGX)", { exact: true }).fill("15000");
      await meeting.getByText("The receipt number is generated automatically after saving.", { exact: true }).waitFor();
      await meeting.getByRole("button", { name: "Save dues choice", exact: true }).click();
      await page.getByText(/Cash receipt RCT-EX-DUES-AUTO recorded/).waitFor();
      await page.getByLabel("Find a member").fill("EX-0010");
      await page.locator("#staffMemberSearch").getByRole("button", { name: "Search" }).click();
      await page.getByRole("button", { name: "Open member record" }).click();
      await page.getByRole("heading", { name: "Follow-up Example · EX-0010" }).waitFor();
      await page.getByText(/Receipt DUE-100.*5 Dec 2026/).waitFor();
      await page.getByLabel("Email address").fill("fixture@example.test");
      await page.getByRole("button", { name: "Save member details" }).click();
      await page.getByText("Member details saved.").waitFor();
      await page.getByRole("button", { name: "Review evidence" }).click();
      await meeting.getByRole("combobox", { name: "Decision" }).selectOption("verified");
      await meeting.getByRole("combobox", { name: "How the member was present" }).selectOption("in_person");
      for (const check of await meeting.getByRole("checkbox").all()) await check.check();
      await meeting.getByRole("button", { name: "Save evidence review" }).click();
      await page.getByText("Evidence review saved.").waitFor();
      await page.getByRole("button", { name: "Record KYC decision" }).click();
      await meeting.getByRole("combobox", { name: "Decision" }).selectOption("verified");
      await meeting.getByRole("combobox", { name: "How the member was present" }).selectOption("in_person");
      for (const check of await meeting.getByRole("checkbox").all()) await check.check();
      await meeting.getByRole("button", { name: "Save KYC decision" }).click();
      await page.getByText("KYC decision saved.").waitFor();
      await page.getByRole("button", { name: "Back to member register" }).click();
      assert.equal(await page.getByLabel("Find a member").inputValue(), "EX-0010");
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Meetings", exact: true }).click();
      await page.getByRole("heading", { name: "Adopt annual report" }).waitFor();
      assert.equal(await page.locator("body").evaluate((body) => getComputedStyle(body).colorScheme), "light");
      assert.equal(await page.locator(".side-card").evaluate((menu) => getComputedStyle(menu).backgroundColor), "rgb(20, 40, 32)");
      await page.locator(".side-card").getByText("Example SACCO", { exact: true }).waitFor();
      await page.locator(".side-card").getByText("Secretary workspace", { exact: true }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Submit minutes for review" }).click();
      await meeting.getByRole("button", { name: "Submit minutes", exact: true }).click();
      await page.getByText("Minutes sent for review.", { exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Edit meeting" }).count(), 0);
      staffMeetings.push({ id: "upcoming", title: "Upcoming AGM", meetingType: "agm", status: "scheduled", scheduledAt: new Date(+reminderTime + 86400000).toISOString() });
      await page.getByRole("button", { name: "Refresh", exact: true }).click();
      await page.getByRole("button", { name: "Schedule reminder", exact: true }).click();
      const reminderBody = meeting.getByRole("textbox", { name: "Message", exact: true });
      const smsCount = meeting.locator("#reminderSmsCount");
      await reminderBody.fill("a".repeat(160));
      assert.match(await smsCount.textContent(), /^160 \/ 160/);
      assert.equal(await reminderBody.evaluate((field) => field.validity.valid), true);
      await reminderBody.fill("a".repeat(161));
      assert.match(await smsCount.textContent(), /^161 \/ 160/);
      assert.equal(await reminderBody.evaluate((field) => field.validity.valid), false);
      await reminderBody.fill("{".repeat(81));
      assert.match(await smsCount.textContent(), /^162 \/ 160/);
      await reminderBody.fill("😀".repeat(36));
      assert.match(await smsCount.textContent(), /^72 \/ 70/);
      assert.equal(await reminderBody.evaluate((field) => field.validity.valid), false);
      await reminderBody.fill("Please attend the upcoming AGM.");
      await meeting.getByLabel("Recipients").selectOption("m1");
      await meeting.getByLabel("Send at (Kampala)").fill(kampalaInput.format(reminderTime).replace(" ", "T"));
      await meeting.getByRole("button", { name: "Add another time" }).click();
      await meeting.getByLabel("Send at (Kampala)").last().fill(kampalaInput.format(new Date(+reminderTime + 3600000)).replace(" ", "T"));
      await meeting.getByRole("button", { name: "Schedule reminder", exact: true }).click();
      await page.getByText("Meeting reminder scheduled.", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Scheduled messages", exact: true }).click();
      await meeting.getByLabel("Cancel a pending message").selectOption("reminder-0");
      await meeting.getByRole("button", { name: "Cancel selected message" }).click();
      await page.getByText("Scheduled message cancelled.", { exact: true }).waitFor();
      staffMeetings.pop();
      staffRole = "Chairperson";
      staffId = "fixture-chair";
      await page.reload();
      await page.getByRole("button", { name: "Member dues", exact: true }).click();
      await page.getByRole("button", { name: "Set yearly rates" }).click();
      await meeting.getByLabel("Year", { exact: true }).fill("2027");
      await meeting.locator('select[name="frequency"]').selectOption("once");
      await meeting.getByLabel("New member fee (UGX)", { exact: true }).fill("15000");
      await meeting.getByLabel("Continuing member fee (UGX)", { exact: true }).fill("8000");
      await meeting.getByRole("button", { name: "Save dues rates" }).click();
      await page.getByText("Member dues rates saved.", { exact: true }).waitFor();
      await page.locator("#workspaceContent").getByText("One-time", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Meetings", exact: true }).click();
      await page.getByRole("button", { name: "Review minutes" }).click();
      await meeting.getByLabel("Decision").selectOption("publish");
      await meeting.getByRole("button", { name: "Save review" }).click();
      await page.getByText("Minutes published.", { exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Edit meeting" }).count(), 0);
      assert.equal(await page.getByRole("button", { name: "Add resolution" }).count(), 0);
      await page.getByRole("button", { name: "Confirm resolution", exact: true }).click();
      await meeting.getByRole("button", { name: "Confirm resolution", exact: true }).click();
      await page.getByText(/Chair Example/).waitFor();
      assert.equal(await page.getByRole("button", { name: "Confirm resolution", exact: true }).count(), 0);
      staffRole = role;
      staffId = "fixture-staff";
      await page.reload();
      await page.getByRole("button", { name: "Loans", exact: true }).click();
      await page.getByRole("button", { name: "Next page" }).click();
      await page.getByRole("button", { name: "Previous page" }).waitFor();
      await page.getByRole("button", { name: "Loan follow-up", exact: true }).click();
      await page.getByText("Upcoming loan").waitFor();
      await page.getByLabel("Filter outstanding loans").selectOption("overdue");
      assert.equal(await page.getByText("Upcoming loan").count(), 0);
      await page.getByText("Overdue development loan").waitFor();
      await page.getByLabel("Repayment receipt reference").fill("1004");
      await page.getByRole("button", { name: "Search receipt" }).click();
      await page.getByText(/166,500/).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Cash closing", exact: true }).click();
      await page.getByText("Expected closing cash").waitFor();
      if (role === "Treasurer") {
        await page.getByRole("button", { name: "Collections", exact: true }).click();
        const recentCashEntries = page.locator("details").filter({ hasText: "Recent cash entries" });
        await recentCashEntries.getByText("Recent cash entries", { exact: true }).click();
        await recentCashEntries.getByText("Amina Nakitende", { exact: true }).waitFor();
        const recentMobileRequests = page.getByRole("heading", { name: "Recent mobile-money requests" }).locator("..");
        await recentMobileRequests.getByText("Amina Nakitende", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Split cash deposit" }).click();
        await meeting.getByLabel("Search member by name or number").fill("EX-0010");
        await meeting.getByRole("button", { name: "Find member" }).click();
        await meeting.getByRole("button", { name: /Follow-up Example/ }).click();
        await meeting.getByText("Development Loan", { exact: true }).waitFor();
        assert.equal(await meeting.getByLabel("Development Loan allocation (UGX)").isDisabled(), true);
        await meeting.getByLabel("Cash received (UGX)").fill("35000");
        await meeting.getByLabel("Member Savings allocation (UGX)").fill("25000");
        await meeting.getByLabel("Ordinary Shares allocation (UGX)").fill("10000");
        await meeting.getByText(/Fully allocated/).waitFor();
        await meeting.getByRole("button", { name: "Preview allocation" }).click();
        await meeting.getByText(/2 shares at .*5,000/).waitFor();
        await meeting.getByRole("button", { name: "Post split cash deposit" }).click();
        await page.getByText(/Split cash deposit posted/).waitFor();
        await page.getByRole("button", { name: "Split cash deposit" }).click();
        await meeting.getByLabel("Search member by name or number").fill("EX-0010");
        await meeting.getByRole("button", { name: "Find member" }).click();
        await meeting.getByRole("button", { name: /Follow-up Example/ }).click();
        await meeting.getByText(splitCashReceipt.receiptNo, { exact: true }).waitFor();
        await meeting.getByRole("button", { name: "Reverse full split receipt" }).click();
        await meeting.getByLabel("Reason for reversal").fill("Allocated to the wrong products");
        await meeting.getByRole("checkbox", { name: /entire split cash receipt/ }).check();
        await meeting.getByRole("button", { name: "Post full reversal" }).click();
        await page.getByText(/Split cash receipt reversed/).waitFor();
        assert.equal(splitCashReceipt.status, "reversed");
        await page.getByRole("button", { name: "Receive cash deposit" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="purpose"]').selectOption("share_purchase");
        assert.equal(await meeting.locator('[name="amount"]').isEditable(), true);
        await meeting.locator('[name="amount"]').fill("5500");
        await meeting.getByRole("button", { name: "Post cash receipt" }).click();
        await meeting.locator('.message.error').getByText(/No remainder is allowed/).waitFor();
        await meeting.locator('[name="amount"]').fill("10000");
        await meeting.locator('#collectionAmountHelp').getByText(/exact multiple of .*5,000/).waitFor();
        await meeting.getByRole("button", { name: "Post cash receipt" }).click();
        await page.getByText(/2 shares scheduled · RCT-SHARE-/).waitFor();
        await page.getByRole("button", { name: "Receive cash deposit" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="purpose"]').selectOption("development_contribution");
        await meeting.locator('[name="amount"]').fill("5000");
        await meeting.getByRole("button", { name: "Post cash receipt" }).click();
        await page.getByText("Cash receipt posted · RCT-CASH-FIXTURE", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Receive cash loan repayment" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="loanId"]').selectOption("collection-loan");
        assert.equal(await meeting.locator('[name="amount"]').getAttribute("min"), "500");
        assert.equal(await meeting.locator('[name="amount"]').getAttribute("max"), "30000");
        await meeting.locator('#collectionAmountHelp').getByText(/500.*30,000/).waitFor();
        await meeting.locator('[name="amount"]').fill("499");
        assert.equal(await meeting.locator('[name="amount"]').evaluate((input) => input.checkValidity()), false);
        await meeting.locator('[name="amount"]').fill("1000");
        assert.equal(await meeting.locator('[name="reference"]').count(), 0);
        await meeting.getByText("The receipt number will be generated automatically.", { exact: false }).waitFor();
        await meeting.getByRole("button", { name: "Post cash receipt" }).click();
        await page.getByText("Cash receipt posted · RCT-EX-LR-AUTO-001", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Record bank deposit slip" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="purpose"]').selectOption("development_contribution");
        await meeting.locator('[name="amount"]').fill("7000");
        await meeting.getByLabel("Deposit-slip / bank transaction reference").fill("BANK-SLIP-700");
        await meeting.getByLabel("Narration (optional)").fill("Counter deposit");
        await meeting.getByRole("button", { name: "Record for approval" }).click();
        await page.getByText("Bank deposit recorded for approval · Slip BANK-SLIP-700", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Request mobile money" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="purpose"]').selectOption("development_contribution");
        await meeting.locator('[name="amount"]').fill("5000");
        await meeting.locator('[name="network"]').selectOption("airtel");
        await meeting.locator('[name="phone"]').fill("0700940858");
        await meeting.getByRole("button", { name: "Send payment prompt" }).click();
        await page.getByText(/Mobile-money request created/).waitFor();
        await page.getByRole("button", { name: "Check status" }).click();
        await page.locator("#collectionFeedback").getByText(/Pending Approval/).waitFor();
        await page.getByRole("button", { name: "Request mobile money" }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="purpose"]').selectOption("share_purchase");
        assert.equal(await meeting.locator('[name="amount"]').isEditable(), true);
        await meeting.locator('[name="amount"]').fill("10000");
        await meeting.locator('#collectionAmountHelp').getByText(/one share settles per day/i).waitFor();
        await meeting.locator('[name="network"]').selectOption("airtel");
        await meeting.locator('[name="phone"]').fill("0700940858");
        await meeting.getByRole("button", { name: "Send payment prompt" }).click();
        await page.getByText(/Mobile-money request created/).waitFor();
        await page.getByRole("button", { name: "View cash paid out", exact: true }).click();
        await page.getByText(/OUT-FIXTURE/).waitFor();
        await page.getByRole("button", { name: "Print or save PDF", exact: true }).click();
        const printFrame = page.frameLocator('iframe[title="Cash book"]');
        await printFrame.getByRole("heading", { name: "Cash book", includeHidden: true }).waitFor({ state: "attached" });
        await printFrame.getByText("Closing cash (UGX)", { exact: true }).waitFor({ state: "attached" });
        await printFrame.getByText("OUT-FIXTURE", { exact: true }).waitFor({ state: "attached" });
        await page.getByRole("region", { name: "Cash totals for the period" }).getByText(/12,000/).waitFor();
        await page.getByLabel("From date").fill("2026-12-01");
        await page.getByLabel("To date").fill("2026-12-31");
        await page.locator('#registerFilters input[name="search"]').fill("FIXTURE");
        await page.getByRole("button", { name: "Apply filters" }).click();
        await page.getByText(/OUT-FIXTURE/).waitFor();
        await page.getByRole("button", { name: "Transactions", exact: true }).click();
        await page.getByText(/TXN-FIXTURE/).waitFor();
        await page.getByText("LR-85E8488536", { exact: false }).first().waitFor();
        await page.getByText("SPL-EC07524B4B-A2", { exact: false }).first().waitFor();
        assert.equal(await page.getByText(/MYTE-LR-85E8488536|SPLIT-EC075A93794531F68E824B4B-A2/).count(), 0);
        await page.getByLabel("Member name or number").fill("TEST-001");
        await page.locator('#registerFilters select[name="type"]').selectOption("development_contribution");
        await page.locator('#registerFilters select[name="channel"]').selectOption("cash");
        await page.getByRole("button", { name: "Apply filters" }).click();
        await page.getByRole("button", { name: "Next entries", exact: true }).click();
        await page.getByText(/NEXT-TXN-FIXTURE/).waitFor();
        const registerDownload = page.waitForEvent("download");
        await page.getByRole("button", { name: "Download Excel", exact: true }).click();
        const registerWorkbook = await registerDownload;
        assert.equal(registerWorkbook.suggestedFilename(), "transaction-register.xlsx");
        const workbook = await readFile(await registerWorkbook.path());
        assert.equal(workbook.readUInt32LE(0), 0x04034b50);
        assert.match(workbook.toString("utf8"), /<t xml:space="preserve">TXN-FIXTURE<\/t>/);
        assert.match(workbook.toString("utf8"), /NEXT-TXN-FIXTURE/);
        assert.match(workbook.toString("utf8"), /LR-85E8488536/);
        assert.match(workbook.toString("utf8"), /SPL-EC07524B4B-A2/);
        await page.getByRole("button", { name: "Reverse transaction", exact: true }).click();
        await meeting.getByLabel("Reason for reversal").fill("Duplicate fixture receipt");
        await meeting.getByRole("checkbox", { name: /confirm that this entry/ }).check();
        await meeting.getByRole("button", { name: "Post reversal" }).click();
        await page.getByText("Reversed by NEXT-TXN-FIXTURE-REV", { exact: false }).waitFor();
        assert.equal(await page.getByRole("button", { name: "Reverse transaction", exact: true }).count(), 0);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
        await page.getByRole("button", { name: "View member audit", exact: true }).first().click();
        await page.getByRole("heading", { name: "Sample Member · TEST-001" }).waitFor();
        await page.getByText(/Closing balance/).first().waitFor();
        await page.getByText(/950,000/).first().waitFor();
        await page.getByRole("button", { name: "Open share register" }).click();
        const shareRegister = page.getByRole("region", { name: "Member share register" });
        await shareRegister.getByText(/TEST-STAFF-SHARE-2026-12/).waitFor();
        await shareRegister.getByLabel("Register period").fill("2026-11");
        await shareRegister.getByRole("button", { name: "View period" }).click();
        await shareRegister.getByText(/TEST-STAFF-SHARE-2026-11/).waitFor();
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
        await page.getByRole("button", { name: "Hide share register" }).click();
        assert.equal(await shareRegister.isVisible(), false);
        await page.locator("summary").filter({ hasText: "Development" }).click();
        await page.getByRole("button", { name: "Show posted entries", exact: true }).click();
        await page.locator("#auditEntries").getByText(/DEV-AUDIT/).waitFor();
        assert.equal(await page.locator("#auditEntries").getByText(/SCHOOL-AUDIT/).count(), 0);
        await page.getByRole("button", { name: "Show all entries", exact: true }).click();
        await page.locator("#auditEntries").getByText(/SCHOOL-AUDIT/).waitFor();
        await page.getByLabel("Member name or number").fill("TEST-001");
        await page.getByRole("button", { name: "Find member", exact: true }).click();
        await page.getByRole("button", { name: "Open audit", exact: true }).click();
        await page.getByRole("heading", { name: "Sample Member · TEST-001" }).waitFor();
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
        await page.getByRole("button", { name: "Loans", exact: true }).click();
        await page.getByRole("button", { name: "Record signed paid loan", exact: true }).click();
        const loanProduct = meeting.getByRole("combobox", { name: "Loan product" });
        await loanProduct.waitFor();
        assert.equal(await loanProduct.inputValue(), "general");
        assert.equal(await loanProduct.locator("option:checked").textContent(), "General Loan");
        await meeting.getByRole("searchbox", { name: "Search borrower" }).fill("TEST-001");
        await meeting.getByRole("button", { name: "Select borrower Sample Member" }).click();
        await meeting.getByRole("searchbox", { name: "Search guarantors who signed" }).fill("Guarantor");
        await meeting.getByRole("button", { name: "Add guarantor First Guarantor" }).click();
        const firstGuarantor = meeting.locator("#signedLoanGuarantors .loan-picker-item").filter({ hasText: "First Guarantor" });
        for (const amount of ["175,000", "80,000", "25,000", "30,000"]) await firstGuarantor.getByText(new RegExp(amount)).waitFor();
        await meeting.getByRole("button", { name: "Next results" }).click();
        await meeting.getByRole("button", { name: "Add guarantor Second Guarantor" }).click();
        assert.equal(await meeting.locator("#signedLoanGuarantors .loan-picker-item").count(), 2);
        await meeting.locator('[name="amount"]').fill("1000");
        await meeting.locator('[name="repaymentMonths"]').fill("3");
        await meeting.locator('[name="purpose"]').fill("Test expenses");
        await meeting.locator('[name="signedFormReference"]').fill("PAID-FIXTURE");
        await meeting.locator('[name="signedDisbursementOn"]').fill("2026-12-05");
        await meeting.locator('[name="eligibility"]').check();
        await meeting.getByRole("button", { name: "Record paid loan" }).click();
        await page.getByText("Signed loan recorded.", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Accounting", exact: true }).click();
        const reconciliation = page.locator("#reconciliationPanel");
        await reconciliation.getByText("Possible duplicate", { exact: true }).waitFor();
        await reconciliation.getByText("Amount differs from the entry with this reference", { exact: true }).first().waitFor();
        await reconciliation.getByRole("combobox", { name: "Reconciliation view" }).selectOption("matched");
        await reconciliation.getByText("Statement · MATCH-FIXTURE", { exact: true }).waitFor();
        await reconciliation.getByText("Ledger · MATCH-FIXTURE", { exact: true }).waitFor();
        await reconciliation.getByLabel("Reference or description").fill("DIFF-FIXTURE");
        await reconciliation.getByRole("button", { name: "Apply reconciliation filters" }).click();
        await reconciliation.getByText("No reconciliation entries match this view.").waitFor();
        await reconciliation.getByRole("combobox", { name: "Reconciliation view" }).selectOption("exceptions");
        await reconciliation.getByLabel("Reconciliation from date").fill("2026-12-04");
        await reconciliation.getByLabel("Reconciliation to date").fill("2026-12-04");
        await reconciliation.getByRole("button", { name: "Apply reconciliation filters" }).click();
        await reconciliation.getByText(/1 matching reconciliation entries/).waitFor();
        const exceptionDownload = page.waitForEvent("download");
        await reconciliation.getByRole("button", { name: "Download Excel" }).click();
        const exceptionWorkbook = await exceptionDownload;
        assert.equal(exceptionWorkbook.suggestedFilename(), "reconciliation-exceptions.xlsx");
        const exceptionXml = (await readFile(await exceptionWorkbook.path())).toString("utf8");
        assert.match(exceptionXml, /DIFF-FIXTURE/);
        assert.doesNotMatch(exceptionXml, /MATCH-FIXTURE/);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
        await page.getByRole("heading", { name: "Reconciliation" }).waitFor();
        await page.getByRole("button", { name: "Record expense", exact: true }).click();
        await meeting.locator('[name="accountCode"]').selectOption("5030");
        await meeting.locator('[name="amount"]').fill("1000");
        await meeting.locator('[name="reference"]').fill("COST-FIXTURE");
        await meeting.getByRole("button", { name: "Save record", exact: true }).click();
        await page.getByText("Expense recorded.", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Add statement entry", exact: true }).click();
        await meeting.locator('[name="amount"]').fill("-1000");
        await meeting.locator('[name="externalReference"]').fill("BANK-FIXTURE");
        await meeting.getByRole("button", { name: "Save record", exact: true }).click();
        await page.getByText("Statement entry recorded.", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Cash closing", exact: true }).click();
        await page.getByLabel("Actual cash counted (UGX)").fill("201000");
        await page.getByRole("button", { name: "Submit cash count" }).click();
        await page.getByText("Awaiting Chairperson review").waitFor();
        await page.getByRole("button", { name: "Bulk withdrawals" }).click();
        await page.getByRole("heading", { name: /withdrawal balance report/i }).waitFor();
        const withdrawalSummary = page.getByRole("region", { name: "Withdrawal report summary" });
        await withdrawalSummary.getByText("Total savings", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Save PDF", exact: true }).waitFor();
        await page.getByRole("button", { name: "Download Excel", exact: true }).waitFor();
        await page.locator("#bulkReport").getByText("Sample Member", { exact: true }).waitFor();
        await page.locator("#bulkReport").getByText("TEST-001", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Save PDF", exact: true }).click();
        const withdrawalPrint = page.frameLocator('iframe[title$="withdrawal balance report"]');
        await withdrawalPrint.getByRole("heading", { name: /withdrawal balance report/i, includeHidden: true }).waitFor({ state: "attached" });
        await withdrawalPrint.getByText("Total savings (UGX)", { exact: true }).waitFor({ state: "attached" });
        await withdrawalPrint.getByText("Sample Member", { exact: true }).waitFor({ state: "attached" });
        await page.getByText(/PDF print view is ready/).waitFor();
        await page.getByRole("button", { name: "Single withdrawal", exact: true }).click();
        await meeting.locator('[name="memberId"]').selectOption("m1");
        await meeting.locator('[name="amount"]').fill("1000");
        await meeting.locator('[name="authorizationReference"]').fill("SINGLE-001");
        await meeting.getByRole("button", { name: "Review withdrawal" }).click();
        await meeting.getByRole("button", { name: "Post withdrawal" }).click();
        await page.getByText("Withdrawal posted.", { exact: true }).waitFor();
        await page.getByLabel("Report detail").selectOption("selected");
        await page.getByLabel("Products to include").selectOption("dev");
        await page.locator("#bulkReport").getByRole("columnheader", { name: "Development", exact: true }).waitFor();
        const withdrawalDownload = page.waitForEvent("download");
        await page.getByRole("button", { name: "Download Excel", exact: true }).click();
        const withdrawalWorkbook = await withdrawalDownload;
        assert.match(withdrawalWorkbook.suggestedFilename(), /^withdrawal-balance-report-\d{4}-\d{2}-\d{2}\.xlsx$/);
        const withdrawalBytes = await readFile(await withdrawalWorkbook.path());
        assert.equal(withdrawalBytes.readUInt32LE(0), 0x04034b50);
        assert.equal(withdrawalBytes.readUInt32LE(withdrawalBytes.length - 22), 0x06054b50);
        const withdrawalXml = withdrawalBytes.toString("utf8");
        assert.match(withdrawalXml, /Withdrawal balances/);
        assert.match(withdrawalXml, /Sample Member/);
        assert.match(withdrawalXml, /Development \(UGX\)/);
        assert.match(withdrawalXml, /Selected products/);
        assert.match(withdrawalXml, /numFmtId="164"/);
        assert.match(withdrawalXml, /state="frozen"/);
        assert.match(withdrawalXml, /<autoFilter/);
        await page.getByText("Withdrawal balance Excel download started.", { exact: true }).waitFor();
        await page.getByLabel("Signed authorization register reference").fill("REG-001");
        await page.getByLabel("Payment channel").selectOption("bank");
        await page.getByRole("button", { name: "Submit 1 withdrawals" }).click();
        await page.getByText(/Withdrawals posted/).waitFor();
      } else {
        await page.getByRole("button", { name: "Mark as reviewed" }).click();
        await page.getByText("Reviewed", { exact: true }).waitFor();
        savedSetupSteps.delete("withdrawal-fees");
        await page.getByRole("button", { name: "Settings", exact: true }).click();
        const tabs = page.getByRole("tablist", { name: "SACCO settings" });
        const feesTab = tabs.getByRole("tab", { name: /Withdrawal fees/ });
        await feesTab.getByText("Review needed").waitFor();
        await feesTab.click();
        await page.getByLabel("Fixed fee (UGX)", { exact: true }).fill("1500");
        await page.getByRole("button", { name: "Save withdrawal fees" }).click();
        await page.getByText("Withdrawal fees saved.").waitFor();
        await feesTab.getByText("Set", { exact: true }).waitFor();
        await page.getByRole("combobox", { name: "Fee method" }).selectOption("ranges");
        await page.getByRole("button", { name: "Add range" }).click();
        await page.getByLabel("Minimum payout (UGX)").last().fill("10000");
        await page.getByLabel("Range fee (UGX)").last().fill("2000");
        await page.getByRole("button", { name: "Save withdrawal fees" }).click();
        await page.getByText("Withdrawal fees saved.").waitFor();
        await feesTab.focus();
        await feesTab.press("ArrowRight");
        assert.equal(await tabs.getByRole("tab", { name: /Withdrawal window/ }).getAttribute("aria-selected"), "true");
        await page.getByRole("combobox", { name: "Withdrawal schedule" }).selectOption("annual");
        await page.getByLabel("Start month (1–12)").fill("4");
        await page.getByLabel("Window length in days").fill("20");
        await page.getByRole("button", { name: "Save withdrawal window" }).click();
        await page.getByText("Withdrawal window saved.").waitFor();
        await tabs.getByRole("tab", { name: /Loan and administration charges/ }).click();
        await page.getByLabel("Default loan charge (UGX)").fill("2500");
        await page.getByRole("button", { name: "Save loan charge" }).click();
        await page.getByText("Default loan charge saved.").waitFor();
        assert.equal(await page.getByRole("button", { name: "Relworx mobile money", exact: true }).count(), 0);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      }
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    } else {
      await page.getByRole("button", { name: "Balances" }).click();
      await page.getByText(/1,230,000/).waitFor();
      const cards = page.locator(".metric-card");
      assert.deepEqual(await cards.locator("span").allTextContents(), ["Savings", "Shares", "Welfare", "Loan balance"]);
      await cards.filter({ hasText: "Loan balance" }).getByText(/57,000/).waitFor();
      await page.getByRole("button", { name: "Overview", exact: true }).click();
      assert.equal(await cards.getByText("SACCO", { exact: true }).count(), 0);
      await page.getByRole("button", { name: "Balances" }).click();
      const savings = page.getByRole("heading", { name: "Savings products", exact: true }).locator("..");
      await savings.getByText("Development", { exact: true }).waitFor();
      await savings.getByText("School Fees", { exact: true }).waitFor();
      await savings.getByText(/280,000/).waitFor();
      assert.equal(await savings.getByText(/1,230,000/).count(), 0);
      await page.getByRole("heading", { name: "Shares products", exact: true }).locator("..")
        .getByText("Ordinary Shares", { exact: true }).waitFor();
      await page.getByText(/10,000.*on hold/).waitFor();
      const balanceRegister = page.getByRole("article", { name: "Shares and register" });
      await balanceRegister.getByText("31 recorded shares", { exact: true }).waitFor();
      await balanceRegister.getByText(/TEST-SHARE-1/).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Statement", exact: true }).click();
      await page.getByText("Savings · Development", { exact: true }).waitFor();
      assert.equal(await page.getByText("Deposit narration", { exact: true }).isVisible(), false);
      assert.equal(await page.getByLabel("Statement layout").inputValue(), "list");
      await page.getByText("Savings · Development", { exact: true }).click();
      await page.getByText("Deposit narration", { exact: true }).waitFor();
      await page.getByText("ST-1", { exact: true }).waitFor();
      await page.getByLabel("Statement layout").selectOption("ledger");
      await page.getByRole("columnheader", { name: "Running balance" }).waitFor();
      await page.getByLabel("Statement layout").selectOption("monthly");
      await page.getByText(/December 2026 · 1 on this page/).waitFor();
      await page.getByRole("button", { name: "Next page" }).click();
      await page.getByText("Reserved payout").waitFor();
      assert.equal(await page.getByLabel("Statement layout").inputValue(), "monthly");
      assert.equal(await page.getByText("Running balance", { exact: true }).count(), 0);
      await page.getByRole("button", { name: "Print or save full statement" }).click();
      await page.locator('html[data-print-called="true"]').waitFor({ state: "attached" });
      await page.getByText("Savings · Development", { exact: true }).waitFor();
      await page.getByText("Savings · Withdrawal", { exact: true }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      await page.getByRole("button", { name: "Inbox", exact: true }).click();
      await page.getByText("1 unread", { exact: true }).waitFor();
      await page.getByLabel("Search inbox").fill("no matching subject");
      await page.getByText("No matching notices.").waitFor();
      await page.getByLabel("Search inbox").fill("meeting");
      await page.getByRole("button", { name: /SACCO meeting/ }).click();
      await page.getByRole("heading", { name: "SACCO meeting" }).waitFor();
      await page.getByRole("button", { name: "Back to inbox" }).click();
      await page.getByText("0 unread", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Unread", exact: true }).click();
      await page.getByText("No matching notices.").waitFor();
      await page.getByRole("button", { name: "Refresh", exact: true }).click();
      await page.getByText("0 unread", { exact: true }).waitFor();
      await page.getByRole("button", { name: "Meetings", exact: true }).click();
      await page.getByText("Annual General Meeting", { exact: true }).click();
      await page.getByText(/Members approved the annual report/).waitFor();
      await page.getByText("Special General Meeting", { exact: true }).click();
      await page.getByText("Minutes have not been published yet.").waitFor();
      await page.getByRole("button", { name: "Support", exact: true }).click();
      await page.getByText("No complaints yet.").waitFor();
      await page.getByLabel("Category").selectOption("loan");
      await page.getByLabel("Subject").fill("Payment question");
      await page.getByLabel("Details").fill("Please check receipt 1004.");
      await page.getByRole("button", { name: "Submit complaint" }).click();
      await page.getByText("Complaint submitted to your SACCO.").waitFor();
      await page.getByText("Payment question", { exact: true }).click();
      await page.getByText("We are checking the receipt.").waitFor();
      assert.equal(await page.getByText("Internal fixture note.").count(), 0);
      await page.getByRole("button", { name: "Profile", exact: true }).click();
      await page.getByText("TEST-001", { exact: true }).waitFor();
      await page.getByLabel("Profile photo").setInputFiles({ name: "member.png", mimeType: "image/png", buffer: photo });
      await page.getByRole("button", { name: "Upload photo" }).click();
      await page.getByText("Profile photo uploaded.").waitFor();
      await page.getByRole("img", { name: "Member profile photo" }).waitFor();
      await page.getByRole("textbox", { name: "Email", exact: true }).fill("after@example.test");
      await page.getByRole("button", { name: "Save contact details" }).click();
      await page.getByText("Contact details saved.").waitFor();
      assert.equal(await page.getByLabel("Telephone", { exact: true }).inputValue(), "+256700000001");
      await page.getByRole("checkbox", { name: "Push notifications" }).check();
      await page.getByText("Notification preference saved.").waitFor();
      await page.getByLabel("Send deposit alerts by").selectOption("both");
      await page.getByRole("button", { name: "Save deposit alerts" }).click();
      await page.getByText("Deposit alert settings saved.").waitFor();
      assert.equal(await page.getByLabel("Send deposit alerts by").inputValue(), "both");
      await page.getByRole("button", { name: "Active sessions", exact: true }).click();
      await page.getByRole("heading", { name: "Could not load active sessions" }).waitFor();
      await page.getByText("Session service temporarily unavailable.").waitFor();
      await page.getByRole("button", { name: "Retry", exact: true }).click();
      await page.getByRole("heading", { name: "Signed-in devices" }).waitFor();
      await page.getByText("Member phone").waitFor();
      await page.getByRole("button", { name: "Sign out other devices" }).click();
      await page.getByText("1 other session signed out.").waitFor();
      await page.getByText("Member phone").waitFor({ state: "detached" });
      await page.getByText("Chrome on Windows").waitFor();
      await page.getByRole("button", { name: "Guarantees", exact: true }).click();
      const development = page.locator("article").filter({ has: page.getByRole("heading", { name: "Test Development Guarantee" }) });
      const emergency = page.locator("article").filter({ has: page.getByRole("heading", { name: "Test Emergency Guarantee" }) });
      await development.getByText("Pending", { exact: true }).waitFor();
      await emergency.getByText("Pending", { exact: true }).waitFor();
      assert.equal(await development.getByRole("button").count(), 0);
      assert.equal(await emergency.getByRole("button").count(), 0);
      await page.getByRole("button", { name: "Refresh", exact: true }).click();
      await development.getByText("Pending", { exact: true }).waitFor();
      await emergency.getByText("Pending", { exact: true }).waitFor();
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    }
    assert.equal(await page.getByRole("link", { name: "Open full workspace" }).count(), 0);
    assert.equal(await page.getByRole("button", { name: "Members", exact: true }).isVisible(), kind === "staff");
    assert.equal(await page.getByRole("button", { name: "Loans", exact: true }).isVisible(), true);
    assert.equal(await page.getByRole("button", { name: "Bulk withdrawals", exact: true }).isVisible(), role === "Treasurer");
    assert.equal(await page.getByRole("button", { name: "Registers", exact: true }).isVisible(), role !== "" && role !== "Secretary");
    assert.equal(await page.getByRole("button", { name: "Accounting", exact: true }).isVisible(), role === "Treasurer");
    assert.equal(await page.getByRole("button", { name: "Staff access", exact: true }).isVisible(), role === "Chairperson");
    if (role === "Chairperson") {
      await page.getByRole("button", { name: "Staff access", exact: true }).click();
      await page.getByText("SACCO Clerk", { exact: true }).waitFor();
      await page.getByText("Create custom role", { exact: true }).click();
      await page.getByLabel("Role name").fill("Loan Assistant");
      await page.getByRole("checkbox", { name: /members:view/ }).check();
      await page.getByRole("button", { name: "Create role", exact: true }).click();
      await page.getByText("Loan Assistant role created.").waitFor();
      const customRole = page.locator(".admin-result-list li").filter({ hasText: "Loan Assistant" });
      await customRole.getByRole("button", { name: "Edit role" }).click();
      await page.getByLabel("Role name").fill("Loan Officer");
      await page.getByRole("button", { name: "Save role", exact: true }).click();
      await page.getByText("Loan Officer role updated.").waitFor();
      let clerkAccount = page.locator(".admin-result-list li").filter({ hasText: "SACCO Clerk" });
      assert.equal(await page.locator("#staffSessionInspector").getAttribute("aria-live"), "polite");
      const clerkSessionDescription = await clerkAccount.getByRole("button", { name: "Inspect sessions" }).getAttribute("aria-describedby");
      assert.equal(await page.locator(`#${clerkSessionDescription}`).textContent(), "SACCO Clerk");
      await clerkAccount.getByRole("button", { name: "Inspect sessions" }).click();
      await page.getByText("Chrome on Android", { exact: true }).waitFor();
      const clerkPhoneSession = page.locator("#staffSessionInspector .admin-result-list li").filter({ hasText: "Chrome on Android" });
      await clerkPhoneSession.getByRole("button", { name: "Revoke session" }).click();
      await page.getByText("Session revoked.").waitFor();
      await page.getByText("Firefox on Windows", { exact: true }).waitFor();
      assert.equal(await page.locator("#staffSessionInspector").getByText("Chrome on Android", { exact: true }).count(), 0);
      await clerkAccount.getByRole("button", { name: "Revoke sessions" }).click();
      await page.getByText("1 session(s) revoked for SACCO Clerk.").waitFor();
      clerkAccount = page.locator(".admin-result-list li").filter({ hasText: "SACCO Clerk" });
      await clerkAccount.getByRole("button", { name: "Suspend" }).click();
      await page.getByText("SACCO Clerk is now suspended.").waitFor();
      clerkAccount = page.locator(".admin-result-list li").filter({ hasText: "SACCO Clerk" });
      await clerkAccount.getByRole("button", { name: "Reactivate" }).waitFor();
      const currentStaffAccount = page.locator(".admin-result-list li").filter({ hasText: "Staff Example" });
      assert.equal(await currentStaffAccount.getByRole("button", { name: "Suspend" }).count(), 0);
      assert.equal(await currentStaffAccount.getByRole("button", { name: "Revoke sessions" }).count(), 0);
      assert.equal(await currentStaffAccount.getByRole("button", { name: "Reset MFA" }).count(), 0);
      assert.equal(await currentStaffAccount.getByRole("button", { name: "Send password reset" }).count(), 0);
      assert.equal(await currentStaffAccount.getByRole("button", { name: "Edit profile" }).count(), 1);
      await clerkAccount.getByRole("button", { name: "Send password reset" }).click();
      await page.getByText("Password-reset code sent to c***@example.test.").waitFor();
      clerkAccount = page.locator(".admin-result-list li").filter({ hasText: "SACCO Clerk" });
      await clerkAccount.getByRole("button", { name: "Reset MFA" }).click();
      await page.getByText("MFA reset for SACCO Clerk.").waitFor();
      clerkAccount = page.locator(".admin-result-list li").filter({ hasText: "SACCO Clerk" });
      await clerkAccount.getByText("MFA not enabled", { exact: false }).waitFor();
      assert.equal(await clerkAccount.getByRole("button", { name: "Reset MFA" }).count(), 0);
      await page.getByLabel("Full name").fill("Invited Officer");
      await page.getByLabel("Email address").fill("officer@example.test");
      await page.getByLabel("Telephone (optional)").fill("0772000099");
      await page.getByRole("button", { name: "Invite staff member" }).click();
      await page.getByText("Invitation created for Invited Officer.").waitFor();
      const invitedAccount = page.locator(".admin-result-list li").filter({ hasText: "Invited Officer" });
      await invitedAccount.getByRole("button", { name: "Edit profile" }).click();
      await page.getByLabel("Staff full name").fill("Updated Officer");
      await page.getByLabel("Staff email address").fill("updated@example.test");
      await page.getByLabel("Staff telephone").fill("0772000088");
      await page.getByRole("button", { name: "Save staff profile" }).click();
      await page.getByText("Profile updated for Updated Officer.").waitFor();
      await page.getByLabel("Manage account roles").selectOption({ label: "SACCO Clerk (clerk@example.test)" });
      await page.getByRole("group", { name: "Assigned roles" }).waitFor();
      await page.getByRole("checkbox", { name: "Secretary", exact: true }).check();
      await page.getByRole("button", { name: "Save staff roles" }).click();
      await page.getByText("Staff roles saved.").waitFor();
      assert.deepEqual(clerkRoleIds, ["role-secretary"]);
    }
    if (kind === "staff") {
      staffLoanAccess = false;
      if (role === "Treasurer") staffTransactionCreateAccess = false;
      if (role === "Chairperson") {
        staffTransactionViewAccess = false;
        staffAccountingViewAccess = true;
      }
      await page.reload();
      await page.getByRole("button", { name: "Refresh", exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Members", exact: true }).isVisible(), true);
      assert.equal(await page.getByRole("button", { name: "Loans", exact: true }).isVisible(), false);
      assert.equal(await page.getByRole("button", { name: "Registers", exact: true }).isVisible(), ["Treasurer", "Chairperson"].includes(role));
      assert.equal(await page.getByRole("button", { name: "Accounting", exact: true }).isVisible(), ["Treasurer", "Chairperson"].includes(role));
      if (role === "Chairperson") {
        assert.equal(await page.getByRole("button", { name: "Branches", exact: true }).isVisible(), true);
        await page.getByRole("button", { name: "Branches", exact: true }).click();
        await page.getByRole("heading", { name: "SACCO branches" }).waitFor();
        await page.locator("#branchCreateForm").getByLabel("Branch code").fill("NORTH");
        await page.locator("#branchCreateForm").getByLabel("Branch name").fill("Northern Branch");
        await page.locator("#branchCreateForm").getByLabel("Address").fill("Gulu");
        await page.getByRole("button", { name: "Create branch" }).click();
        await page.getByText("Branch created.", { exact: true }).waitFor();
        await page.getByText("Northern Branch", { exact: true }).waitFor();

        assert.equal(await page.getByRole("button", { name: "Member support", exact: true }).isVisible(), true);
        await page.getByRole("button", { name: "Member support", exact: true }).click();
        await page.getByRole("heading", { name: "Member support" }).waitFor();
        await page.getByText("Sample Member", { exact: true }).waitFor();
        await page.getByRole("button", { name: "Open", exact: true }).click();
        await page.getByText("Please check my payment.", { exact: true }).waitFor();
        await page.getByLabel("Action").selectOption("resolve");
        await page.getByLabel("Reply or note").fill("Payment confirmed and case resolved.");
        await page.getByRole("button", { name: "Submit update" }).click();
        await page.getByRole("cell", { name: "Resolved", exact: true }).waitFor();

        await page.getByRole("button", { name: "Accounting", exact: true }).click();
        await page.getByRole("heading", { name: "Recent expenses" }).waitFor();
        assert.equal(await page.getByRole("button", { name: "Record expense", exact: true }).count(), 0);
        assert.equal(await page.getByRole("button", { name: "Add statement entry", exact: true }).count(), 0);
      }
      if (role === "Treasurer") {
        assert.equal(await page.getByRole("button", { name: "Bulk withdrawals", exact: true }).isVisible(), false);
        assert.equal(await page.getByRole("button", { name: "Collections", exact: true }).isVisible(), false);
      }
    }
    const help = page.locator(".support-note");
    await help.getByText("Contact Tereka support with your SACCO code and payment reference.").waitFor();
    assert.equal(await help.evaluate((card) => getComputedStyle(card).backgroundColor), "rgb(35, 73, 61)");
    assert.equal(await help.locator("span").evaluate((text) => getComputedStyle(text).color), "rgb(225, 238, 232)");
    const menu = page.getByRole("navigation", { name: "Portal navigation" });
    if (width <= 767) {
      const layout = await menu.evaluate((nav) => ({
        overflow: nav.scrollWidth > nav.clientWidth,
        wraps: getComputedStyle(nav).flexWrap,
        followsHeader: nav.getBoundingClientRect().top === document.querySelector(".topbar").getBoundingClientRect().bottom,
      }));
      assert.deepEqual(layout, { overflow: true, wraps: "nowrap", followsHeader: true });
      assert.ok(await menu.evaluate((nav) => {
        nav.scrollLeft = nav.scrollWidth;
        return nav.scrollLeft > 0;
      }));
      assert.ok(await help.evaluate((footer) =>
        footer.getBoundingClientRect().top >= document.querySelector(".workspace").getBoundingClientRect().bottom));
      await page.setViewportSize({ width: 700, height: 850 });
      assert.equal(await menu.evaluate((nav) => getComputedStyle(nav).flexWrap), "nowrap");
      assert.ok(await help.evaluate((footer) =>
        footer.getBoundingClientRect().top >= document.querySelector(".workspace").getBoundingClientRect().bottom));
      await page.setViewportSize({ width: 768, height: 850 });
      await page.locator(".side-card > .portal-nav").waitFor();
      assert.equal(await page.locator(".side-card > footer.support-note").count(), 1);
    } else {
      assert.equal(await page.locator(".side-card > .portal-nav").count(), 1);
      assert.equal(await page.locator(".side-card > footer.support-note").count(), 1);
    }
    await page.close();
  }
  console.log("Member and staff portal checks passed at 320px and 390px.");
} finally {
  await browser.close();
}
