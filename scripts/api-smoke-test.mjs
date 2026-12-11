import { spawn } from "node:child_process";
import { createHmac } from "node:crypto";

const externalBaseUrl = process.env.API_BASE_URL?.replace(/\/$/, "");
const productionWorkflow = Boolean(externalBaseUrl);
const port = Number(process.env.API_SMOKE_PORT || 5199);
const baseUrl = externalBaseUrl || `http://127.0.0.1:${port}/api/v1`;

const server = externalBaseUrl
  ? null
  : spawn(process.execPath, ["server.mjs"], {
      cwd: new URL("..", import.meta.url),
      env: {
        ...process.env,
        PORT: String(port),
        SACCO_NODE_API_ENABLED: "true",
        SACCO_DEMO_FALLBACK_REASON: "api-smoke-test"
      },
      stdio: ["ignore", "pipe", "pipe"]
    });

let output = "";
server?.stdout.on("data", (chunk) => {
  output += chunk.toString();
});
server?.stderr.on("data", (chunk) => {
  output += chunk.toString();
});

try {
  await waitForServer();

  const healthResponse = await raw("GET", "/health");
  assert(healthResponse.headers.get("x-content-type-options") === "nosniff", "API responses should include nosniff security header");
  assert(healthResponse.headers.get("x-frame-options") === "DENY", "API responses should deny framing");
  assert(healthResponse.headers.get("referrer-policy") === "no-referrer", "API responses should suppress referrer leakage");
  const health = await healthResponse.json();
  assert(health.data.ok === true, "Health endpoint should return ok=true");

  const login = await api("POST", "/auth/login", {
    saccoCode: "PLATFORM",
    username: "admin@platform.local",
    email: "admin@platform.local",
    password: "Admin@12345"
  });
  assert(login.data.token, "Login should return a token");

  const platformToken = login.data.token;
  const tenants = await api("GET", "/tenants", null, platformToken);
  assert(tenants.data.length >= 3, "Platform admin should list all seeded tenants");

  const platformOperations = await api("GET", "/operations/status", null, platformToken);
  assert(platformOperations.data.scope === "platform", "Platform operations status should default to platform scope");
  assert(platformOperations.data.database.reachable === true, "Operations status should report database reachability");
  assert(platformOperations.data.counts.tenants >= 3, "Platform operations status should include tenant counts");
  assert(Array.isArray(platformOperations.data.alerts), "Operations status should include alert objects");

  const tenant = await api("POST", "/tenants", {
    name: `Smoke SACCO ${Date.now()}`,
    abbreviation: "SMS",
    registrationNo: `COOP-SMOKE-${Date.now()}`,
    district: "Nairobi",
    country: "Kenya",
    localeCode: "en-KE",
    currencyCode: "KES",
    currencyDigits: 0,
    licenseExpiry: "2027-12-31",
    packageId: "starter"
  }, platformToken);
  assert(tenant.data.id, "Tenant creation should return a tenant");
  assert(tenant.data.status === "pending_review", "New tenant should start pending review");
  assert(tenant.data.currencyCode === "KES", "Tenant creation should preserve currency settings");

  const approvedTenant = await api("PATCH", `/tenants/${tenant.data.id}/status`, { status: "approved" }, platformToken);
  assert(approvedTenant.data.status === "approved", "Tenant status should update to approved");

  const createdTenantProfile = await api("GET", `/tenants/${tenant.data.id}/profile`, null, platformToken);
  assert(createdTenantProfile.data.legalName === tenant.data.name, "New tenants should receive a default SACCO profile");

  const updatedTenantProfile = await api("PATCH", `/tenants/${tenant.data.id}/profile`, {
    legalName: `${tenant.data.name} Limited`,
    tin: "1009998887",
    umraLicenseNo: "UMRA-SMOKE-2026",
    cooperativeRegistrationNo: tenant.data.registrationNo,
    address: "Smoke test address",
    email: "profile-smoke@example.local",
    phone: "+256700222333",
    website: "https://profile-smoke.example.local"
  }, platformToken);
  assert(updatedTenantProfile.data.umraLicenseNo === "UMRA-SMOKE-2026", "SACCO profile should update licence details");
  assert(updatedTenantProfile.data.email === "profile-smoke@example.local", "SACCO profile should update contact details");

  const packages = await api("GET", "/subscription-packages", null, platformToken);
  assert(packages.data.length >= 3, "Subscription packages should be listed");
  assert(packages.data.some((pkg) => packagePrice(pkg) === 1200000 && packageMemberLimit(pkg) === 500), "Starter fixed tier should be retained for 251-500 members");
  assert(packages.data.some((pkg) => packagePrice(pkg) === 2500000 && packageMemberLimit(pkg) === 1000), "Growth fixed tier should be retained for 501-1,000 members");
  assert(packages.data.some((pkg) => packagePrice(pkg) === 5000000 && packageMemberLimit(pkg) === 2500), "Scale fixed tier should be retained for 1,001-2,500 members");
  assert(packages.data.some((pkg) => packagePrice(pkg) === 8000000 && packageMemberLimit(pkg) === 5000), "Enterprise fixed tier should be retained for 2,501-5,000 members");
  assert(packages.data.some((pkg) => packagePrice(pkg) === 12000000 && packageMemberLimit(pkg) === 10000), "Enterprise plus fixed tier should be retained for 5,001-10,000 members");

  const subscriptions = await api("GET", "/subscriptions", null, platformToken);
  assert(subscriptions.data.length >= 2, "Platform admin should list subscriptions");
  assert(subscriptions.data.every((subscription) => subscription.tierId), "Subscriptions should include a billing tier");
  const perMemberSubscriptions = subscriptions.data.filter((subscription) => subscription.tierId === "per_member");
  assert(perMemberSubscriptions.length >= 1, "Seed data should include per-member subscriptions");
  assert(perMemberSubscriptions.every((subscription) =>
    Number(subscription.amount) === Number(subscription.billableMembers) * Number(subscription.unitPrice)
  ), "Per-member subscriptions should bill every registered member at the configured unit price");
  const pendingSubscription = subscriptions.data.find((subscription) => Number(subscription.amount) > Number(subscription.paid));
  assert(pendingSubscription, "Seed data should include a subscription with an outstanding balance");
  const payment = await api("POST", `/subscriptions/${pendingSubscription.id}/payments`, {
    amount: Number(pendingSubscription.amount) - Number(pendingSubscription.paid),
    channel: "manual",
    externalReference: `SMOKE-PAY-${Date.now()}`
  }, platformToken);
  assert(payment.data.subscription.status === "active", "Subscription payment should activate paid subscription");

  const user = await api("POST", "/users", {
    tenantId: "tenant_green",
    fullName: "Sprint Smoke User",
    email: `smoke-${Date.now()}@greenvalley.local`,
    password: "Sacco@12345"
  }, platformToken);
  assert(user.data.id, "User creation should return a public user");
  assert(!("passwordHash" in user.data), "Public user should not expose password hash");

  const saccoLogin = await api("POST", "/auth/login", {
    saccoCode: "GREE",
    username: "admin@greenvalley.local",
    email: "admin@greenvalley.local",
    password: "Sacco@12345"
  });
  const saccoToken = saccoLogin.data.token;
  let treasurerToken = saccoToken;

  if (productionWorkflow) {
    const treasurerLogin = await api("POST", "/auth/login", {
      saccoCode: "GREE",
      username: "rsembajjwe1@gmail.com",
      email: "rsembajjwe1@gmail.com",
      password: "Treasurer@123456"
    });
    treasurerToken = treasurerLogin.data.token;
  }

  if (productionWorkflow) {
    await prepareProductionMobileMoney({
      platformToken,
      saccoToken,
      tenant: tenants.data.find((candidate) => candidate.id === "tenant_green")
    });
  }

  const saccoProfile = await api("GET", "/tenants/tenant_green/profile", null, saccoToken);
  assert(saccoProfile.data.tenantId === "tenant_green", "SACCO admin should read own tenant profile");

  const saccoOperations = await api("GET", "/operations/status", null, saccoToken);
  assert(saccoOperations.data.scope === "tenant_green", "SACCO operations status should use own tenant scope");
  assert(saccoOperations.data.counts.tenants === 1, "SACCO operations status should expose one tenant");

  const platformGreenOperations = await api("GET", "/operations/status?tenantId=tenant_green", null, platformToken);
  assert(platformGreenOperations.data.scope === "tenant_green", "Platform operations status should support tenant scoping");

  const crossTenantOperations = await raw("GET", "/operations/status?tenantId=tenant_lake", null, saccoToken);
  assert(crossTenantOperations.status === 403, "SACCO operations status should reject another tenant scope");

  const crossTenantProfile = await raw("GET", "/tenants/tenant_lake/profile", null, saccoToken);
  assert(crossTenantProfile.status === 403, "SACCO admin should not read another tenant profile");

  const invalidProfileEmail = await raw("PATCH", "/tenants/tenant_green/profile", { email: "not-an-email" }, saccoToken);
  assert(invalidProfileEmail.status === 400, "SACCO profile should reject invalid emails");

  const permissions = await api("GET", "/permissions", null, saccoToken);
  assert(permissions.data.length >= 20, "Permission catalog should include the core modules");
  assert(permissions.data.some((permission) => permission.id === "roles:create"), "Permission catalog should include role creation");

  const roles = await api("GET", "/roles", null, saccoToken);
  assert(roles.data.length >= 2, "SACCO admin should list own roles");
  assert(roles.data.every((role) => role.tenantId === "tenant_green"), "Roles must be tenant-scoped");

  const customRole = await api("POST", "/roles", {
    name: `Smoke Cashier ${Date.now()}`,
    permissionIds: ["members:view", "roles:view", "members:view"]
  }, saccoToken);
  assert(customRole.data.tenantId === "tenant_green", "Custom role should be created in authenticated tenant");
  assert(customRole.data.permissionIds.length === 2, "Custom role should deduplicate permissions");

  const duplicateRole = await raw("POST", "/roles", {
    name: customRole.data.name,
    permissionIds: ["members:view"]
  }, saccoToken);
  assert(duplicateRole.status === 409, "Role names should be unique per tenant");

  const unknownPermissionRole = await raw("POST", "/roles", {
    name: `Unknown Permission ${Date.now()}`,
    permissionIds: ["members:view", "unknown:permission"]
  }, saccoToken);
  assert(unknownPermissionRole.status === 400, "Roles should reject unknown permissions");

  const crossTenantRole = await raw("POST", "/roles", {
    tenantId: "tenant_lake",
    name: "Cross Tenant Role"
  }, saccoToken);
  assert(crossTenantRole.status === 403, "SACCO admin should not create another tenant role");

  const initialAssignment = await api("GET", `/users/${user.data.id}/roles`, null, saccoToken);
  assert(initialAssignment.data.userId === user.data.id, "User role assignment should identify the user");

  const assignedRoles = await api("PUT", `/users/${user.data.id}/roles`, {
    roleIds: [customRole.data.id, customRole.data.id]
  }, saccoToken);
  assert(assignedRoles.data.roleIds.length === 1, "User role assignment should deduplicate roles");
  assert(assignedRoles.data.roleIds[0] === customRole.data.id, "User role assignment should store the selected role");

  const emptyAssignment = await raw("PUT", `/users/${user.data.id}/roles`, { roleIds: [] }, saccoToken);
  assert(emptyAssignment.status === 400, "User role assignment should require at least one role");

  const crossTenantAssignment = await raw("PUT", `/users/${user.data.id}/roles`, { roleIds: ["role_platform_admin"] }, saccoToken);
  assert(crossTenantAssignment.status === 400, "User role assignment should reject cross-tenant roles");

  const loanCheckerRole = await api("POST", "/roles", {
    tenantId: "tenant_green",
    name: `Smoke Loan Checker ${Date.now()}`,
    permissionIds: ["loans:view", "loans:approve", "loans:disburse", "transactions:approve"]
  }, platformToken);
  await api("PUT", `/users/${user.data.id}/roles`, {
    roleIds: [loanCheckerRole.data.id]
  }, saccoToken);

  const approvalWorkflows = await api("GET", "/approval-workflows", null, saccoToken);
  assert(Array.isArray(approvalWorkflows.data), "Approval workflows should return a list for SACCO staff");
  assert(approvalWorkflows.data.every((workflow) => workflow.tenantId === "tenant_green"), "Approval workflows must be tenant-scoped to the authenticated SACCO");

  const memberLogin = await api("POST", "/member-auth/login", {
    saccoCode: "GREE",
    identifier: "GREE-0001",
    password: "Member@12345"
  });
  const memberToken = memberLogin.data.token;
  assert(memberLogin.data.member.membershipNo === "GREE-0001", "Member login should return the member profile");
  const initialMemberSavings = Number(memberLogin.data.balances.savings);
  assert(initialMemberSavings > 0, "Member login should return posted savings balance");
  assert(!("passwordHash" in memberLogin.data.member), "Member profile should not expose password hash");

  const memberSession = await api("GET", "/member-auth/me", null, memberToken);
  assert(memberSession.data.member.id === memberLogin.data.member.id, "Member session should return the logged-in member");
  assert(memberSession.data.tenant.id === "tenant_green", "Member session should include tenant context");

  const initialMobileDashboard = await api("GET", "/member-auth/mobile-dashboard", null, memberToken);
  assert(initialMobileDashboard.data.serverConfirmed === true, "Mobile dashboard should be server-confirmed");
  assert(initialMobileDashboard.data.lastUpdatedAt, "Mobile dashboard should include a last-updated timestamp");
  assert(Number(initialMobileDashboard.data.balances.savings) === initialMemberSavings, "Mobile dashboard should include member balances");

  const mobileLoanRequest = {
    product: "Emergency Loan",
    amount: 650000,
    repaymentMonths: 8,
    purpose: "Mobile emergency application"
  };
  let mobileLoan = null;
  if (productionWorkflow) {
    const rejectedMobileLoan = await raw("POST", "/member-auth/mobile-loans", mobileLoanRequest, memberToken);
    const rejectedMobileLoanBody = await rejectedMobileLoan.json();
    assert(rejectedMobileLoan.status === 409, "Production mobile loans should require the signed paper requisition");
    assert(rejectedMobileLoanBody.error?.code === "SIGNED_LOAN_FORM_REQUIRED", "Unsigned mobile loans should return the signed-form error");
  } else {
    mobileLoan = await api("POST", "/member-auth/mobile-loans", mobileLoanRequest, memberToken);
    assert(mobileLoan.data.status === "submitted", "Mobile loan application should start submitted");
    assert(mobileLoan.data.memberId === memberLogin.data.member.id, "Mobile loan must be submitted for the authenticated member");
    assert(mobileLoan.data.channel === "mobile", "Mobile loan should be marked as mobile-originated");
  }

  const mobileComplaint = await api("POST", "/member-auth/mobile-complaints", {
    subject: "Offline draft smoke complaint",
    category: "service",
    priority: "medium",
    description: "Synced from a mobile offline draft"
  }, memberToken);
  assert(mobileComplaint.data.status === "open", "Synced mobile complaint should start open");
  assert((mobileComplaint.data.member?.id ?? mobileComplaint.data.memberId) === memberLogin.data.member.id, "Synced mobile complaint should belong to the authenticated member");
  assert(mobileComplaint.data.channel === "mobile_offline_sync", "Synced complaint should record the offline sync channel");

  const failedRequestReference = `MM-REQ-FAIL-${Date.now()}`;
  const failedPaymentRequest = await api("POST", "/integrations/mobile-money/payment-requests", {
    // Production SACCO collections require a separately verified Relworx wallet. Exercise the
    // platform-owned demo rail here so readiness never initiates a real customer collection.
    purpose: productionWorkflow ? "personal_app_fee" : "savings_deposit",
    amount: 5000,
    payerPhone: "+256700000001",
    externalReference: failedRequestReference,
    provider: "mtn"
  }, memberToken);
  assert(failedPaymentRequest.data.status === "pending_demo_callback", "Member mobile-money request should wait for callback posting");
  assert(failedPaymentRequest.data.tenantId === "tenant_green", "Member payment request should inherit member SACCO scope");

  const memberStatusUpdate = await raw("PATCH", `/integrations/mobile-money/payment-requests/${failedPaymentRequest.data.id}/status`, {
    status: "failed",
    reason: "Member cannot close staff exception"
  }, memberToken);
  assert(memberStatusUpdate.status === 401, "Member token must not update payment request status");

  // Production policy reserves accounting:post for the SACCO Treasurer.
  const paymentRequestManagerToken = treasurerToken;
  const invalidStatusUpdate = await raw("PATCH", `/integrations/mobile-money/payment-requests/${failedPaymentRequest.data.id}/status`, {
    status: "waiting",
    reason: "Invalid status"
  }, paymentRequestManagerToken);
  assert(invalidStatusUpdate.status === 400, "Staff status update should reject unsupported payment request states");

  const failedStatusUpdate = await api("PATCH", `/integrations/mobile-money/payment-requests/${failedPaymentRequest.data.id}/status`, {
    status: "failed",
    reason: "Provider prompt expired during smoke test"
  }, paymentRequestManagerToken);
  assert(failedStatusUpdate.data.status === "failed", "SACCO staff should be able to close stale payment requests");

  const mobileMoneyReference = `MM-SMOKE-${Date.now()}`;
  let callbackPaymentRequest = null;
  if (productionWorkflow) {
    const unavailableCollection = await raw("POST", "/integrations/mobile-money/payment-requests", {
      purpose: "savings_deposit",
      amount: 30000,
      payerPhone: "+256700000001",
      externalReference: mobileMoneyReference,
      provider: "mtn"
    }, memberToken);
    const unavailableCollectionBody = await unavailableCollection.json();
    assert(unavailableCollection.status === 503, "Unconfigured production collections should be unavailable");
    assert(
      unavailableCollectionBody.error?.code === "PAYMENT_NETWORK_UNAVAILABLE",
      "Unconfigured production collections should return the network-unavailable error"
    );
  } else {
    callbackPaymentRequest = await api("POST", "/integrations/mobile-money/payment-requests", {
      purpose: "savings_deposit",
      amount: 30000,
      payerPhone: "+256700000001",
      externalReference: mobileMoneyReference,
      provider: "mtn"
    }, memberToken);
  }
  const mobileMoneyCallback = await api("POST", "/integrations/mobile-money/callback", {
    tenantId: "tenant_green",
    memberIdentifier: "GREE-0001",
    purpose: "savings_deposit",
    amount: 30000,
    externalReference: mobileMoneyReference,
    provider: "smoke_mobile_money",
    receivedAt: "2026-07-15T08:00:00.000Z"
  });
  assert(mobileMoneyCallback.data.resourceType === "financial_transaction", "Collection callback should create a financial transaction");
  assert(mobileMoneyCallback.data.resourceId, "Collection callback should reference the financial transaction");
  if (productionWorkflow) {
    assert(mobileMoneyCallback.data.status === "pending_approval", "Provider-confirmed mobile-money callback should await financial approval");
    const approvedMobileMoneyTransaction = await api("PATCH", `/financial-transactions/${mobileMoneyCallback.data.resourceId}/status`, {
      status: "posted"
    }, treasurerToken);
    assert(approvedMobileMoneyTransaction.data.status === "posted", "SACCO checker should approve the provider-confirmed transaction");
  } else {
    assert(mobileMoneyCallback.data.status === "posted", "Demo callback should post immediately");
  }

  if (callbackPaymentRequest) {
    const postedStatusUpdate = await raw("PATCH", `/integrations/mobile-money/payment-requests/${callbackPaymentRequest.data.id}/status`, {
      status: "cancelled",
      reason: "Cannot cancel a posted request"
    }, saccoToken);
    assert(postedStatusUpdate.status === 409, "Posted payment request should not be manually cancelled");
  }

  const duplicateMobileMoneyCallback = await api("POST", "/integrations/mobile-money/callback", {
    tenantId: "tenant_green",
    memberIdentifier: "GREE-0001",
    purpose: "savings_deposit",
    amount: 30000,
    externalReference: mobileMoneyReference,
    provider: "smoke_mobile_money",
    receivedAt: "2026-07-15T08:00:00.000Z"
  });
  assert(duplicateMobileMoneyCallback.data.duplicate === true, "Duplicate mobile-money callbacks should be idempotent");

  const loanRepaymentCallback = await api("POST", "/integrations/mobile-money/callback", {
    tenantId: "tenant_green",
    memberId: "member_green_amina",
    loanId: "loan_green_0001",
    purpose: "loan_repayment",
    amount: 50000,
    externalReference: `MM-LRP-SMOKE-${Date.now()}`,
    provider: "smoke_mobile_money",
    receivedAt: "2026-07-15T08:15:00.000Z"
  });
  assert(loanRepaymentCallback.data.resourceType === "loan_repayment", "Loan callback should create a loan repayment");
  assert(loanRepaymentCallback.data.resourceId, "Loan callback should reference the repayment");
  if (productionWorkflow) {
    assert(loanRepaymentCallback.data.status === "pending_approval", "Provider-confirmed loan repayment callback should await repayment approval");
    const approvedMobileMoneyRepayment = await api("POST", `/loans/loan_green_0001/repayments/${loanRepaymentCallback.data.resourceId}/decision`, {
      status: "posted",
      reason: "Provider-confirmed repayment approved by smoke checker"
    }, treasurerToken);
    assert(approvedMobileMoneyRepayment.data.status === "posted", "SACCO checker should approve the provider-confirmed repayment");
  } else {
    assert(loanRepaymentCallback.data.status === "posted", "Demo loan repayment callback should post immediately");
  }

  const refreshedMemberSession = await api("GET", "/member-auth/me", null, memberToken);
  const expectedSavingsAfterCollection = initialMemberSavings + 30000;
  assert(Number(refreshedMemberSession.data.balances.savings) === expectedSavingsAfterCollection, "Mobile-money collection should update member savings once");

  const refreshedMobileDashboard = await api("GET", "/member-auth/mobile-dashboard", null, memberToken);
  assert(Number(refreshedMobileDashboard.data.balances.savings) === expectedSavingsAfterCollection, "Mobile dashboard should refresh after confirmed payment");
  if (mobileLoan) {
    assert(refreshedMobileDashboard.data.loans.some((loan) => loan.id === mobileLoan.data.id), "Mobile dashboard should include submitted mobile loan");
  }
  assert(refreshedMobileDashboard.data.notifications.length >= 1, "Mobile dashboard should include latest notifications");

  const memberNotifications = await api("GET", "/member-auth/notifications", null, memberToken);
  assert(memberNotifications.data.some((notification) => notification.eventType === "payment_received"), "Member should receive payment notification");
  assert(memberNotifications.data.some((notification) => notification.eventType === "loan_repayment_received"), "Member should receive loan repayment notification");
  assert(memberNotifications.data.some((notification) => notification.eventType === "complaint_synced"), "Member should receive complaint sync notification");

  const mobileMoneyCallbacks = await api("GET", "/integrations/mobile-money/callbacks", null, saccoToken);
  assert(mobileMoneyCallbacks.data.some((callback) => callback.externalReference === mobileMoneyReference), "SACCO admin should list tenant mobile-money callbacks");

  const notificationDeliveries = await api("GET", "/notifications/deliveries", null, saccoToken);
  assert(notificationDeliveries.data.some((delivery) => delivery.channel === "sms" && delivery.status === "sent"), "SACCO admin should see SMS delivery history");
  assert(
    notificationDeliveries.data.some((delivery) =>
      delivery.eventType === "payment_request_closed" &&
      delivery.resourceId === failedPaymentRequest.data.id &&
      delivery.message.includes("Provider prompt expired during smoke test")
    ),
    "SACCO admin should see staff alert when a payment request is manually closed"
  );

  const providerEvidence = await api("GET", "/notifications/provider-evidence", null, saccoToken);
  assert(providerEvidence.data.notificationDeliveries >= 2, "Provider evidence should include notification delivery totals");
  assert(providerEvidence.data.mobileMoney.callbacksReceived >= 1, "Provider evidence should include mobile-money callbacks");
  assert(providerEvidence.data.mobileMoney.providerOptions.length >= 1, "Provider evidence should include active payment rails");
  assert(providerEvidence.data.mobileMoney.reconciliationSummary, "Provider evidence should include reconciliation job summary");
  assert(providerEvidence.data.evidenceStatus, "Provider evidence should include an overall status");

  const providerJobRuns = await api("GET", "/notifications/provider-job-runs", null, saccoToken);
  assert(Array.isArray(providerJobRuns.data), "SACCO admin should see provider job run history");

  const reconciliationRun = await api("POST", "/notifications/provider-job-runs/mobile-money-reconciliation", null, saccoToken);
  assert(reconciliationRun.data.status, "SACCO admin should run mobile-money reconciliation manually");

  const notificationTemplates = await api("GET", "/notification-templates", null, saccoToken);
  assert(notificationTemplates.data.some((template) => template.eventType === "payment_received"), "SACCO admin should see global notification templates");

  const template = await api("POST", "/notification-templates", {
    eventType: `smoke_event_${Date.now()}`,
    channel: "email",
    title: "Smoke notification",
    body: "Smoke notification body"
  }, saccoToken);
  assert(template.data.tenantId === "tenant_green", "New templates should belong to the authenticated SACCO");
  assert(template.data.status === "active", "New templates should default active");

  const updatedTemplate = await api("PATCH", `/notification-templates/${template.data.id}`, {
    title: "Updated smoke notification",
    status: "inactive"
  }, saccoToken);
  assert(updatedTemplate.data.title === "Updated smoke notification", "Notification templates should update title");
  assert(updatedTemplate.data.status === "inactive", "Notification templates should update status");

  const invalidTemplate = await raw("POST", "/notification-templates", {
    eventType: "bad template",
    channel: "fax",
    title: "Bad",
    body: "Bad"
  }, saccoToken);
  assert(invalidTemplate.status === 400, "Notification templates should reject unsupported channels");

  const globalTemplateUpdate = await raw("PATCH", "/notification-templates/template_payment_received", {
    status: "inactive"
  }, saccoToken);
  assert(globalTemplateUpdate.status === 403, "SACCO admin should not update global notification templates");

  const saccoSubscriptions = await api("GET", "/subscriptions", null, saccoToken);
  assert(saccoSubscriptions.data.every((subscription) => subscription.tenantId === "tenant_green"), "SACCO subscription list must be tenant-scoped");

  const paymentDenied = await raw("POST", `/subscriptions/${pendingSubscription.id}/payments`, { amount: 1 }, saccoToken);
  assert(paymentDenied.status === 403, "SACCO admin should not record platform subscription payments");

  const denied = await raw("GET", "/tenants/tenant_lake", null, saccoToken);
  assert(denied.status === 403, "SACCO admin should be blocked from another tenant");

  const audit = await api("POST", "/audit-events", {
    action: "Smoke test audit event",
    resourceType: "test",
    resourceId: "api-smoke-test"
  }, saccoToken);
  assert(audit.data.id, "Audit event should be created");

  const branches = await api("GET", "/branches", null, saccoToken);
  assert(branches.data.length >= 2, "SACCO admin should list own branches");
  assert(branches.data.every((branch) => branch.tenantId === "tenant_green"), "SACCO branch list must be tenant-scoped");

  const branch = await api("POST", "/branches", {
    code: `SM${Date.now().toString().slice(-5)}`,
    name: "Smoke Test Branch",
    address: "Temporary test location"
  }, saccoToken);
  assert(branch.data.id, "Branch creation should return a branch");
  assert(branch.data.tenantId === "tenant_green", "Branch should be created in authenticated tenant");

  const member = await api("POST", "/members", {
    branchId: branch.data.id,
    fullName: "Smoke Test Member",
    phone: "+256700123456",
    email: "member-smoke@example.local",
    nationalId: `SMOKE-${Date.now()}`,
    memberType: "individual",
    kycStatus: "pending_verification"
  }, saccoToken);
  assert(member.data.id, "Member creation should return a member");
  assert(member.data.status === "pending_approval", "New member should start pending approval");

  const status = await api("PATCH", `/members/${member.data.id}/status`, { status: "active" }, saccoToken);
  assert(status.data.status === "active", "Member status should update");
  assert(!("passwordHash" in status.data), "Member responses should not expose password hashes");
  assert("savingsBalance" in status.data, "Member responses should include savings balance");

  const listedMembers = await api("GET", "/members", null, saccoToken);
  assert(listedMembers.data.every((item) => !("passwordHash" in item)), "Member lists should not expose password hashes");
  assert(listedMembers.data.some((item) => item.membershipNo === "GREE-0001" && item.savingsBalance > 0), "Member lists should include computed balances");

  const importTemplate = await api("GET", "/members/import-template", null, saccoToken);
  assert(importTemplate.data.tenantId === "tenant_green", "Member import template should use the authenticated tenant");
  assert(importTemplate.data.filename === "member-import-template-tenant_green.csv", "Member import template should include tenant filename");
  assert(importTemplate.data.headers.includes("branchId"), "Member import template should include branchId header");
  assert(importTemplate.data.sampleRows[0].branchId === branch.data.id || importTemplate.data.sampleRows[0].branchId === "branch_green_main", "Member import template should include a tenant branch");
  assert(importTemplate.data.csv.startsWith("membershipNo,branchId,fullName"), "Member import template should include CSV content");

  const deniedImportTemplate = await raw("GET", "/members/import-template?tenantId=tenant_lake", null, saccoToken);
  assert(deniedImportTemplate.status === 403, "SACCO admin should not fetch another tenant import template");

  const lakeImportTemplate = await api("GET", "/members/import-template?tenantId=tenant_lake", null, platformToken);
  assert(lakeImportTemplate.data.tenantId === "tenant_lake", "Platform admin should fetch tenant-specific import templates");
  assert(lakeImportTemplate.data.sampleRows[0].branchId === "branch_lake_main", "Import template should use requested tenant branch defaults");

  const document = await api("POST", `/members/${member.data.id}/documents`, {
    documentType: "national_id",
    storageKey: `tenant_green/members/${member.data.id}/national-id.pdf`
  }, saccoToken);
  assert(document.data.id, "Member document metadata should be created");

  const documents = await api("GET", `/members/${member.data.id}/documents`, null, saccoToken);
  assert(documents.data.some((item) => item.id === document.data.id), "Member documents should be listed");

  const nextOfKin = await api("POST", `/members/${member.data.id}/next-of-kin`, {
    fullName: "Smoke Kin",
    relationship: "Spouse",
    phone: "+256700999888",
    address: "Smoke address",
    primaryContact: true
  }, saccoToken);
  assert(nextOfKin.data.relationship === "spouse", "Next of kin relationship should be normalized");
  assert(nextOfKin.data.primaryContact === true, "Next of kin should keep primary contact flag");

  const nextOfKinList = await api("GET", `/members/${member.data.id}/next-of-kin`, null, saccoToken);
  assert(nextOfKinList.data.some((item) => item.id === nextOfKin.data.id), "Next of kin should be listed");

  const beneficiary = await api("POST", `/members/${member.data.id}/beneficiaries`, {
    fullName: "Smoke Beneficiary",
    relationship: "Child",
    phone: "+256701999888",
    allocationPercent: 60
  }, saccoToken);
  assert(beneficiary.data.relationship === "child", "Beneficiary relationship should be normalized");
  assert(beneficiary.data.allocationPercent === 60, "Beneficiary allocation should be returned");

  const beneficiaryList = await api("GET", `/members/${member.data.id}/beneficiaries`, null, saccoToken);
  assert(beneficiaryList.data.some((item) => item.id === beneficiary.data.id), "Beneficiaries should be listed");

  const excessiveBeneficiary = await raw("POST", `/members/${member.data.id}/beneficiaries`, {
    fullName: "Too Much Smoke",
    relationship: "Sibling",
    allocationPercent: 41
  }, saccoToken);
  assert(excessiveBeneficiary.status === 400, "Beneficiary allocations should not exceed 100 percent");

  const loans = await api("GET", "/loans", null, saccoToken);
  assert(loans.data.length >= 2, "SACCO admin should list own loan files");
  assert(loans.data.every((loan) => loan.tenantId === "tenant_green"), "Loan list must be tenant-scoped");

  const loanRequest = {
    memberId: member.data.id,
    product: "Development Loan",
    amount: 1200000,
    repaymentMonths: 12,
    purpose: "Smoke test working capital",
    signedFormReference: "SMOKE-LOAN-FORM-001",
    ...(productionWorkflow ? {
      signedDisbursementOn: kampalaDate(),
      paperSignerOffice: "chairperson",
      treasurerConfirmedEligibility: true,
      paidChannel: "cash"
    } : {})
  };
  let loan;
  if (productionWorkflow) {
    const loanWithoutGuarantor = await raw("POST", "/loans", loanRequest, saccoToken);
    const loanWithoutGuarantorBody = await loanWithoutGuarantor.json();
    assert(loanWithoutGuarantor.status === 400, "Loan creation should require guarantors when savings do not cover the total payable");
    assert(loanWithoutGuarantorBody.error?.code === "GUARANTOR_REQUIRED", "Loan creation should identify missing guarantor cover");

    const selfGuaranteedLoan = await raw("POST", "/loans", {
      ...loanRequest,
      guarantorMemberIds: [member.data.id]
    }, saccoToken);
    assert(selfGuaranteedLoan.status === 409, "Borrower should not guarantee their own loan");

    loan = await api("POST", "/loans", {
      ...loanRequest,
      guarantorMemberIds: ["member_green_grace"]
    }, saccoToken);
  } else {
    loan = await api("POST", "/loans", loanRequest, saccoToken);
  }
  assert(loan.data.id, "Loan application should be created");
  let disbursedLoan;
  if (productionWorkflow) {
    assert(loan.data.status === "active", "A signed paid loan form should record an active loan");
    assert(loan.data.stage === "Disbursed", "A signed paid loan form should record the disbursement");
    assert(loan.data.guarantors === 1, "Signed guarantor should be recorded with the loan application");
    const guarantors = await api("GET", `/loans/${loan.data.id}/guarantors`, null, saccoToken);
    const recordedGuarantor = guarantors.data.find((item) => item.memberId === "member_green_grace");
    assert(recordedGuarantor?.status === "accepted", "Loan creation should record the signed guarantor as accepted");
    assert(recordedGuarantor?.signedAt, "Loan creation should confirm the guarantor signature from the signed form");
    disbursedLoan = loan;
  } else {
    assert(loan.data.status === "submitted", "New loan application should start submitted");
    assert(loan.data.stage === "Credit Appraisal", "New loan application should enter credit appraisal");

    const earlyDisbursement = await raw("POST", `/loans/${loan.data.id}/disburse`, null, saccoToken);
    assert(earlyDisbursement.status === 409, "Loan should not disburse before approval");

    const earlyRepayment = await raw("POST", `/loans/${loan.data.id}/repayments`, {
      amount: 1000,
      channel: "cash",
      reference: `SMOKE-EARLY-LRP-${Date.now()}`
    }, saccoToken);
    assert(earlyRepayment.status === 409, "Loan should not receive repayment before disbursement");

    const approvalWithoutGuarantor = await raw("PATCH", `/loans/${loan.data.id}/status`, { status: "approved" }, saccoToken);
    assert(approvalWithoutGuarantor.status === 409, "Loan should require an accepted guarantor before approval");

    const selfGuarantee = await raw("POST", `/loans/${loan.data.id}/guarantors`, {
      memberId: member.data.id,
      guaranteedAmount: 100000
    }, saccoToken);
    assert(selfGuarantee.status === 409, "Borrower should not guarantee their own loan");

    const guarantor = await api("POST", `/loans/${loan.data.id}/guarantors`, {
      memberId: "member_green_amina",
      guaranteedAmount: 1200000
    }, saccoToken);
    assert(guarantor.data.status === "pending", "Guarantor request should start pending");

    const memberGuarantorRequests = await api("GET", "/member-auth/guarantor-requests", null, memberToken);
    assert(memberGuarantorRequests.data.some((request) => request.id === guarantor.data.id), "Member should see their guarantor request");

    const acceptedGuarantor = await api("PATCH", `/member-auth/guarantor-requests/${guarantor.data.id}/status`, {
      status: "accepted"
    }, memberToken);
    assert(acceptedGuarantor.data.status === "accepted", "Member should accept guarantor request");

    const approvalWithoutSignature = await raw("PATCH", `/loans/${loan.data.id}/status`, { status: "approved" }, saccoToken);
    assert(approvalWithoutSignature.status === 409, "Loan should require a confirmed guarantor signature before approval");

    const signedGuarantor = await api("PATCH", `/loans/${loan.data.id}/guarantors/${guarantor.data.id}/signature`, {
      signatureReference: "SMOKE-GUARANTOR-SIG-001"
    }, saccoToken);
    assert(signedGuarantor.data.signedAt, "Guarantor physical signature should be recorded before approval");

    const approvedLoan = await api("PATCH", `/loans/${loan.data.id}/status`, {
      status: "approved",
      paperApprovedByChairperson: true,
      paperApprovedByTreasurer: true,
      paperApprovalReference: "SMOKE-LOAN-MINUTE-001",
      paperApprovalApprovers: "Chairperson, Treasurer"
    }, saccoToken);
    assert(approvedLoan.data.status === "approved", "Loan should approve after guarantor acceptance");
    assert(approvedLoan.data.stage === "Ready for Disbursement", "Approved loan should be ready for disbursement");

    disbursedLoan = await api("POST", `/loans/${loan.data.id}/disburse`, null, saccoToken);
  }
  assert(disbursedLoan.data.status === "active", "Recorded loan should become active on disbursement");
  assert(disbursedLoan.data.balance === disbursedLoan.data.totalPayable, "Disbursed loan balance should equal total payable");
  assert(Number(disbursedLoan.data.interestRate) > 0, "Disbursed loan should expose product interest rate");
  assert(Number(disbursedLoan.data.interestAmount) > 0, "Disbursed loan should calculate total interest");
  assert(Number(disbursedLoan.data.totalPayable) > Number(disbursedLoan.data.amount), "Disbursed loan should expose total payable");
  assert(Number(disbursedLoan.data.monthlyInstallment) > 0, "Disbursed loan should expose monthly installment");

  const initialSchedule = await api("GET", `/loans/${loan.data.id}/schedule`, null, saccoToken);
  assert(initialSchedule.data.length === loan.data.repaymentMonths, "Disbursed loan should generate one schedule row per repayment month");
  assert(initialSchedule.data.every((row) => Number(row.interestDue) > 0), "Schedule should include interest due per installment");
  assert(initialSchedule.data.every((row) => ["due", "upcoming", "arrears"].includes(row.status)), "New schedule rows should be open before repayments");

  const repaymentPayload = {
    amount: 200000,
    channel: "cash",
    reference: `SMOKE-LRP-${Date.now()}`
  };
  const repayment = await api("POST", `/loans/${loan.data.id}/repayments`, repaymentPayload, treasurerToken);
  assert(repayment.data.id, "Loan repayment should be recorded");
  const loansAfterRepayment = await api("GET", "/loans", null, saccoToken);
  const loanAfterRepayment = loansAfterRepayment.data.find((item) => item.id === loan.data.id);
  assert(loanAfterRepayment, "Loan list should include the repaid loan");
  assert(loanAfterRepayment.balance === disbursedLoan.data.totalPayable - repaymentPayload.amount, "Repayment should reduce the outstanding loan balance");
  assert(loanAfterRepayment.repaymentTotal === repaymentPayload.amount, "Loan should expose total repayments");
  assert(loanAfterRepayment.scheduledInstallments === loan.data.repaymentMonths, "Loan list should expose generated installment count");
  assert(["on_track", "arrears", "settled"].includes(loanAfterRepayment.scheduleStatus), "Loan list should expose schedule servicing status");

  const scheduleAfterRepayment = await api("GET", `/loans/${loan.data.id}/schedule`, null, saccoToken);
  assert(scheduleAfterRepayment.data.some((row) => row.status === "paid"), "Schedule should allocate repayments to earliest installments");
  assert(scheduleAfterRepayment.data.some((row) => Number(row.paidAmount) > 0), "Schedule should expose paid amount per installment");

  const duplicateRepayment = await raw("POST", `/loans/${loan.data.id}/repayments`, repaymentPayload, treasurerToken);
  assert(duplicateRepayment.status === 409, "Duplicate repayment reference should be rejected");

  const overpayment = await raw("POST", `/loans/${loan.data.id}/repayments`, {
    amount: 999999999,
    channel: "cash",
    reference: `SMOKE-OVERPAY-LRP-${Date.now()}`
  }, treasurerToken);
  assert(overpayment.status === 409, "Repayment should not exceed the outstanding balance");

  const invalidTenantLoan = await raw("POST", "/loans", {
    memberId: "member_lake_peter",
    product: "Agriculture Loan",
    amount: 500000,
    repaymentMonths: 8
  }, saccoToken);
  assert(invalidTenantLoan.status === 400, "SACCO admin should not create a loan for another tenant member");

  const products = await api("GET", "/financial-products", null, saccoToken);
  assert(products.data.length >= 3, "SACCO admin should list financial products");
  assert(products.data.every((product) => product.tenantId === "tenant_green"), "Financial products must be tenant-scoped");

  const product = await api("POST", "/financial-products", {
    productType: "savings",
    code: `SMK-SAV-${Date.now().toString().slice(-5)}`,
    name: "Smoke Savings",
    contributionAmount: 0,
    minimumBalance: 10000,
    interestRate: 1.5
  }, saccoToken);
  assert(product.data.id, "Financial product should be created");
  assert(product.data.productType === "savings", "Financial product should keep its type");

  const duplicateProduct = await raw("POST", "/financial-products", {
    productType: "savings",
    code: product.data.code,
    name: "Duplicate Smoke Savings",
    contributionAmount: 0,
    minimumBalance: 0
  }, saccoToken);
  assert(duplicateProduct.status === 409, "Financial product codes should be unique per tenant");

  const accounts = await api("GET", "/financial-accounts", null, saccoToken);
  assert(accounts.data.length >= 3, "SACCO admin should list financial accounts");
  assert(accounts.data.every((account) => account.tenantId === "tenant_green"), "Financial accounts must be tenant-scoped");

  const account = await api("POST", "/financial-accounts", {
    memberId: member.data.id,
    productId: product.data.id,
    accountType: "savings"
  }, treasurerToken);
  assert(account.data.id, "Financial account should be opened");
  assert(account.data.productCode === product.data.code, "Financial account should include product details");
  assert(account.data.membershipNo === member.data.membershipNo, "Financial account should include member details");

  const duplicateAccount = await raw("POST", "/financial-accounts", {
    memberId: member.data.id,
    productId: product.data.id,
    accountType: "savings"
  }, treasurerToken);
  assert(duplicateAccount.status === 409, "A member cannot open the same product account twice");

  const transactions = await api("GET", "/financial-transactions", null, saccoToken);
  assert(transactions.data.length >= 3, "SACCO admin should list own financial transactions");
  assert(transactions.data.every((transaction) => transaction.tenantId === "tenant_green"), "Financial transaction list must be tenant-scoped");

  const pendingSeededTransaction = transactions.data.find((item) => item.status === "pending_approval");
  assert(pendingSeededTransaction, "Seed data should include a pending financial transaction");
  const postedTransaction = await api("PATCH", `/financial-transactions/${pendingSeededTransaction.id}/status`, { status: "posted" }, platformToken);
  assert(postedTransaction.data.status === "posted", "Platform checker should post a pending financial transaction");
  assert(postedTransaction.data.checkerUserId, "Posted financial transaction should record a checker");

  const transaction = await api("POST", "/financial-transactions", {
    memberId: member.data.id,
    branchId: branch.data.id,
    type: "savings_deposit",
    channel: "cash",
    amount: 75000,
    narration: "Smoke test savings deposit"
  }, treasurerToken);
  assert(transaction.data.id, "Financial transaction should be created");
  assert(transaction.data.status === "posted", "New cash financial transaction should post immediately");
  assert(transaction.data.checkerUserId, "Posted cash transaction should record the receiving staff user as checker");

  const secondCashTransaction = await api("POST", "/financial-transactions", {
    memberId: member.data.id,
    branchId: branch.data.id,
    type: "savings_deposit",
    channel: "cash",
    amount: 15000,
    narration: "Smoke test second cash deposit"
  }, treasurerToken);
  assert(secondCashTransaction.data.reference !== transaction.data.reference, "Consecutive transactions must not reuse a reference");
  const tenantTransactions = await api("GET", "/financial-transactions", null, saccoToken);
  const references = tenantTransactions.data.map((item) => item.reference);
  assert(new Set(references).size === references.length, "Financial transaction references must be unique within a tenant");

  let overdraw;
  let withdrawal;
  if (productionWorkflow) {
    const overdrawQuote = await api(
      "GET",
      "/financial-transactions/withdrawals/quote?amount=100000000",
      null,
      treasurerToken
    );
    overdraw = await raw("POST", "/financial-transactions", {
      memberId: member.data.id,
      branchId: branch.data.id,
      type: "withdrawal",
      channel: "cash",
      amount: 100000000,
      expectedFee: overdrawQuote.data.fee,
      authorizationReference: `SMOKE-WITHDRAWAL-OVERDRAW-${Date.now()}`,
      narration: "Smoke test overdraw attempt"
    }, treasurerToken);

    const withdrawalQuote = await api(
      "GET",
      "/financial-transactions/withdrawals/quote?amount=1000",
      null,
      treasurerToken
    );
    const submittedWithdrawal = await api("POST", "/financial-transactions", {
      memberId: member.data.id,
      branchId: branch.data.id,
      type: "withdrawal",
      channel: "cash",
      amount: 1000,
      expectedFee: withdrawalQuote.data.fee,
      authorizationReference: `SMOKE-WITHDRAWAL-${Date.now()}`,
      narration: "Smoke test valid withdrawal"
    }, treasurerToken);
    assert(submittedWithdrawal.data.status === "pending_approval", "A signed withdrawal should await Chairperson approval");
    withdrawal = await api("PATCH", `/financial-transactions/${submittedWithdrawal.data.id}/status`, {
      status: "posted"
    }, saccoToken);
  } else {
    overdraw = await raw("POST", "/financial-transactions", {
      memberId: member.data.id,
      branchId: branch.data.id,
      type: "withdrawal",
      channel: "cash",
      amount: 100000000,
      narration: "Smoke test overdraw attempt"
    }, saccoToken);
    withdrawal = await api("POST", "/financial-transactions", {
      memberId: member.data.id,
      branchId: branch.data.id,
      type: "withdrawal",
      channel: "cash",
      amount: 1000,
      narration: "Smoke test valid withdrawal"
    }, saccoToken);
  }
  assert(overdraw.status === 409, "Withdrawal exceeding savings must be rejected");
  assert(withdrawal.data.status === "posted", "A withdrawal within the savings balance should post");

  const bankTransaction = await api("POST", "/financial-transactions", {
    memberId: member.data.id,
    branchId: branch.data.id,
    type: "savings_deposit",
    channel: "bank",
    amount: 25000,
    narration: "Smoke test bank deposit"
  }, treasurerToken);
  assert(bankTransaction.data.status === "pending_approval", "New bank financial transaction should require approval");

  const makerDecision = await raw("PATCH", `/financial-transactions/${bankTransaction.data.id}/status`, { status: "posted" }, treasurerToken);
  assert(makerDecision.status === 409, "Maker should not approve their own non-cash financial transaction");

  const rejectedTransaction = await api("PATCH", `/financial-transactions/${bankTransaction.data.id}/status`, {
    status: "rejected",
    reason: "Smoke test rejection"
  }, platformToken);
  assert(rejectedTransaction.data.status === "rejected", "Checker should reject a pending financial transaction");
  assert(rejectedTransaction.data.rejectionReason === "Smoke test rejection", "Rejected transaction should record the reason");

  const receipt = await api("GET", `/financial-transactions/${postedTransaction.data.id}/receipt`, null, saccoToken);
  assert(receipt.data.receiptNo === `RCT-${postedTransaction.data.reference}`, "Posted transaction receipt should use the transaction reference");
  assert(receipt.data.printableText.includes(receipt.data.memberName), "Receipt should include printable member details");

  const statementBeforeReversal = await api("GET", `/members/${postedTransaction.data.memberId}/statement`, null, saccoToken);
  assert(statementBeforeReversal.data.lines.some((line) => line.transactionId === postedTransaction.data.id), "Member statement should include the posted transaction");

  const reversal = await api("POST", `/financial-transactions/${postedTransaction.data.id}/reversal`, {
    reason: "Smoke reversal correction"
  }, treasurerToken);
  assert(reversal.data.status === "posted", "Reversal should be posted immediately");
  assert(reversal.data.originalTransactionId === postedTransaction.data.id, "Reversal should reference the original transaction");

  const statementAfterReversal = await api("GET", `/members/${postedTransaction.data.memberId}/statement`, null, saccoToken);
  assert(statementAfterReversal.data.lines.some((line) => line.transactionId === reversal.data.id && line.originalTransactionId === postedTransaction.data.id), "Member statement should include the reversal movement");

  const duplicateReversal = await raw("POST", `/financial-transactions/${postedTransaction.data.id}/reversal`, {
    reason: "Second smoke reversal correction"
  }, treasurerToken);
  assert(duplicateReversal.status === 409, "A transaction should not be reversed twice");

  const invalidTenantTransaction = await raw("POST", "/financial-transactions", {
    memberId: "member_lake_peter",
    branchId: "branch_lake_main",
    type: "savings_deposit",
    channel: "cash",
    amount: 10000
  }, treasurerToken);
  assert(invalidTenantTransaction.status === 400, "SACCO admin should not post against another tenant member");

  const lakeMemberDenied = await raw("GET", "/members/member_lake_peter", null, saccoToken);
  assert(lakeMemberDenied.status === 403, "SACCO admin should be blocked from another tenant member");

  const chartOfAccounts = await api("GET", "/chart-of-accounts", null, saccoToken);
  assert(chartOfAccounts.data.some((account) => account.code === "1100"), "Chart of accounts should include loans receivable");

  const accountingPeriods = await api("GET", "/accounting-periods", null, saccoToken);
  assert(accountingPeriods.data.some((period) => period.period === "2026-06" && period.status === "closed"), "Seed data should include a closed accounting period");
  assert(accountingPeriods.data.every((period) => period.tenantId === "tenant_green"), "Accounting periods must be tenant-scoped");

  const closedPeriodStatementLine = await raw("POST", "/statement-lines", {
    channel: "bank",
    amount: 15000,
    externalReference: `SMOKE-CLOSED-${Date.now()}`,
    statementDate: "2026-06-15"
  }, treasurerToken);
  assert(closedPeriodStatementLine.status === 409, "Closed periods should block ordinary statement imports");

  const openPeriod = accountingPeriods.data.find((period) => period.period === "2026-07" && period.status === "open");
  assert(openPeriod, "Seed data should include an open current accounting period");
  const closedPeriod = await api("PATCH", `/accounting-periods/${openPeriod.id}/status`, { status: "closed" }, treasurerToken);
  assert(closedPeriod.data.status === "closed", "Accounting period should close");
  const reopenedPeriod = await api("PATCH", `/accounting-periods/${openPeriod.id}/status`, { status: "open" }, treasurerToken);
  assert(reopenedPeriod.data.status === "open", "Accounting period should reopen for the remaining smoke test");

  const supplier = await api("POST", "/suppliers", {
    name: `Smoke Supplier ${Date.now()}`,
    phone: "+256700123123",
    taxId: `TIN-${Date.now()}`
  }, treasurerToken);
  assert(supplier.data.id, "Supplier should be created");
  assert(supplier.data.tenantId === "tenant_green", "Supplier should be tenant-scoped");

  const closedPeriodExpense = await raw("POST", "/expenses", {
    supplierId: supplier.data.id,
    accountCode: "5000",
    channel: "bank",
    amount: 25000,
    reference: `SMOKE-CLOSED-EXP-${Date.now()}`,
    expenseDate: "2026-06-15"
  }, treasurerToken);
  assert(closedPeriodExpense.status === 409, "Closed periods should block expenses");

  const expense = await api("POST", "/expenses", {
    supplierId: supplier.data.id,
    accountCode: "5040",
    channel: "bank",
    amount: 45000,
    reference: `SMOKE-EXP-${Date.now()}`,
    expenseDate: "2026-07-15",
    description: "Smoke test technology expense"
  }, treasurerToken);
  assert(expense.data.id, "Expense should be posted");
  assert(expense.data.supplierId === supplier.data.id, "Expense should include supplier linkage");

  const duplicateExpense = await raw("POST", "/expenses", {
    supplierId: supplier.data.id,
    accountCode: "5040",
    channel: "bank",
    amount: 45000,
    reference: expense.data.reference,
    expenseDate: "2026-07-15"
  }, treasurerToken);
  assert(duplicateExpense.status === 409, "Expense references should be unique per tenant");

  const closedPeriodAsset = await raw("POST", "/assets", {
    name: "Closed Period Laptop",
    category: "technology",
    assetAccountCode: "1300",
    channel: "bank",
    cost: 1800000,
    usefulLifeMonths: 36,
    reference: `SMOKE-CLOSED-AST-${Date.now()}`,
    purchaseDate: "2026-06-15"
  }, treasurerToken);
  assert(closedPeriodAsset.status === 409, "Closed periods should block asset acquisition");

  const asset = await api("POST", "/assets", {
    name: "Smoke Test Laptop",
    category: "technology",
    assetAccountCode: "1300",
    channel: "bank",
    cost: 1800000,
    salvageValue: 0,
    usefulLifeMonths: 36,
    reference: `SMOKE-AST-${Date.now()}`,
    purchaseDate: "2026-07-15",
    depreciationStartDate: "2026-07-01",
    location: "Smoke branch"
  }, treasurerToken);
  assert(asset.data.id, "Asset should be registered");
  assert(asset.data.netBookValue < asset.data.cost, "Asset should include derived depreciation");

  const duplicateAsset = await raw("POST", "/assets", {
    name: "Duplicate Smoke Test Laptop",
    category: "technology",
    assetAccountCode: "1300",
    channel: "bank",
    cost: 1800000,
    usefulLifeMonths: 36,
    reference: asset.data.reference,
    purchaseDate: "2026-07-15"
  }, treasurerToken);
  assert(duplicateAsset.status === 409, "Asset references should be unique per tenant");

  const statementLine = await api("POST", "/statement-lines", {
    channel: "bank",
    amount: postedTransaction.data.amount,
    externalReference: postedTransaction.data.reference,
    description: "Smoke test bank statement line"
  }, treasurerToken);
  assert(statementLine.data.id, "Statement line import should return an id");
  assert(statementLine.data.accountCode === "1010", "Bank statement lines should map to the bank account");

  const duplicateStatementLine = await raw("POST", "/statement-lines", {
    channel: "bank",
    amount: postedTransaction.data.amount,
    externalReference: postedTransaction.data.reference
  }, treasurerToken);
  assert(duplicateStatementLine.status === 409, "Statement line references should be unique per tenant");

  const statementLines = await api("GET", "/statement-lines", null, saccoToken);
  assert(statementLines.data.every((line) => line.tenantId === "tenant_green"), "Statement lines must be tenant-scoped");

  const journalEntries = await api("GET", "/journal-entries?tenantId=tenant_green", null, saccoToken);
  assert(journalEntries.data.length >= 4, "SACCO admin should list derived journal entries");
  assert(journalEntries.data.every((entry) => entry.tenantId === "tenant_green"), "Journal entries must be tenant-scoped");
  assert(journalEntries.data.every((entry) => entry.isBalanced), "Every derived journal entry should be balanced");
  assert(journalEntries.data.some((entry) => entry.sourceType === "loan_repayment"), "Loan repayments should create journal entries");
  assert(journalEntries.data.some((entry) => entry.sourceType === "expense"), "Expenses should create journal entries");
  assert(journalEntries.data.some((entry) => entry.sourceType === "asset_acquisition"), "Assets should create acquisition journal entries");
  assert(journalEntries.data.some((entry) => entry.sourceType === "asset_depreciation"), "Assets should create depreciation journal entries");

  const platformJournals = await api("GET", "/journal-entries?tenantId=tenant_green", null, platformToken);
  assert(platformJournals.data.length >= journalEntries.data.length, "Platform admin should list scoped tenant journals");
  assert(platformJournals.data.every((entry) => entry.debitTotal === entry.creditTotal), "Platform journal listing should remain balanced");

  const reconciliation = await api("GET", "/reconciliation", null, saccoToken);
  assert(reconciliation.data.summary.matched >= 3, "Reconciliation should match statement lines to ledger lines");
  assert(reconciliation.data.summary.unmatchedStatementLines >= 1, "Reconciliation should expose unmatched statement lines");
  assert(reconciliation.data.unmatchedStatementLines.some((line) => line.externalReference === "BANK-FEE-0001"), "Seeded bank charge should remain unmatched");

  const regulatoryReport = await api("GET", "/regulatory-report", null, saccoToken);
  assert(regulatoryReport.data.reports.length === 1, "SACCO admin should receive one tenant regulatory report");
  assert(regulatoryReport.data.reports[0].tenantId === "tenant_green", "Regulatory report must be tenant-scoped");
  assert(regulatoryReport.data.reports[0].loanPortfolio > 0, "Regulatory report should include loan portfolio");
  assert(regulatoryReport.data.reports[0].assetNetBookValue > 0, "Regulatory report should include fixed assets");
  assert(regulatoryReport.data.reports[0].dataProtectionEvidence.kycDocuments >= 1, "Regulatory report should include KYC document evidence");
  assert(regulatoryReport.data.reports[0].dataProtectionEvidence.privacyRequests >= 0, "Regulatory report should include privacy request evidence");
  assert(regulatoryReport.data.csv.includes("loan_portfolio"), "Regulatory report should include exportable CSV data");
  assert(regulatoryReport.data.csv.includes("data_protection_status"), "Regulatory report CSV should include data-protection evidence");

  const platformRegulatoryReport = await api("GET", "/regulatory-report", null, platformToken);
  assert(platformRegulatoryReport.data.reports.length >= 2, "Platform admin should receive consolidated tenant reports");
  assert(platformRegulatoryReport.data.consolidated.memberCount >= regulatoryReport.data.consolidated.memberCount, "Consolidated report should include tenant totals");
  assert(platformRegulatoryReport.data.consolidated.dataProtectionEvidence.kycDocuments >= regulatoryReport.data.consolidated.dataProtectionEvidence.kycDocuments, "Consolidated report should include tenant data-protection totals");

  const governanceMeeting = await api("POST", "/governance-meetings", {
    title: "Smoke governance review",
    meetingType: "board",
    scheduledAt: "2026-07-30T09:00:00.000Z",
    minutes: "Smoke test agenda",
    chairMemberId: "member_green_amina"
  }, saccoToken);
  assert(governanceMeeting.data.id, "Governance meeting should be created");
  assert(governanceMeeting.data.tenantId === "tenant_green", "Governance meeting should be tenant-scoped");

  const resolution = await api("POST", `/governance-meetings/${governanceMeeting.data.id}/resolutions`, {
    title: "Resolve smoke reconciliation exception",
    decision: "Assign accountant to review unmatched bank fees.",
    ownerName: "Smoke Test Accountant",
    ownerTitle: "Accountant",
    dueDate: "2026-08-05"
  }, saccoToken);
  assert(resolution.data.status === "open", "New governance resolution should start open");

  const meetings = await api("GET", "/governance-meetings", null, saccoToken);
  assert(meetings.data.every((meeting) => meeting.tenantId === "tenant_green"), "Governance meetings must be tenant-scoped");
  assert(meetings.data.some((meeting) => meeting.id === governanceMeeting.data.id && meeting.openResolutions >= 1), "Meeting list should include open resolution counts");

  const complaint = await api("POST", "/complaints", {
    memberId: "member_green_amina",
    category: "service",
    subject: "Smoke complaint",
    description: "Smoke test complaint capture",
    priority: "high"
  }, saccoToken);
  assert(complaint.data.status === "open", "Complaint should start open");
  assert(complaint.data.memberId === "member_green_amina", "Complaint should include linked member id");

  const resolvedComplaint = await api("PATCH", `/complaints/${complaint.data.id}/status`, {
    status: "resolved",
    resolution: "Smoke complaint resolved"
  }, saccoToken);
  assert(resolvedComplaint.data.status === "resolved", "Complaint status should update");
  assert(resolvedComplaint.data.resolvedByUserId, "Resolved complaint should capture resolver");

  const complaints = await api("GET", "/complaints", null, saccoToken);
  assert(complaints.data.every((item) => item.tenantId === "tenant_green"), "Complaints must be tenant-scoped");

  if (process.env.SKIP_RATE_LIMIT_TEST !== "1") {
    let rateLimitedLogin = null;
    for (let index = 0; index < 8; index += 1) {
      const response = await raw("POST", "/auth/login", {
        saccoCode: "PLATFORM",
        username: `bad-login-${index}@example.local`,
        email: `bad-login-${index}@example.local`,
        password: "wrong-password"
      });
      if (response.status === 429) {
        rateLimitedLogin = response;
        break;
      }
    }
    assert(rateLimitedLogin?.status === 429, "Repeated login failures should be rate limited");
    assert(rateLimitedLogin.headers.get("retry-after"), "Rate-limited responses should include Retry-After");
  }

  console.log(`API smoke test passed against ${baseUrl}`);
} finally {
  server?.kill();
}

async function waitForServer() {
  const started = Date.now();
  const timeoutMs = Number(process.env.API_SMOKE_WAIT_MS || 8000);
  while (Date.now() - started < timeoutMs) {
    try {
      const response = await fetch(`${baseUrl}/health`);
      if (response.ok) return;
    } catch {
      await new Promise((resolve) => setTimeout(resolve, 150));
    }
  }
  throw new Error(`Server did not start. Output:\n${output}`);
}

async function api(method, path, body, token) {
  const response = await raw(method, path, body, token);
  const json = await response.json();
  if (!response.ok) throw new Error(`${method} ${path} failed: ${JSON.stringify(json)}`);
  return json;
}

async function prepareProductionMobileMoney({ platformToken, saccoToken, tenant }) {
  const tenantId = "tenant_green";
  assert(tenant?.name, "Green Valley tenant should be available for production KYC setup");

  await api("PATCH", `/tenants/${tenantId}/collection-mode`, {
    allowedCollectionMode: "BOTH"
  }, platformToken);

  let officials = (await api("GET", `/tenants/${tenantId}/officials`, null, platformToken)).data;
  const viceChairperson = officials.find((official) => official.office === "vice-chairperson");
  if (!viceChairperson?.memberId) {
    const members = (await api("GET", `/members?tenantId=${tenantId}`, null, platformToken)).data;
    const assignedMemberIds = new Set(officials.map((official) => official.memberId).filter(Boolean));
    const candidate = members.find((member) => member.status === "active" && !assignedMemberIds.has(member.id));
    assert(candidate?.id, "Production KYC setup requires an active vice-chairperson candidate");
    officials = (await api("PATCH", `/tenants/${tenantId}/officials/vice-chairperson`, {
      memberId: candidate.id
    }, platformToken)).data;
  }

  assert(
    officials.length === 4 && officials.every((official) => official.memberId && official.validMember),
    "Production KYC setup requires four valid SACCO officials"
  );
  const manualAttestation = {
    verificationMethod: "manual",
    presenceMethod: "in_person",
    consentConfirmed: true,
    originalDocumentSeen: true,
    identityDetailsMatch: true,
    photoMatch: true
  };
  for (const official of officials) {
    const existingDocuments = (await api("GET", `/members/${official.memberId}/documents`, null, platformToken)).data;
    const unresolvedIdentityDocuments = existingDocuments.filter((document) =>
      ["national_id", "passport"].includes(document.documentType) &&
      document.verificationStatus !== "verified" &&
      document.retentionStatus !== "disposed"
    );
    for (const document of unresolvedIdentityDocuments) {
      await api("PATCH", `/members/${official.memberId}/documents/${document.id}/retention`, {
        retentionStatus: "disposed",
        retentionReason: "Replaced by managed production-readiness identity evidence"
      }, platformToken);
    }

    const uploadedIdentity = await multipartApi(
      "POST",
      `/members/${official.memberId}/documents/upload?documentType=national_id`,
      pdfForm(`smoke-${official.office}-national-id.pdf`, `${official.office}-national-id`),
      saccoToken
    );
    const verifiedIdentity = await api(
      "PATCH",
      `/members/${official.memberId}/documents/${uploadedIdentity.data.id}/verification`,
      {
        status: "verified",
        reason: "Independent production-readiness identity review",
        ...manualAttestation
      },
      platformToken
    );
    assert(verifiedIdentity.data.verificationStatus === "verified", `${official.office} identity evidence should be verified`);

    const reviewed = await api("PATCH", `/members/${official.memberId}/kyc-status`, {
      status: "verified",
      reason: "Independent production-readiness review",
      reviewDueAt: "2099-12-31",
      independentReviewConfirmed: true,
      ...manualAttestation
    }, platformToken);
    assert(reviewed.data.kycStatus === "verified", `${official.office} KYC should be verified`);
  }

  const organizationDocuments = [
    {
      type: "registration_certificate",
      filename: "smoke-registration-certificate.pdf",
      metadata: {
        certificateNumber: "SMOKE-REG-001",
        issuingAuthority: "Production Readiness Registrar",
        issueDate: "2020-01-01",
        expiryDate: "2099-12-31"
      }
    },
    {
      type: "bylaws",
      filename: "smoke-bylaws.pdf",
      metadata: { issueDate: "2020-01-01", expiryDate: "2099-12-31" }
    }
  ];
  for (const document of organizationDocuments) {
    const query = new URLSearchParams({
      tenantId,
      documentType: document.type,
      ...document.metadata
    });
    const uploaded = await multipartApi(
      "POST",
      `/tenant-kyc-documents?${query}`,
      pdfForm(document.filename, document.type),
      saccoToken
    );
    const verified = await api(
      "PATCH",
      `/tenant-kyc-documents/${uploaded.data.id}/verification?tenantId=${tenantId}`,
      { status: "verified", reason: "Production-readiness evidence verified" },
      platformToken
    );
    assert(verified.data.verificationStatus === "verified", `${document.type} should be verified`);
  }

  const bankAccount = await api("POST", "/sacco-payment-accounts", {
    channel: "bank",
    accountName: tenant.name,
    accountNumber: `SMOKE-${Date.now()}`,
    bankName: "Production Readiness Bank",
    branch: "Main",
    swiftCode: "SMOKUGKA",
    instructions: "Production readiness only"
  }, saccoToken);
  const submittedBankAccount = await multipartApi(
    "POST",
    `/sacco-payment-accounts/${bankAccount.data.id}/bank-document`,
    pdfForm("smoke-bank-confirmation.pdf", "bank-confirmation"),
    saccoToken
  );
  assert(submittedBankAccount.data.verificationStatus === "pending_review", "Bank evidence should await review");
  const confirmedBankAccount = await api(
    "PATCH",
    `/sacco-payment-accounts/${bankAccount.data.id}/verification?tenantId=${tenantId}`,
    { status: "confirmed", reason: "Production-readiness bank evidence confirmed" },
    platformToken
  );
  assert(confirmedBankAccount.data.verificationStatus === "confirmed", "Bank evidence should be confirmed");

  const readiness = await api("GET", `/tenant-kyc-documents/readiness?tenantId=${tenantId}`, null, platformToken);
  assert(readiness.data.ready === true, `Production KYC should be ready: ${readiness.data.missingRequirements?.join(", ")}`);

  await api("PATCH", `/tenants/${tenantId}/collection-settings`, {
    mobileMoneyActive: true,
    bankActive: true
  }, platformToken);
  await api("PATCH", `/tenants/${tenantId}/profile`, {
    savingsCyclePeriod: "continuous"
  }, saccoToken);
}

async function multipartApi(method, path, form, token) {
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: form
  });
  const json = await response.json();
  if (!response.ok) throw new Error(`${method} ${path} failed: ${JSON.stringify(json)}`);
  return json;
}

function pdfForm(filename, marker) {
  const form = new FormData();
  form.append(
    "file",
    new Blob([`%PDF-1.7\n% production-readiness ${marker}\n%%EOF\n`], { type: "application/pdf" }),
    filename
  );
  return form;
}

function kampalaDate() {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-GB", {
      timeZone: "Africa/Kampala",
      year: "numeric",
      month: "2-digit",
      day: "2-digit"
    }).formatToParts(new Date())
      .filter(({ type }) => type !== "literal")
      .map(({ type, value }) => [type, value])
  );
  return `${parts.year}-${parts.month}-${parts.day}`;
}

function raw(method, path, body, token) {
  const jsonBody = body ? JSON.stringify(body) : undefined;
  const headers = {
    ...(body ? { "Content-Type": "application/json" } : {}),
    ...(token ? { Authorization: `Bearer ${token}` } : {})
  };
  if (jsonBody && path === "/integrations/mobile-money/callback" && process.env.API_SMOKE_MOBILE_MONEY_CALLBACK_SECRET) {
    const timestamp = String(Math.floor(Date.now() / 1000));
    headers["X-Mobile-Money-Timestamp"] = timestamp;
    headers["X-Mobile-Money-Signature"] = createHmac("sha256", process.env.API_SMOKE_MOBILE_MONEY_CALLBACK_SECRET)
      .update(`${timestamp}.${jsonBody}`)
      .digest("hex");
  }
  return fetch(`${baseUrl}${path}`, {
    method,
    headers,
    body: jsonBody
  });
}

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function packagePrice(pkg) {
  return Number(pkg.price);
}

function packageMemberLimit(pkg) {
  return Number(pkg.memberLimit ?? pkg.members);
}
