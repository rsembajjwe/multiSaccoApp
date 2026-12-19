import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";

const sandbox = {
  console,
  Intl,
  Date,
  URLSearchParams,
  window: { location: { search: "" } },
  document: {
    documentElement: { dir: "ltr", lang: "en-UG" },
    getElementById: () => null
  },
  localStorage: {
    store: {},
    getItem(key) {
      return this.store[key] ?? null;
    },
    setItem(key, value) {
      this.store[key] = String(value);
    },
    removeItem(key) {
      delete this.store[key];
    }
  },
  state: {
    search: "",
    lastSync: "2026-08-08T10:00:00.000Z",
    tableState: {},
    pageMeta: {},
    data: {},
    user: { tenantId: "tenant_green" },
    tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
    roleNames: ["SACCO Administrator"],
    permissionIds: [],
    member: { id: "member_green_amina", fullName: "Amina Naki", phone: "+256700000001", status: "active" },
    memberData: { dashboard: {}, loans: [], notifications: [], drafts: [] },
    memberPaymentMessage: "",
    memberPaymentError: "",
    moduleTabs: {},
    userAdminTab: "list",
    selectedUserId: "",
    selectedUserRoles: [],
    selectedUserSessions: [],
    selectedUserPasswordResets: [],
    memberTab: "list",
    selectedMemberId: "",
    selectedMember: null,
    selectedMemberStatement: null,
    selectedMemberNextOfKin: [],
    selectedMemberBeneficiaries: [],
    selectedMemberDocuments: [],
    selectedMemberMessage: "",
    selectedMemberError: "",
    selectedTransactionId: "",
    selectedTransactionReceipt: null,
    selectedPaymentRequestId: "",
    paymentRequestStatusMessage: "",
    paymentRequestStatusError: "",
    paymentRequestStatusReason: "",
    selectedLoanId: "",
    selectedLoanGuarantors: [],
    selectedLoanRepayments: [],
    selectedLoanSchedule: [],
    selectedLoanMessage: "",
    selectedLoanError: "",
    loanFormMessage: "",
    loanFormError: "",
    chatFilters: {},
    chatMessages: {},
    selectedComplaintId: "",
    chatError: "",
    chatSending: false,
    selectedComplaintMessage: "",
    notificationFilters: {},
    selectedTemplateId: "",
    notificationMessage: "",
    notificationError: "",
    notificationTemplateMessage: "",
    notificationTemplateError: "",
    selectedTemplateMessage: "",
    selectedTemplateError: "",
    governanceMeetingMessage: "",
    governanceMeetingError: "",
    selectedMeetingId: "",
    selectedMeetingMessage: "",
    selectedMeetingError: "",
    selectedWelfareClaimId: "",
    selectedWelfareClaimMessage: "",
    selectedWelfareClaimError: "",
    welfareClaimMessage: "",
    welfareClaimError: "",
    productFormMessage: "",
    productFormError: "",
    accountFormMessage: "",
    accountFormError: "",
    expenseFormMessage: "",
    expenseFormError: "",
    assetFormMessage: "",
    assetFormError: "",
    saccoSettingsTab: "overview",
    branchFormMessage: "",
    branchFormError: "",
    collectionSettingsMessage: "",
    collectionSettingsError: ""
  }
};
sandbox.globalThis = sandbox;

vm.createContext(sandbox);
for (const file of [
  "app.i18n.js",
  "app.formatters.js",
  "app.member-performance.js",
  "app.member-admin-model.js",
  "app.transactions-model.js",
  "app.loans-model.js",
  "app.accounting-model.js",
  "app.sacco-finance-model.js",
  "app.notifications-model.js",
  "app.complaints-model.js",
  "app.governance-model.js",
  "app.reports-model.js",
  "app.audit-model.js",
  "app.onboarding-model.js",
  "app.access-model.js",
  "app.settings-model.js",
  "app.operations-model.js",
  "app.platform-model.js",
  "app.sacco-model.js",
  "app.navigation-model.js",
  "app.approvals-model.js",
  "app.core.js",
  "app.api.js",
  "app.ui.js",
  "app.charts.js",
  "app.table-model.js",
  "app.tables.js",
  "app.auth.js",
  "app.member-admin.js",
  "app.member-admin-actions.js",
  "app.member.js",
  "app.shell.js",
  "app.navigation.js",
  "app.registration.js",
  "app.billing.js",
  "app.transactions.js",
  "app.loans.js",
  "app.sacco-finance.js",
  "app.accounting.js",
  "app.complaints.js",
  "app.governance.js",
  "app.operations.js",
  "app.reporting.js",
  "app.platform.js",
  "app.settings.js",
  "app.session.js",
  "app.users.js",
  "app.notifications.js"
]) {
  vm.runInContext(await readFile(file, "utf8"), sandbox, { filename: file });
}

assert.deepEqual(
  Array.from(sandbox.platformSubscriptionRenewalMonthlyCounts([
    { renewedAt: "2026-02-03T10:00:00.000Z" },
    { renewalDate: "2026-02-28" },
    { lastRenewedAt: "2026-11-01T08:00:00.000Z" },
    { renewedAt: "2025-02-03T10:00:00.000Z" },
    {}
  ], 2026)),
  [0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0]
);
const approvalInboxHtml = sandbox.platformFleetApprovalsView();
assert.match(approvalInboxHtml, /Approval Inbox/);
assert.match(approvalInboxHtml, /Ready for me/);
assert.match(approvalInboxHtml, /Search approvals/);
assert.match(approvalInboxHtml, /Request type/);
const approvalReviewHtml = sandbox.fleetApprovalReviewPanel({
  id: "fleet_job_review",
  requestedBy: "another_user",
  requestedByName: "Operations Officer",
  requestedCount: 2,
  requestType: "Portfolio change",
  requestReason: "Reassign portfolio ownership",
  createdAt: "2026-11-06T08:00:00.000Z",
  ageHours: 1,
  sla: "within_sla"
}, "platform_admin", true);
assert.match(approvalReviewHtml, /Return for correction/);
assert.match(approvalReviewHtml, /Supporting documents/);
assert.match(approvalReviewHtml, /Approval history/);

sandbox.state.data.platformPaymentApprovalQueue = [{
  id: "payment_review_1", tenantId: "tenant_green", tenantName: "Green Valley SACCO",
  memberId: "member_1", memberName: "Amina Nakitende", type: "welfare_contribution",
  channel: "bank", amount: 60000, status: "pending_approval", reference: "GREE-TX-0003",
  narration: "Welfare contribution awaiting approval", makerUserId: "another_user",
  createdAt: "2026-11-06T08:00:00.000Z"
}];
sandbox.state.data.platformPaymentApprovalSummary = { pendingCount: 1, readyForCurrentUserCount: 1, pendingAmount: 60000, canDecide: true };
const paymentApprovalsHtml = sandbox.platformPaymentApprovalsView();
assert.match(paymentApprovalsHtml, /Payment Approvals/);
assert.match(paymentApprovalsHtml, /Pending Approvals/);
assert.match(paymentApprovalsHtml, /data-review-payment-approval/);
const paymentReviewHtml = sandbox.platformPaymentApprovalReview(sandbox.state.data.platformPaymentApprovalQueue[0], true);
assert.match(paymentReviewHtml, /Maker-checker/);
assert.match(paymentReviewHtml, /Approve and post/);
assert.match(paymentReviewHtml, /Supporting reference/);

sandbox.state.data.subscriptions = [{ id: "sub_renew_1", tenantId: "tenant_green", packageName: "Starter", status: "expiring", daysToExpiry: 9, expiry: "2026-11-15", amount: 100000, paid: 0 }];
sandbox.state.data.tenants = [{ id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE", status: "active" }];
const subscriptionControlHtml = sandbox.subscriptionsView();
assert.match(subscriptionControlHtml, /Subscription control/);
assert.match(subscriptionControlHtml, /Revenue overview/);
assert.match(subscriptionControlHtml, /SACCOs Expiring Soon/);
assert.match(subscriptionControlHtml, /subscription-renewal/);
assert.equal(sandbox.subscriptionRenewalDialog(sandbox.state.data.subscriptions), "");
sandbox.state.selectedSubscriptionRenewalId = "sub_renew_1";
const selectedSubscriptionRenewalHtml = sandbox.subscriptionRenewalDialog(sandbox.state.data.subscriptions);
assert.match(selectedSubscriptionRenewalHtml, /subscriptionRenewalForm/);
assert.match(selectedSubscriptionRenewalHtml, /payment evidence and amount/);
assert.match(selectedSubscriptionRenewalHtml, /Administrative override reason/);
sandbox.state.selectedSubscriptionRenewalId = "";

sandbox.state.data.subscriptionPayments = [{ id: "subpay_1", subscriptionId: "sub_renew_1", tenantId: "tenant_green", amount: 100000, channel: "bank", externalReference: "BANK-001", recordedByUserId: "user_admin", receivedAt: "2026-11-06T12:00:00.000Z" }];
sandbox.state.data.users = [{ id: "user_admin", fullName: "Platform Administrator" }];
const platformPaymentRows = sandbox.platformSubscriptionPaymentRows();
assert.equal(platformPaymentRows.length, 1);
assert.equal(platformPaymentRows[0].tenantName, "Green Valley SACCO");
assert.equal(platformPaymentRows[0].verificationStatus, "Reference recorded");
assert.equal(platformPaymentRows[0].recordedBy, "Platform Administrator");
const redesignedPlatformTransactionsHtml = sandbox.platformTransactionsView();
assert.match(redesignedPlatformTransactionsHtml, /Platform-SACCO transactions/);
assert.match(redesignedPlatformTransactionsHtml, /Total recorded payments/);
assert.match(redesignedPlatformTransactionsHtml, /subscriptionPaymentForm/);
assert.match(redesignedPlatformTransactionsHtml, /External reference/);
sandbox.state.selectedPlatformTransactionId = "subpay_1";
const platformTransactionDetailHtml = sandbox.platformTransactionDetailPanel(platformPaymentRows);
assert.match(platformTransactionDetailHtml, /Verification and receipt/);
assert.match(platformTransactionDetailHtml, /Payment history/);
assert.match(platformTransactionDetailHtml, /Platform Administrator/);
sandbox.state.selectedPlatformTransactionId = "";

const rows = [
  { id: "row_1", fullName: "Amina Naki", membershipNo: "GREE-0001", savings: 10000, action: "member-detail", actionLabel: "Open", actionId: "row_1" },
  { id: "row_2", fullName: "Brian Kato", membershipNo: "GREE-0002", savings: 20000 },
  { id: "row_3", fullName: "Charles & Sons", membershipNo: "GREE-0003", savings: 30000 }
];

assert.match(sandbox.fleetJobRecoveryStatus({ recoveryCount: 0 }), /Not required/);
assert.match(sandbox.fleetJobRecoveryStatus({ recoveryCount: 1, lastRecoveredAt: "2026-08-08T10:00:00.000Z" }), /Recovered 1 time/);
assert.match(sandbox.fleetJobRecoveryStatus({ recoveryCount: 2, lastRecoveredAt: "2026-08-08T10:00:00.000Z" }), /Recovered 2 times/);
const recoveredJobMonitorHtml = sandbox.fleetBulkJobMonitor([{
  id: "job_recovered",
  status: "completed",
  recoveryCount: 1,
  lastRecoveredAt: "2026-08-08T10:00:00.000Z",
  requestedCount: 2,
  succeededCount: 2,
  failedCount: 0
}]);
assert.match(recoveredJobMonitorHtml, /<th>Recovery<\/th>/);
assert.match(recoveredJobMonitorHtml, /Recovered 1 time/);

assert.equal(sandbox.tableStateKey("Member Directory / Active"), "member-directory-active");
assert.equal(sandbox.filterRecordRows(rows, "kato").length, 1);
assert.equal(sandbox.filterRecordRows(rows, "GREE-000").length, 3);
assert.equal(sandbox.escapeHtml("<b>Amina & Brian</b>"), "&lt;b&gt;Amina &amp; Brian&lt;/b&gt;");
assert.equal(sandbox.generateSaccoCode("Lake Farmers SACCO", []), "LAKE");
assert.equal(sandbox.generateSaccoCode("Lake Farmers SACCO", [{ abbreviation: "LAKE" }]), "LAAA");
assert.match(sandbox.generateSaccoCode("A1 SACCO", []), /^[A-Z]{4}$/);
const subscriptionRows = sandbox.buildSubscriptionRows({
  subscriptions: [{ id: "sub_green", tenantId: "tenant_green", packageId: "growth", amount: 100000, paid: 25000 }],
  tenants: [{ id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE", memberCount: 12 }]
});
assert.equal(subscriptionRows[0].tenantName, "Green Valley SACCO");
assert.equal(subscriptionRows[0].saccoCode, "GREE");

sandbox.state.tableState["member-directory"] = { search: "GREE-000", page: 1, pageSize: 2 };
const tableHtml = sandbox.recordTable("Member directory", rows, ["membershipNo", "fullName", "savings"]);
assert.match(tableHtml, /Search member directory/);
assert.match(tableHtml, /2 of 3/);
assert.match(tableHtml, /Page 1 of 2/);
assert.match(tableHtml, /data-table-search="member-directory"/);
assert.doesNotMatch(tableHtml, /Charles &amp; Sons/);
assert.match(tableHtml, /data-row-action="member-detail"/);

sandbox.state.tableState["member-directory"] = { search: "GREE-000", page: 2, pageSize: 2 };
const secondPageHtml = sandbox.recordTable("Member directory", rows, ["membershipNo", "fullName", "savings"]);
assert.match(secondPageHtml, /Page 2 of 2/);
assert.match(secondPageHtml, /Charles &amp; Sons/);

sandbox.state.tableState["member-directory"] = { search: "missing", page: 9, pageSize: 10 };
const emptyHtml = sandbox.recordTable("Member directory", rows, ["membershipNo", "fullName"]);
assert.match(emptyHtml, /No records found/);
assert.equal(sandbox.state.tableState["member-directory"].page, 1);

const loginHtml = sandbox.loginPanel();
assert.match(loginHtml, /id="code"/);
assert.match(loginHtml, /id="username"/);
assert.match(loginHtml, /Username, email, phone or membership number/);
assert.match(loginHtml, /PLATFORM/);

let renderLoginCount = 0;
let refreshAllCount = 0;
let refreshMemberCount = 0;
sandbox.renderLogin = () => {
  renderLoginCount += 1;
};
sandbox.renderShell = () => {};
sandbox.refreshAll = async () => {
  refreshAllCount += 1;
};
sandbox.refreshMember = async () => {
  refreshMemberCount += 1;
};
const response = (ok, status, payload) => ({
  ok,
  status,
  headers: { get: () => null },
  json: async () => payload
});

sandbox.fetch = async (url) => {
  if (url.endsWith("/auth/login")) {
    return response(true, 202, {
      data: {
        mfaRequired: true,
        challengeId: "mfa_001",
        deliveryChannel: "email",
        demoCode: "123456",
        expiresAt: "2026-08-08T11:00:00.000Z"
      }
    });
  }
  throw new Error(`Unexpected URL ${url}`);
};
await sandbox.login("PLATFORM", "admin@platform.local", "Admin@12345");
assert.equal(sandbox.state.mfaChallengeId, "mfa_001");
assert.equal(sandbox.state.mfaDeliveryChannel, "email");
assert.equal(sandbox.state.mfaDemoCode, "123456");
assert.equal(sandbox.localStorage.getItem("tereka-staff-token"), null);
assert.equal(sandbox.localStorage.getItem("tereka-member-token"), null);
assert.equal(renderLoginCount, 1);

sandbox.clearMfaState();
sandbox.state.auth = "none";
sandbox.fetch = async (url) => {
  if (url.endsWith("/auth/login")) {
    return response(false, 423, {
      error: {
        code: "PASSWORD_RESET_REQUIRED",
        message: "Password reset required."
      }
    });
  }
  throw new Error(`Unexpected URL ${url}`);
};
await assert.rejects(
  () => sandbox.login("PLATFORM", "admin@platform.local", "OldPassword@12345"),
  /Password reset required/
);
assert.equal(sandbox.state.authTab, "forgot");
assert.match(sandbox.state.passwordResetMessage, /Password reset is required/);

sandbox.state.authTab = "login";
sandbox.state.lastError = "";
sandbox.clearPasswordResetState();
sandbox.localStorage.setItem("tereka-staff-token", "old-staff-token");
sandbox.fetch = async (url) => {
  if (url.endsWith("/auth/login")) {
    return response(false, 401, {
      error: {
        code: "AUTH_INVALID",
        message: "Invalid code, username, or password."
      }
    });
  }
  if (url.endsWith("/member-auth/login")) {
    return response(true, 200, {
      data: {
        token: "member-token-001",
        member: { id: "member_green_amina", fullName: "Amina Naki", membershipNo: "GREE-0001" },
        tenant: { id: "tenant_green", name: "Green Valley SACCO" },
        balances: { savings: 100000 },
        expiresAt: "2026-08-08T12:00:00.000Z"
      }
    });
  }
  throw new Error(`Unexpected URL ${url}`);
};
await sandbox.login("GREE", "GREE-0001", "Member@12345");
assert.equal(sandbox.state.auth, "member");
assert.equal(sandbox.state.token, "member-token-001");
assert.equal(sandbox.state.member.membershipNo, "GREE-0001");
assert.equal(sandbox.localStorage.getItem("tereka-member-token"), "member-token-001");
assert.equal(sandbox.localStorage.getItem("tereka-staff-token"), null);
assert.equal(refreshMemberCount, 1);

sandbox.state.auth = "staff";
sandbox.state.token = "staff-token-cleanup";
sandbox.state.user = { id: "user_platform_super", tenantId: "tenant_platform" };
sandbox.state.member = { id: "member_should_clear" };
sandbox.state.tenant = { id: "tenant_platform" };
sandbox.state.roleNames = ["Platform Super Admin"];
sandbox.state.permissionIds = ["users:create"];
sandbox.state.sessionExpiresAt = "2026-08-08T12:00:00.000Z";
sandbox.state.data.users = [{ id: "user_platform_super" }];
sandbox.localStorage.setItem("tereka-staff-token", "staff-token-cleanup");
sandbox.localStorage.setItem("tereka-member-token", "stale-member-token");
sandbox.api = async () => ({});
await sandbox.logout();
assert.equal(sandbox.state.auth, "none");
assert.equal(sandbox.state.token, "");
assert.equal(sandbox.state.user, null);
assert.equal(sandbox.state.member, null);
assert.equal(sandbox.state.roleNames.length, 0);
assert.equal(sandbox.state.permissionIds.length, 0);
assert.equal(sandbox.state.sessionExpiresAt, "");
assert.equal(sandbox.state.data.users.length, 0);
assert.equal(sandbox.localStorage.getItem("tereka-staff-token"), null);
assert.equal(sandbox.localStorage.getItem("tereka-member-token"), null);

const clearedPortalKeys = [];
let portalRedirect = "";
sandbox.location = { search: "?workspace=portal", replace: (url) => { portalRedirect = url; } };
sandbox.sessionStorage = { removeItem: (key) => clearedPortalKeys.push(key) };
assert.equal(sandbox.exitPortalWorkspace(), true);
assert.deepEqual(clearedPortalKeys, ["tereka-portal-token", "tereka-portal-kind"]);
assert.equal(portalRedirect, "/portal/");
delete sandbox.location;
delete sandbox.sessionStorage;

sandbox.applyStaffSession({
  token: "staff-super-token",
  user: { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Super Admin"],
  permissionIds: [],
  expiresAt: new Date(Date.now() + 90 * 60 * 1000).toISOString()
});
const superAdminModules = sandbox.visibleModules().map(([id]) => id);
assert.equal(sandbox.isPlatform(), true);
assert.equal(sandbox.roleKind(), "super");
assert.ok(superAdminModules.includes("users"));
assert.ok(superAdminModules.includes("settings"));
assert.ok(superAdminModules.includes("subscriptions"));
assert.ok(!superAdminModules.includes("members"));
assert.ok(!superAdminModules.includes("loans"));
assert.equal(sandbox.sessionTimeLabel(), "Session 1h 30m");

sandbox.applyStaffSession({
  token: "staff-billing-token",
  user: { id: "user_platform_billing", tenantId: "tenant_platform", email: "billing@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Billing Officer"],
  permissionIds: ["dashboard:view", "tenants:view", "subscriptions:view", "reports:view"],
  expiresAt: new Date(Date.now() - 60 * 1000).toISOString()
});
const billingModules = sandbox.visibleModules().map(([id]) => id);
assert.equal(sandbox.roleKind(), "billing");
assert.ok(billingModules.includes("subscriptions"));
assert.ok(!billingModules.includes("users"));
assert.ok(!billingModules.includes("settings"));
assert.equal(sandbox.sessionTimeLabel(), "Session expired");

sandbox.applyStaffSession({
  token: "staff-treasurer-token",
  user: { id: "user_green_treasurer", tenantId: "tenant_green", email: "treasurer@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO" },
  roleNames: ["Treasurer"],
  permissionIds: ["dashboard:view", "transactions:view", "approvals:view", "reports:view"],
  expiresAt: ""
});
const treasurerModules = sandbox.visibleModules().map(([id]) => id);
assert.equal(sandbox.isPlatform(), false);
assert.equal(sandbox.roleKind(), "treasurer");
assert.ok(treasurerModules.includes("finance"));
assert.ok(!treasurerModules.includes("transactions"));
assert.ok(treasurerModules.includes("reconciliation"));
assert.ok(!treasurerModules.includes("members"));
assert.ok(!treasurerModules.includes("users"));
assert.equal(sandbox.sessionTimeLabel(), "Session active");

function assertVisibleModulesForRole({ label, session, expected, forbidden }) {
  sandbox.applyStaffSession({
    token: `${label.toLowerCase().replace(/[^a-z0-9]+/g, "-")}-token`,
    expiresAt: "",
    ...session
  });
  const modules = sandbox.visibleModules().map(([id]) => id);
  for (const view of expected) {
    assert.ok(modules.includes(view), `${label} should see ${view}; visible=${modules.join(",")}`);
  }
  for (const view of forbidden) {
    assert.ok(!modules.includes(view), `${label} should not see ${view}; visible=${modules.join(",")}`);
  }
}

assertVisibleModulesForRole({
  label: "Platform Billing Officer",
  session: {
    user: { id: "user_platform_billing", tenantId: "tenant_platform", email: "billing@platform.local" },
    tenant: { id: "tenant_platform", name: "Platform Administration" },
    roleNames: ["Platform Billing Officer"],
    permissionIds: ["dashboard:view", "tenants:view", "subscriptions:view", "reports:view", "operations:view"]
  },
  expected: ["dashboard", "sacco-applications", "subscriptions"],
  forbidden: ["transactions", "users", "settings"]
});

assertVisibleModulesForRole({
  label: "Platform Compliance Officer",
  session: {
    user: { id: "user_platform_compliance", tenantId: "tenant_platform", email: "compliance@platform.local" },
    tenant: { id: "tenant_platform", name: "Platform Administration" },
    roleNames: ["Platform Compliance Officer"],
    permissionIds: ["dashboard:view", "tenants:view", "transactions:view", "accounting:view", "reports:view", "operations:view", "approvals:view"]
  },
  expected: ["dashboard", "sacco-applications", "audit"],
  forbidden: ["subscriptions", "transactions", "users", "settings"]
});

assertVisibleModulesForRole({
  label: "Chairperson",
  session: {
    user: { id: "user_green_chairperson", tenantId: "tenant_green", email: "chairperson@greenvalley.local" },
    tenant: { id: "tenant_green", name: "Green Valley SACCO" },
    roleNames: ["Chairperson"],
    permissionIds: ["dashboard:view", "members:view", "transactions:view", "loans:view", "loans:approve", "reports:view", "governance:view", "complaints:view", "notifications:view", "sacco-profile:manage"]
  },
  expected: ["dashboard", "members", "loans", "loan-approvals", "reports", "governance", "complaints", "notifications", "documents", "settings"],
  forbidden: ["payments", "finance", "users", "audit"]
});

assertVisibleModulesForRole({
  label: "Teller",
  session: {
    user: { id: "user_green_teller", tenantId: "tenant_green", email: "teller@greenvalley.local" },
    tenant: { id: "tenant_green", name: "Green Valley SACCO" },
    roleNames: ["Teller / Cashier"],
    permissionIds: ["dashboard:view", "members:view", "transactions:view", "transactions:create"]
  },
  expected: ["dashboard", "payments", "transactions"],
  forbidden: ["members", "approvals", "accounting", "users", "audit"]
});

sandbox.applyStaffSession({
  token: "staff-super-token",
  user: { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Super Admin"],
  permissionIds: [],
  expiresAt: ""
});
sandbox.state.data.roles = [
  { id: "role_platform_super", tenantId: "tenant_platform", name: "Platform Super Admin", status: "active" },
  { id: "role_platform_billing", tenantId: "tenant_platform", name: "Platform Billing Officer", status: "active" },
  { id: "role_sacco_treasurer", tenantId: "tenant_green", name: "SACCO Treasurer", status: "active" }
];
sandbox.state.data.users = [
  { id: "user_platform_super", tenantId: "tenant_platform", fullName: "Platform Super", email: "admin@platform.local", phone: "+256700000000", role: "Platform Super Admin", status: "active" },
  { id: "user_platform_billing", tenantId: "tenant_platform", fullName: "Platform Billing", email: "billing@platform.local", phone: "+256700000007", role: "Platform Billing Officer", status: "active" },
  { id: "user_green_treasurer", tenantId: "tenant_green", fullName: "Green Treasurer", email: "treasurer@greenvalley.local", phone: "+256700000003", role: "SACCO Treasurer", status: "active" }
];
sandbox.state.userAdminTab = "add";
const superAdminAddUserHtml = sandbox.usersView();
assert.match(superAdminAddUserHtml, /Add platform user/);
assert.match(superAdminAddUserHtml, /id="addUserForm"/);
assert.match(superAdminAddUserHtml, /Create user/);
assert.match(superAdminAddUserHtml, /Platform Super Admin/);

sandbox.state.userAdminTab = "list";
const superAdminUserListHtml = sandbox.usersView();
assert.match(superAdminUserListHtml, /Administrator list/);
assert.match(superAdminUserListHtml, /2 record\(s\)/);
assert.match(superAdminUserListHtml, /admin@platform.local/);
assert.match(superAdminUserListHtml, /billing@platform.local/);
assert.doesNotMatch(superAdminUserListHtml, /treasurer@greenvalley.local/);

sandbox.state.userAdminTab = "functions";
const platformFunctionMatrixHtml = sandbox.usersView();
assert.match(platformFunctionMatrixHtml, /Platform function matrix/);
assert.match(platformFunctionMatrixHtml, /Platform role functions/);
assert.match(platformFunctionMatrixHtml, /System Settings: Manage protected platform configuration/);
assert.match(platformFunctionMatrixHtml, /Subscriptions: Manage subscription payments/);

sandbox.state.userAdminTab = "detail";
sandbox.state.selectedUserId = "user_platform_billing";
sandbox.state.selectedUserRoles = ["role_platform_billing"];
const superAdminUserDetailHtml = sandbox.usersView();
assert.match(superAdminUserDetailHtml, /User detail and role assignment/);
assert.match(superAdminUserDetailHtml, /Save user details/);
assert.match(superAdminUserDetailHtml, /Save role/);
assert.match(superAdminUserDetailHtml, /Suspend user/);
assert.match(superAdminUserDetailHtml, /Delete user/);

sandbox.applyStaffSession({
  token: "staff-billing-token",
  user: { id: "user_platform_billing", tenantId: "tenant_platform", email: "billing@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Billing Officer"],
  permissionIds: ["dashboard:view", "tenants:view", "subscriptions:view", "reports:view"],
  expiresAt: ""
});
assert.equal(sandbox.canAccessView("users"), false);
const restrictedUserDetailHtml = sandbox.userDetailPanel(sandbox.state.data.users.filter((user) => user.tenantId === "tenant_platform"), false);
assert.match(restrictedUserDetailHtml, /Profile view only/);
assert.match(restrictedUserDetailHtml, /Restricted/);
assert.doesNotMatch(restrictedUserDetailHtml, /Save user details/);
assert.doesNotMatch(restrictedUserDetailHtml, /Delete user/);

sandbox.applyStaffSession({
  token: "staff-super-token",
  user: { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Super Admin"],
  permissionIds: [],
  expiresAt: ""
});
sandbox.state.data.tenants = [
  { id: "tenant_platform", name: "Platform Administration", abbreviation: "PLATFORM", status: "active" },
  { id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE", country: "Uganda", currencyCode: "UGX", district: "Wakiso", registrationNo: "REG-001", status: "active" },
  { id: "tenant_market", name: "Market Women SACCO", abbreviation: "MBAL", country: "Uganda", currencyCode: "UGX", district: "Kampala", registrationNo: "REG-002", status: "pending_self_registration" }
];
sandbox.state.data.subscriptions = [
  { id: "sub_green", tenantId: "tenant_green", packageId: "pkg_250", amount: 500000, paid: 500000, status: "active", expiry: "2027-08-08" },
  { id: "sub_market", tenantId: "tenant_market", packageId: "pkg_250", amount: 500000, paid: 0, status: "pending", expiry: "2027-08-08" }
];
sandbox.state.data.subscriptionPackages = [
  { id: "pkg_250", name: "Starter 20-250", memberRange: "20-250" },
  { id: "pkg_500", name: "Growth 251-500", memberRange: "251-500" }
];
sandbox.state.saccoRegistrationTab = "platform";
const platformRegistrationHtml = sandbox.saccoApplications();
assert.match(platformRegistrationHtml, /Register SACCO/);
assert.match(platformRegistrationHtml, /id="platformSaccoForm"/);
assert.match(platformRegistrationHtml, /id="newTenantCode" readonly/);
assert.match(platformRegistrationHtml, /id="newTenantDistrict"/);
assert.match(platformRegistrationHtml, /id="newTenantParish"/);
assert.match(platformRegistrationHtml, /id="newTenantVillage"/);
assert.match(platformRegistrationHtml, /id="newTenantContactNumber"/);
assert.match(platformRegistrationHtml, /id="newTenantMemberRange"/);
assert.match(platformRegistrationHtml, /20 to 250 members/);
assert.match(platformRegistrationHtml, /251 to 500 members/);
assert.match(platformRegistrationHtml, /id="newTenantPaymentStatus"/);
assert.match(platformRegistrationHtml, /SACCO Information/);
assert.match(platformRegistrationHtml, /Administrator Details/);
assert.match(platformRegistrationHtml, /Subscription &amp; Activation|Subscription & Activation/);
assert.match(platformRegistrationHtml, /30 days/);
assert.match(platformRegistrationHtml, /id="newTenantStaffFullName"/);
assert.match(platformRegistrationHtml, /id="newTenantStaffEmail"/);
assert.match(platformRegistrationHtml, /id="newTenantStaffPhone"/);
assert.match(platformRegistrationHtml, /id="newTenantStaffPassword"/);
assert.match(platformRegistrationHtml, /id="newTenantTrialAccepted"/);
assert.match(platformRegistrationHtml, /Subscription required for continued access/);
assert.doesNotMatch(platformRegistrationHtml, /Creation mode/);
assert.deepEqual(
  JSON.parse(JSON.stringify(sandbox.saccoApplicationEvidence({ registrationNo: "REG-001", district: "Kampala", abbreviation: "TEST" }))),
  { complete: 2, required: 2, ready: true, missing: [] }
);
assert.deepEqual(
  JSON.parse(JSON.stringify(sandbox.saccoApplicationEvidence({ registrationNo: "", district: "Kampala", abbreviation: "" }))),
  { complete: 1, required: 2, ready: false, missing: ["organization code"] }
);
assert.doesNotMatch(platformRegistrationHtml, /SACCO registration readiness/);
assert.doesNotMatch(platformRegistrationHtml, /Track payment confirmation, self-registration approval and activation before a SACCO starts operating/);
assert.match(sandbox.generatedSaccoCode("Green Valley SACCO"), /^[A-Z]{4}$/);
assert.notEqual(sandbox.generatedSaccoCode("Green Valley SACCO"), "GREE");
assert.equal(sandbox.generatedSaccoCode("Tereka Farmers SACCO Limited"), "TERE");
assert.equal(sandbox.saccoLocationAddress("Kampala", "Central", "Market Zone", "20-250"), "District: Kampala; Parish: Central; Village: Market Zone; Member range: 20-250");

sandbox.state.saccoRegistrationTab = "applications";
const applicationListHtml = sandbox.saccoApplications();
assert.match(applicationListHtml, /All SACCOs/);
assert.doesNotMatch(applicationListHtml, /SACCO application list/);
assert.match(applicationListHtml, /Operational status/);
assert.match(applicationListHtml, /Subscription/);
assert.match(applicationListHtml, /Register SACCO/);
assert.doesNotMatch(applicationListHtml, /SACCO registration readiness/);

sandbox.state.saccoRegistrationTab = "accounts";
const legacyAccountTabHtml = sandbox.saccoApplications();
assert.equal(sandbox.state.saccoRegistrationTab, "applications");
assert.match(legacyAccountTabHtml, /All SACCOs/);
assert.doesNotMatch(legacyAccountTabHtml, /SACCO application list/);

sandbox.state.authTab = "register";
const publicRegistrationHtml = sandbox.publicSaccoRegistrationPanel();
assert.match(publicRegistrationHtml, /Complete SACCO details/);
assert.match(publicRegistrationHtml, /id="publicTenantCode" readonly maxlength="4"/);
assert.match(publicRegistrationHtml, /id="publicTenantDistrict"/);
assert.match(publicRegistrationHtml, /id="publicTenantParish"/);
assert.match(publicRegistrationHtml, /id="publicTenantVillage"/);
assert.match(publicRegistrationHtml, /id="publicTenantContactNumber"/);
assert.match(publicRegistrationHtml, /id="publicTenantMemberRange"/);
assert.doesNotMatch(publicRegistrationHtml, /id="publicTenantPaymentPhone"/);
assert.match(publicRegistrationHtml, /free trial starts on submission/);

sandbox.applyStaffSession({
  token: "staff-admin-token",
  user: { id: "user_green_admin", tenantId: "tenant_green", email: "admin@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
  roleNames: ["SACCO Administrator"],
  permissionIds: ["dashboard:view", "members:view", "members:create", "members:approve", "reports:view"],
  expiresAt: ""
});
sandbox.state.data.branches = [{ id: "branch_main", name: "Main Branch", code: "MAIN" }];
sandbox.state.data.members = [
  {
    id: "member_green_amina",
    tenantId: "tenant_green",
    branchId: "branch_main",
    membershipNo: "GREE-0001",
    fullName: "Amina Naki",
    memberType: "individual",
    phone: "+256700000001",
    email: "amina@example.com",
    nationalId: "CM123456",
    joiningDate: "2026-08-01",
    status: "active",
    kycStatus: "verified",
    savingsBalance: 150000,
    sharesBalance: 50000,
    welfareBalance: 10000
  }
];
sandbox.state.memberTab = "register";
const memberRegisterHtml = sandbox.membersView();
assert.match(memberRegisterHtml, /Member registration/);
assert.match(memberRegisterHtml, /id="memberRegistrationForm"/);
assert.match(memberRegisterHtml, /id="newMemberTenantId" value="tenant_green"/);
assert.match(memberRegisterHtml, /id="newMemberNo"/);
assert.match(memberRegisterHtml, /id="newMemberPhone"/);
assert.match(memberRegisterHtml, /id="newMemberNationalId"/);
assert.match(memberRegisterHtml, /Create member/);

sandbox.state.memberTab = "list";
const memberListHtml = sandbox.membersView();
assert.match(memberListHtml, /Member account base/);
assert.match(memberListHtml, /Select member account cycle/);
assert.match(memberListHtml, /GREE-0001/);
assert.match(memberListHtml, /Amina Naki/);
assert.match(memberListHtml, /Open profile/);
assert.doesNotMatch(memberListHtml, /Platform administrator list/);

sandbox.state.selectedMemberId = "member_green_amina";
sandbox.state.selectedMember = sandbox.state.data.members[0];
sandbox.state.selectedMemberStatement = {
  lines: [
    { reference: "RCPT-001", type: "savings_deposit", channel: "treasurer_cash", amount: 50000, savingsBalance: 150000, sharesBalance: 50000, welfareBalance: 10000, postedAt: "2026-08-08T09:00:00.000Z", status: "posted" },
    { reference: "MM-001", type: "loan_repayment", channel: "mobile_money", amount: 30000, savingsBalance: 150000, sharesBalance: 50000, welfareBalance: 10000, postedAt: "2026-08-07T09:00:00.000Z", status: "posted" }
  ]
};
sandbox.state.selectedMemberNextOfKin = [{ fullName: "John Naki", relationship: "Spouse", phone: "+256700000009", address: "Wakiso", primaryContact: true }];
sandbox.state.selectedMemberBeneficiaries = [{ fullName: "Mary Naki", relationship: "Daughter", phone: "+256700000010", allocationPercent: 100 }];
sandbox.state.selectedMemberDocuments = [{ id: "doc_1", documentType: "National ID", storageKey: "kyc/member_green_amina/id.pdf", verificationStatus: "verified", retentionStatus: "active" }];
const memberKycHtml = sandbox.memberDetailPanel("kyc");
assert.match(memberKycHtml, /Member detail/);
assert.match(memberKycHtml, /This is a SACCO member profile, not a staff login/);
assert.match(memberKycHtml, /id="memberProfileForm"/);
assert.match(memberKycHtml, /Save member profile/);
assert.match(memberKycHtml, /Save member status/);
assert.doesNotMatch(memberKycHtml, /Save KYC decision/);
assert.match(memberKycHtml, /Staff account link/);
assert.match(memberKycHtml, /Approve member/);
assert.match(memberKycHtml, /Suspend member/);

const memberContactsHtml = sandbox.memberDetailPanel("contacts");
assert.match(memberContactsHtml, /Member contacts and documents/);
assert.match(memberContactsHtml, /Document retention/);
assert.match(memberContactsHtml, /Member documents/);
assert.match(memberContactsHtml, /Member contacts and next of kin/);
assert.match(memberContactsHtml, /Member beneficiaries/);

const memberStatementHtml = sandbox.memberDetailPanel("statement");
assert.match(memberStatementHtml, /Member balance statement/);
assert.match(memberStatementHtml, /Statement control summary/);
assert.match(memberStatementHtml, /Receipt evidence summary/);
assert.match(memberStatementHtml, /Staff statement export controls/);
assert.match(memberStatementHtml, /Download CSV/);
assert.match(memberStatementHtml, /treasurer_cash/);
assert.match(memberStatementHtml, /mobile_money/);

sandbox.applyStaffSession({
  token: "staff-treasurer-token",
  user: { id: "user_green_treasurer", tenantId: "tenant_green", email: "treasurer@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO" },
  roleNames: ["Treasurer"],
  permissionIds: ["dashboard:view", "transactions:view", "reports:view"],
  expiresAt: ""
});
const treasurerMemberKycHtml = sandbox.memberDetailPanel("kyc");
assert.match(treasurerMemberKycHtml, /Profile view only/);
assert.match(treasurerMemberKycHtml, /View only/);
assert.doesNotMatch(treasurerMemberKycHtml, /Save member profile/);
assert.doesNotMatch(treasurerMemberKycHtml, /Approve member/);

sandbox.applyStaffSession({
  token: "platform-token",
  user: { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration", currencyCode: "UGX" },
  roleNames: ["Platform Super Admin"],
  permissionIds: ["dashboard:view", "transactions:view", "subscriptions:view", "subscriptions:manage"],
  expiresAt: ""
});
sandbox.state.data.tenants = [
  { id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE", status: "active" }
];
sandbox.state.data.subscriptions = [
  { id: "sub_green", tenantId: "tenant_green", packageId: "growth", tierLabel: "20-250 members", invoice: "INV-2026-001", amount: 100000, paid: 25000, status: "pending_payment", expiry: "2027-08-08" }
];
sandbox.state.moduleTabs.transactions = "overview";
const platformTransactionsHtml = sandbox.transactionsView();
assert.doesNotMatch(platformTransactionsHtml, />Overview</);
assert.doesNotMatch(platformTransactionsHtml, /Office receipt controls/);
assert.doesNotMatch(platformTransactionsHtml, /id="newTransactionMemberId"/);
assert.match(platformTransactionsHtml, /Record platform-SACCO transaction/);
assert.match(platformTransactionsHtml, /These are not SACCO member transactions/);
assert.match(platformTransactionsHtml, /id="platformTransactionSaccoSearch"/);
assert.match(platformTransactionsHtml, /id="platformTransactionSaccoOptions"/);
assert.match(platformTransactionsHtml, /id="platformTransactionSubscriptionId"/);
assert.match(platformTransactionsHtml, /id="subscriptionPaymentProvider"/);
assert.match(platformTransactionsHtml, /id="subscriptionPaymentPhone"/);
assert.match(platformTransactionsHtml, /Mobile-money network/);
assert.doesNotMatch(platformTransactionsHtml, /id="memberSubscriptionPaymentForm"/);
assert.doesNotMatch(platformTransactionsHtml, /<select id="platformTransactionSubscriptionId"/);

sandbox.state.moduleTabs.transactions = "list";
const platformTransactionListHtml = sandbox.transactionsView();
assert.match(platformTransactionListHtml, /Platform-SACCO transaction list/);
assert.match(platformTransactionListHtml, /Green Valley SACCO/);
assert.match(platformTransactionListHtml, /All SACCOs/);

sandbox.applyStaffSession({
  token: "staff-treasurer-token",
  user: { id: "user_green_treasurer", tenantId: "tenant_green", email: "treasurer@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
  roleNames: ["Treasurer"],
  permissionIds: ["dashboard:view", "transactions:view", "transactions:create", "transactions:approve", "accounting:post", "reports:view"],
  expiresAt: ""
});
sandbox.state.data.transactions = [
  { id: "tx_cash_pending", tenantId: "tenant_green", memberId: "member_green_amina", reference: "CASH-001", type: "savings_deposit", channel: "cash", amount: 50000, status: "pending_approval", postedAt: "2026-08-08T08:00:00.000Z" },
  { id: "tx_mobile_posted", tenantId: "tenant_green", memberId: "member_green_amina", reference: "MM-001", type: "loan_repayment", channel: "mobile_money", amount: 30000, status: "posted", postedAt: "2026-08-08T09:00:00.000Z" },
  { id: "tx_bank_posted", tenantId: "tenant_green", memberId: "member_green_amina", reference: "BANK-001", type: "welfare_contribution", channel: "bank", amount: 20000, status: "posted", postedAt: "2026-08-08T10:00:00.000Z" }
];
sandbox.state.moduleTabs.transactions = "capture";
const transactionCaptureHtml = sandbox.transactionsView();
assert.match(transactionCaptureHtml, /Record a transaction/);
assert.match(transactionCaptureHtml, /id="transactionForm"/);
assert.match(transactionCaptureHtml, /Savings deposit/);
assert.match(transactionCaptureHtml, /Loan repayment/);
assert.match(transactionCaptureHtml, /Cash/);
assert.match(transactionCaptureHtml, /Mobile money/);
assert.match(transactionCaptureHtml, /Bank/);
assert.match(transactionCaptureHtml, /Use Loan repayment when the member pays a loan through Treasurer cash, bank or mobile money/);

sandbox.state.moduleTabs.transactions = "receipting";
const receiptingHtml = sandbox.transactionsView();
assert.match(receiptingHtml, /Receipting queue/);
assert.match(receiptingHtml, /Treasurer\/Admin queue for deposits, loan repayments, mobile-money callbacks and receipt follow-up/);
assert.match(receiptingHtml, /Treasurer cash/);
assert.match(receiptingHtml, /Mobile money/);
assert.match(receiptingHtml, /Approve\/post first/);
assert.match(receiptingHtml, /Load receipt/);

sandbox.state.moduleTabs.transactions = "receipts";
const receiptRegisterHtml = sandbox.transactionsView();
assert.match(receiptRegisterHtml, /Receipt register/);
assert.match(receiptRegisterHtml, /Receipts available/);
assert.match(receiptRegisterHtml, /RCT-MM-001/);
assert.match(receiptRegisterHtml, /RCT-BANK-001/);
assert.match(receiptRegisterHtml, /Loan repayments/);
assert.match(receiptRegisterHtml, /Savings deposits/);

sandbox.state.moduleTabs.transactions = "detail";
sandbox.state.selectedTransactionId = "tx_mobile_posted";
sandbox.state.selectedTransactionReceipt = {
  receiptNo: "RCT-MM-001",
  tenantName: "Green Valley SACCO",
  memberName: "Amina Naki",
  membershipNo: "GREE-0001",
  channel: "mobile_money",
  amount: 30000,
  issuedAt: "2026-08-08T09:05:00.000Z",
  printableText: "Receipt RCT-MM-001"
};
const transactionDetailHtml = sandbox.transactionsView();
assert.match(transactionDetailHtml, /Transaction detail and reversal/);
assert.match(transactionDetailHtml, /Load receipt/);
assert.match(transactionDetailHtml, /Reverse posted transaction/);
assert.match(transactionDetailHtml, /Receipt preview/);
assert.match(transactionDetailHtml, /Payment route/);

sandbox.state.moduleTabs.savings = "monthly";
const savingsMonthlyHtml = sandbox.savingsView();
assert.match(savingsMonthlyHtml, /Member monthly performance/);
assert.match(savingsMonthlyHtml, /Monthly performance/);
assert.match(savingsMonthlyHtml, /Compare member deposits by savings, shares, welfare, loan repayments, Treasurer cash and mobile money/);
assert.match(savingsMonthlyHtml, /Treasurer cash collections/);
assert.match(savingsMonthlyHtml, /Mobile money collections/);
assert.match(savingsMonthlyHtml, /Amina Naki/);
assert.match(savingsMonthlyHtml, /Treasurer Cash/);
assert.match(savingsMonthlyHtml, /Mobile Money/);

sandbox.state.data.mobileMoneyCallbacks = [
  { id: "cb_1", externalReference: "MM-001", provider: "mtn", purpose: "loan_repayment", amount: 30000, resourceType: "loan", status: "posted", receivedAt: "2026-08-08T09:00:00.000Z" },
  { id: "cb_2", externalReference: "MM-STALE", provider: "airtel", purpose: "savings_deposit", amount: 25000, resourceType: "payment_request", status: "failed", receivedAt: "2026-08-08T09:30:00.000Z" }
];
sandbox.state.data.mobileMoneyPaymentRequests = [
  { id: "request_open", externalReference: "REQ-001", provider: "mtn", purpose: "savings_deposit", amount: 25000, currencyCode: "UGX", payerPhone: "+256700000001", status: "pending", statusMessage: "Prompt sent", requestedAt: "2026-08-08T09:20:00.000Z" },
  { id: "request_failed", externalReference: "REQ-002", provider: "airtel", purpose: "loan_repayment", amount: 30000, currencyCode: "UGX", payerPhone: "+256700000002", status: "failed", statusMessage: "Provider timeout", requestedAt: "2026-08-08T09:10:00.000Z", completedAt: "2026-08-08T09:40:00.000Z" }
];
sandbox.state.data.reconciliation = {
  summary: { statementLines: 3, ledgerLines: 3, matched: 2, matchedAmount: 80000, unmatchedStatementLines: 1, unmatchedLedgerLines: 0, unmatchedStatementAmount: 25000, unmatchedLedgerAmount: 0 },
  matches: [{ statementLine: { externalReference: "MM-001", amount: 30000, accountCode: "1000", statementDate: "2026-08-08" }, ledgerLine: { reference: "MM-001", amount: 30000, accountCode: "1000", sourceType: "mobile_money", postedAt: "2026-08-08T09:00:00.000Z" } }],
  unmatchedStatementLines: [{ externalReference: "MM-STALE", accountCode: "1000", channel: "mobile_money", amount: 25000, description: "Unposted callback", statementDate: "2026-08-08" }],
  unmatchedLedgerLines: []
};
sandbox.state.moduleTabs.reconciliation = "requests";
sandbox.state.selectedPaymentRequestId = "request_open";
const reconciliationRequestsHtml = sandbox.reconciliationView();
assert.match(reconciliationRequestsHtml, /Payment request operations/);
assert.match(reconciliationRequestsHtml, /Track member requests and close stale prompts/);
assert.match(reconciliationRequestsHtml, /Check provider status/);
assert.match(reconciliationRequestsHtml, /Mark failed/);
assert.match(reconciliationRequestsHtml, /Mark expired/);
assert.match(reconciliationRequestsHtml, /Cancel request/);
assert.match(reconciliationRequestsHtml, /Mobile-money payment request review queue/);
assert.match(reconciliationRequestsHtml, /REQ-001/);
assert.match(reconciliationRequestsHtml, /REQ-002/);

sandbox.state.moduleTabs.reconciliation = "overview";
const reconciliationOverviewHtml = sandbox.reconciliationView();
assert.match(reconciliationOverviewHtml, /Reconciliation command center/);
assert.match(reconciliationOverviewHtml, /Mobile-money callback operations/);
assert.match(reconciliationOverviewHtml, /callback signing readiness/);
assert.match(reconciliationOverviewHtml, /Mobile-money callback action list/);

sandbox.applyStaffSession({
  token: "staff-admin-token",
  user: { id: "user_green_admin", tenantId: "tenant_green", email: "admin@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
  roleNames: ["SACCO Administrator"],
  permissionIds: ["dashboard:view", "members:view", "loans:view", "loans:create", "loans:approve", "transactions:view", "transactions:create", "reports:view"],
  expiresAt: ""
});
sandbox.state.data.loans = [
  {
    id: "loan_pending",
    tenantId: "tenant_green",
    memberId: "member_green_amina",
    applicationNo: "LN-2026-001",
    product: "Development Loan",
    amount: 1200000,
    requestedAmount: 1200000,
    outstandingBalance: 1200000,
    monthlyInstallment: 115000,
    interestRate: 2,
    interestAmount: 180000,
    totalPayable: 1380000,
    repaymentMonths: 12,
    nextDueDate: "2026-09-08",
    arrearsAmount: 0,
    scheduleStatus: "waiting_disbursement",
    guarantors: 1,
    dsr: 35,
    stage: "guarantor_review",
    status: "pending_approval"
  },
  {
    id: "loan_active",
    tenantId: "tenant_green",
    memberId: "member_green_brian",
    applicationNo: "LN-2026-002",
    product: "Emergency Loan",
    amount: 600000,
    requestedAmount: 600000,
    outstandingBalance: 420000,
    monthlyInstallment: 70000,
    interestRate: 2,
    interestAmount: 60000,
    totalPayable: 660000,
    repaymentMonths: 10,
    nextDueDate: "2026-08-31",
    arrearsAmount: 70000,
    currentDueAmount: 20000,
    arrears1To30Amount: 30000,
    arrears31To60Amount: 25000,
    arrears61To90Amount: 10000,
    arrearsOver90Amount: 5000,
    oldestArrearsDays: 104,
    scheduleStatus: "arrears",
    guarantors: 1,
    repayments: 180000,
    dsr: 44,
    stage: "servicing_arrears",
    status: "active"
  }
];
sandbox.state.data.guarantorRequests = [
  { id: "gr_1", loanId: "loan_pending", memberId: "member_green_brian", product: "Development Loan", requestedAmount: 1200000, guaranteedAmount: 600000, capacity: "Sufficient", guarantorReadiness: "Accepted", status: "accepted", createdAt: "2026-08-08T08:00:00.000Z" },
  { id: "gr_2", loanId: "loan_active", memberId: "member_green_amina", product: "Emergency Loan", requestedAmount: 600000, guaranteedAmount: 300000, capacity: "Watch", guarantorReadiness: "Pending", status: "pending", createdAt: "2026-08-08T08:30:00.000Z" }
];
sandbox.state.selectedLoanId = "loan_active";
sandbox.state.selectedLoanGuarantors = [
  { id: "gr_loan_active", memberId: "member_green_amina", guaranteedAmount: 300000, capacity: "Sufficient", status: "accepted", createdAt: "2026-08-08T08:00:00.000Z" }
];
sandbox.state.selectedLoanRepayments = [
  { reference: "LR-CASH-001", amount: 80000, channel: "cash", narration: "Treasurer cash repayment", receivedAt: "2026-08-08T10:30:00.000Z" },
  { reference: "LR-MM-001", amount: 100000, channel: "mobile_money", narration: "MTN loan repayment", receivedAt: "2026-08-08T11:00:00.000Z" }
];
sandbox.state.selectedLoanSchedule = [
  { installmentNo: 1, dueDate: "2026-07-31", principalDue: 60000, interestDue: 10000, totalDue: 70000, paidAmount: 70000, balanceDue: 0, daysPastDue: 0, agingBucket: "paid", status: "paid" },
  { installmentNo: 2, dueDate: "2026-08-31", principalDue: 60000, interestDue: 10000, totalDue: 70000, paidAmount: 0, balanceDue: 70000, daysPastDue: 12, agingBucket: "1_30", status: "arrears" }
];
sandbox.state.moduleTabs.loans = "application";
const loanApplicationHtml = sandbox.loansView();
assert.match(loanApplicationHtml, /Record signed paid loan/);
assert.match(loanApplicationHtml, /id="loanApplicationForm"/);
assert.match(loanApplicationHtml, /Development Loan/);
assert.match(loanApplicationHtml, /Emergency Loan/);
assert.match(loanApplicationHtml, /View only/);
assert.doesNotMatch(loanApplicationHtml, /Record active loan/);
const loanViewerRoles = sandbox.state.roleNames;
sandbox.state.roleNames = ["Treasurer"];
const paidLoanForm = sandbox.loansView();
assert.match(paidLoanForm, /Signed form reference/);
assert.match(paidLoanForm, /Record active loan/);
sandbox.state.roleNames = loanViewerRoles;

sandbox.state.moduleTabs.loans = "list";
const loanListHtml = sandbox.loansView();
assert.match(loanListHtml, /Loan applications/);
assert.match(loanListHtml, /LN-2026-001/);
assert.equal(
  sandbox.loanApplicationCode({ id: "loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b" }),
  "LN-006DD51A2B"
);
assert.equal(sandbox.transactionDisplayReference("MYTE-LR-85E8488536"), "LR-85E8488536");
assert.equal(
  sandbox.transactionDisplayReference("loan-payout-loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b"),
  "LN-006DD51A2B"
);
assert.equal(sandbox.transactionDisplayReference("RCT-LOAN-PAY-FIXTURE"), "RCT-LOAN-PAY-FIXTURE");
assert.equal(
  sandbox.transactionDisplayReference("SPLIT-EC075A93794531F68E824B4B-A2"),
  "SPL-EC07524B4B-A2"
);
assert.equal(
  sandbox.transactionDisplayReference("RCT-SPLIT-EC075A93794531F68E824B4B-A2"),
  "RCT-SPL-EC07524B4B-A2"
);
assert.match(loanListHtml, /Development Loan/);
assert.match(loanListHtml, /Awaiting approval/);
assert.match(loanListHtml, /Arrears/);
assert.match(loanListHtml, /Arrears aging/);
assert.match(loanListHtml, /90\+ days/);
assert.match(loanListHtml, /1-30 days/);
assert.match(loanListHtml, /Oldest arrears days/);
assert.match(loanListHtml, /Service/);

sandbox.state.moduleTabs.loans = "detail";
const loanDetailHtml = sandbox.loansView();
assert.match(loanDetailHtml, /Loan detail and guarantors/);
assert.match(loanDetailHtml, /Decision and servicing/);
assert.match(loanDetailHtml, /Guarantors/);
assert.match(loanDetailHtml, /Monthly installment/);
assert.match(loanDetailHtml, /Arrears/);
assert.match(loanDetailHtml, /Arrears amount/);
assert.match(loanDetailHtml, /Oldest arrears/);
assert.match(loanDetailHtml, /31-60 days/);
assert.match(loanDetailHtml, /Aging bucket/);
assert.match(loanDetailHtml, /Days past due/);
assert.match(loanDetailHtml, /Record loan repayment via Treasurer cash, bank or mobile money/);
assert.match(loanDetailHtml, /id="loanRepaymentChannel"/);
assert.match(loanDetailHtml, /Mobile money/);
assert.match(loanDetailHtml, /Bank/);
assert.match(loanDetailHtml, /Loan repayment history/);
assert.match(loanDetailHtml, /LR-MM-001/);
assert.match(loanDetailHtml, /Loan repayment schedule/);
assert.match(loanDetailHtml, /arrears/);
assert.match(loanDetailHtml, /Record repayment/);

const guarantorsHtml = sandbox.guarantorsView();
assert.match(guarantorsHtml, /Guarantor requests/);
assert.match(guarantorsHtml, /Pending decisions/);
assert.match(guarantorsHtml, /Accepted guarantees/);
assert.match(guarantorsHtml, /Member exposure/);
assert.match(guarantorsHtml, /Capacity/);
assert.match(guarantorsHtml, /Pending/);
assert.match(guarantorsHtml, /Development Loan/);

sandbox.applyStaffSession({
  token: "staff-chair-token",
  user: { id: "user_green_chair", tenantId: "tenant_green", email: "chair@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
  roleNames: ["Chairperson"],
  permissionIds: ["dashboard:view", "governance:view", "governance:manage", "reports:view", "complaints:view", "complaints:manage", "notifications:view", "notifications:manage"],
  expiresAt: ""
});
sandbox.state.data.users = [
  { id: "user_green_chair", tenantId: "tenant_green", fullName: "Grace Chair", email: "chair@greenvalley.local" },
  { id: "user_green_secretary", tenantId: "tenant_green", fullName: "Sarah Secretary", email: "secretary@greenvalley.local" },
  { id: "user_platform_super", tenantId: "tenant_platform", fullName: "Platform Super Admin", email: "admin@platform.local" }
];
sandbox.state.data.governanceMeetings = [
  {
    id: "meeting_board_aug",
    title: "August board meeting",
    meetingType: "board",
    scheduledAt: "2026-08-30T09:00:00.000Z",
    chairUserId: "user_green_chair",
    status: "scheduled",
    minutes: "Agenda captured",
    openResolutions: 1,
    resolutions: [
      { id: "res_1", title: "Approve credit policy update", ownerUserId: "user_green_secretary", dueDate: "2026-08-20", status: "open", createdAt: "2026-08-08T08:00:00.000Z" }
    ]
  },
  {
    id: "meeting_agm",
    title: "Annual general meeting",
    meetingType: "agm",
    scheduledAt: "2026-07-30T09:00:00.000Z",
    chairUserId: "user_green_chair",
    status: "completed",
    minutes: "Members approved accounts.",
    openResolutions: 0,
    resolutions: [
      { id: "res_2", title: "Publish audited accounts", ownerUserId: "user_green_chair", dueDate: "2026-08-05", status: "closed", createdAt: "2026-07-30T12:00:00.000Z" }
    ]
  }
];
sandbox.state.moduleTabs.governance = "setup";
const governanceSetupHtml = sandbox.governanceView();
assert.match(governanceSetupHtml, /Governance meeting setup/);
assert.match(governanceSetupHtml, /id="governanceMeetingForm"/);
assert.match(governanceSetupHtml, /board/i);
assert.match(governanceSetupHtml, /Create governance meeting/);

sandbox.state.moduleTabs.governance = "register";
const governanceRegisterHtml = sandbox.governanceView();
assert.match(governanceRegisterHtml, /Governance meeting register/);
assert.match(governanceRegisterHtml, /August board meeting/);
assert.match(governanceRegisterHtml, /Annual general meeting/);
assert.match(governanceRegisterHtml, /Grace Chair/);

sandbox.state.moduleTabs.governance = "resolutions";
const governanceResolutionsHtml = sandbox.governanceView();
assert.match(governanceResolutionsHtml, /Resolution action list/);
assert.match(governanceResolutionsHtml, /Approve credit policy update/);
assert.match(governanceResolutionsHtml, /Sarah Secretary/);

sandbox.state.moduleTabs.governance = "detail";
sandbox.state.selectedMeetingId = "meeting_board_aug";
const governanceDetailHtml = sandbox.governanceView();
assert.match(governanceDetailHtml, /Governance meeting detail/);
assert.match(governanceDetailHtml, /id="governanceResolutionForm"/);
assert.match(governanceDetailHtml, /Record resolution/);
assert.match(governanceDetailHtml, /Meeting resolutions/);

sandbox.state.data.chatThreads = [
  { id: "thread_member_1", type: "MEMBER_SUPPORT", tenantId: "tenant_green", memberId: "member_green_amina", subject: "Savings balance query", status: "open", lastMessagePreview: "Please confirm my August savings.", lastMessageAt: "2026-08-08T10:00:00.000Z", unreadCount: 2 },
  { id: "thread_platform_1", type: "PLATFORM_SUPPORT", tenantId: "tenant_green", tenantName: "Green Valley SACCO", subject: "Mobile money callback delay", status: "in_progress", lastMessagePreview: "Airtel callback has not arrived.", lastMessageAt: "2026-08-08T11:00:00.000Z", unreadCount: 1 }
];
sandbox.state.chatMessages = {
  thread_member_1: [
    { senderType: "MEMBER", senderName: "Amina Naki", body: "Please confirm my August savings.", createdAt: "2026-08-08T10:00:00.000Z" },
    { senderType: "STAFF", senderName: "Grace Chair", body: "We have posted your mobile money deposit.", createdAt: "2026-08-08T10:05:00.000Z" }
  ],
  thread_platform_1: [
    { senderType: "STAFF", senderName: "Green Valley Admin", body: "Airtel callback has not arrived.", createdAt: "2026-08-08T11:00:00.000Z" },
    { senderType: "PLATFORM", senderName: "Platform Super Admin", body: "We are checking provider reconciliation.", createdAt: "2026-08-08T11:15:00.000Z" }
  ]
};
sandbox.state.moduleTabs.complaints = "member-chat";
sandbox.state.selectedComplaintId = "thread_member_1";
const saccoMemberChatHtml = sandbox.complaintsView();
assert.match(saccoMemberChatHtml, /SACCO admin - member chat/);
assert.match(saccoMemberChatHtml, /WhatsApp-style member support threads/);
assert.match(saccoMemberChatHtml, /Savings balance query/);
assert.match(saccoMemberChatHtml, /Please confirm my August savings/);
assert.match(saccoMemberChatHtml, /id="chatComposerForm"/);
assert.match(saccoMemberChatHtml, /Send message/);

sandbox.state.moduleTabs.complaints = "platform-chat";
sandbox.state.selectedComplaintId = "thread_platform_1";
const saccoPlatformChatHtml = sandbox.complaintsView();
assert.match(saccoPlatformChatHtml, /SACCO admin - Platform Super Admin chat/);
assert.match(saccoPlatformChatHtml, /Escalate platform, billing or system support messages/);
assert.match(saccoPlatformChatHtml, /Mobile money callback delay/);
assert.match(saccoPlatformChatHtml, /Platform Super Admin/);

sandbox.applyStaffSession({
  token: "staff-platform-super-token",
  user: { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" },
  tenant: { id: "tenant_platform", name: "Platform Administration" },
  roleNames: ["Platform Super Admin"],
  permissionIds: ["complaints:view", "complaints:manage", "notifications:view", "notifications:manage", "reports:view"],
  expiresAt: ""
});
sandbox.state.moduleTabs.complaints = "chat";
sandbox.state.selectedComplaintId = "thread_platform_1";
const platformComplaintChatHtml = sandbox.complaintsView();
assert.match(platformComplaintChatHtml, /SACCO admin - Platform Super Admin chat/);
assert.match(platformComplaintChatHtml, /WhatsApp-style support threads from SACCO administrators/);
assert.match(platformComplaintChatHtml, /Green Valley SACCO/);
assert.match(platformComplaintChatHtml, /We are checking provider reconciliation/);

sandbox.state.moduleTabs.complaints = "list";
const platformComplaintListHtml = sandbox.complaintsView();
assert.match(platformComplaintListHtml, /Complaints from SACCO admins/);
assert.match(platformComplaintListHtml, /Mobile money callback delay/);
assert.doesNotMatch(platformComplaintListHtml, /Savings balance query/);

sandbox.applyStaffSession({
  token: "staff-chair-token",
  user: { id: "user_green_chair", tenantId: "tenant_green", email: "chair@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX" },
  roleNames: ["Chairperson"],
  permissionIds: ["dashboard:view", "governance:view", "governance:manage", "reports:view", "complaints:view", "complaints:manage", "notifications:view", "notifications:manage"],
  expiresAt: ""
});
sandbox.state.data.notificationTemplates = [
  { id: "tpl_1", tenantId: "tenant_green", eventType: "loan_application_submitted", channel: "sms", title: "Loan received", body: "Your loan application has been received.", status: "active", updatedAt: "2026-08-08T09:00:00.000Z" },
  { id: "tpl_2", tenantId: "", eventType: "payment_request_closed", channel: "email", title: "Payment exception", body: "A payment request needs review.", status: "active", updatedAt: "2026-08-08T09:30:00.000Z" }
];
sandbox.state.selectedTemplateId = "tpl_1";
sandbox.state.moduleTabs.notifications = "templates";
const notificationTemplatesHtml = sandbox.notificationsView();
assert.match(notificationTemplatesHtml, /Notification template setup/);
assert.match(notificationTemplatesHtml, /id="notificationTemplateForm"/);
assert.match(notificationTemplatesHtml, /Notification template editor/);
assert.match(notificationTemplatesHtml, /Save template/);
assert.match(notificationTemplatesHtml, /loan_application_submitted/);
assert.match(notificationTemplatesHtml, /payment_request_closed/);

sandbox.state.data.auditEvents = [
  { id: "audit_1", tenantId: "tenant_green", actorUserId: "user_green_chair", actor: "Grace Chair", action: "loan approved", module: "loans", resourceType: "loan", resourceId: "loan_active", ipAddress: "127.0.0.1", result: "Recorded", createdAt: "2026-08-08T12:00:00.000Z" },
  { id: "audit_2", tenantId: "tenant_green", actorUserId: "user_green_admin", actor: "Grace Admin", action: "financial reversal created", module: "transactions", resourceType: "reversal", resourceId: "rev_1", ipAddress: "127.0.0.1", result: "Recorded", createdAt: "2026-08-08T12:30:00.000Z" },
  { id: "audit_3", tenantId: "tenant_green", actorUserId: "user_green_secretary", actor: "Sarah Secretary", action: "role permission updated", module: "users", resourceType: "permission", resourceId: "role_1", ipAddress: "127.0.0.1", result: "Recorded", createdAt: "2026-08-08T13:00:00.000Z" }
];
sandbox.state.moduleTabs.audit = "evidence";
const auditEvidenceHtml = sandbox.auditView();
assert.match(auditEvidenceHtml, /SACCO audit evidence/);
assert.match(auditEvidenceHtml, /Read-only evidence for SACCO approvals, finance actions, reversals, role changes and session activity/);
assert.match(auditEvidenceHtml, /Approvals/);
assert.match(auditEvidenceHtml, /Reversals/);
assert.match(auditEvidenceHtml, /Access control/);
assert.match(auditEvidenceHtml, /Financial activity/);

sandbox.state.moduleTabs.audit = "sensitive";
const auditSensitiveHtml = sandbox.auditView();
assert.match(auditSensitiveHtml, /Sensitive audit queue/);
assert.match(auditSensitiveHtml, /financial reversal created/);
assert.match(auditSensitiveHtml, /role permission updated/);

sandbox.applyStaffSession({
  token: "staff-admin-token",
  user: { id: "user_green_admin", tenantId: "tenant_green", email: "admin@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO", currencyCode: "UGX", allowedCollectionMode: "BOTH", mobileMoneyCollectionActive: true, bankCollectionActive: true },
  roleNames: ["SACCO Administrator"],
  permissionIds: ["dashboard:view", "members:view", "transactions:view", "transactions:create", "transactions:approve", "accounting:post", "roles:create", "settings:view", "reports:view"],
  expiresAt: ""
});
sandbox.state.data.tenants = [
  { id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE", allowedCollectionMode: "BOTH", mobileMoneyCollectionActive: true, bankCollectionActive: true }
];
sandbox.state.data.financialProducts = [
  { id: "prod_sav", tenantId: "tenant_green", productType: "savings", code: "SAV-MONTHLY", name: "Monthly Savings", contributionAmount: 10000, minimumBalance: 0, interestRate: 0, status: "active" },
  { id: "prod_share", tenantId: "tenant_green", productType: "shares", code: "SHARE-STD", name: "Standard Shares", contributionAmount: 5000, minimumBalance: 0, interestRate: 0, status: "active" },
  { id: "prod_welfare", tenantId: "tenant_green", productType: "welfare", code: "WEL-MED", name: "Medical Welfare", contributionAmount: 3000, minimumBalance: 0, interestRate: 0, status: "active" }
];
sandbox.state.data.financialAccounts = [
  { id: "acct_sav_1", tenantId: "tenant_green", memberId: "member_green_amina", membershipNo: "GREE-0001", memberName: "Amina Naki", productId: "prod_sav", productName: "Monthly Savings", accountType: "savings", accountNo: "SAV-0001", status: "active", openedAt: "2026-08-01T09:00:00.000Z" },
  { id: "acct_share_1", tenantId: "tenant_green", memberId: "member_green_amina", membershipNo: "GREE-0001", memberName: "Amina Naki", productId: "prod_share", productName: "Standard Shares", accountType: "share", accountNo: "SHR-0001", status: "active", openedAt: "2026-08-01T09:05:00.000Z" },
  { id: "acct_welfare_1", tenantId: "tenant_green", memberId: "member_green_amina", membershipNo: "GREE-0001", memberName: "Amina Naki", productId: "prod_welfare", productName: "Medical Welfare", accountType: "welfare", accountNo: "WEL-0001", status: "active", openedAt: "2026-08-01T09:10:00.000Z" }
];
sandbox.state.data.welfareClaims = [
  { id: "claim_1", tenantId: "tenant_green", memberId: "member_green_amina", membershipNo: "GREE-0001", memberName: "Amina Naki", claimType: "medical", amount: 50000, channel: "mobile_money", reference: "WEL-001", status: "submitted", submittedAt: "2026-08-08T09:00:00.000Z" },
  { id: "claim_2", tenantId: "tenant_green", memberId: "member_green_brian", membershipNo: "GREE-0002", memberName: "Brian Kato", claimType: "funeral", amount: 75000, channel: "bank", reference: "WEL-002", status: "approved", submittedAt: "2026-08-08T10:00:00.000Z" }
];
sandbox.state.data.chartOfAccounts = [
  { code: "1000", name: "Cash at bank", type: "asset", normalBalance: "debit" },
  { code: "1200", name: "Office equipment", type: "asset", normalBalance: "debit" },
  { code: "5000", name: "Office expenses", type: "expense", normalBalance: "debit" }
];
sandbox.state.data.accountingPeriods = [
  { id: "period_2026", name: "FY 2026", startDate: "2026-01-01", endDate: "2026-12-31", status: "open" }
];
sandbox.state.data.journalEntries = [
  { id: "journal_1", reference: "JNL-001", description: "Mobile money loan repayment", amount: 30000, debitTotal: 30000, creditTotal: 30000, isBalanced: true, status: "posted", postedAt: "2026-08-08T09:00:00.000Z" }
];
sandbox.state.data.expenses = [
  { id: "expense_1", supplierId: "supplier_1", accountCode: "5000", amount: 25000, channel: "cash", reference: "EXP-001", status: "posted" }
];
sandbox.state.data.assets = [
  { id: "asset_1", name: "Office laptop", category: "technology", cost: 1500000, netBookValue: 1400000, location: "Main branch", status: "active" }
];

sandbox.state.moduleTabs.shares = "products";
const sharesProductHtml = sandbox.sharesView();
assert.match(sharesProductHtml, /Shares product setup/);
assert.match(sharesProductHtml, /data-product-form="shares"/);
assert.match(sharesProductHtml, /Create Shares product/);

sandbox.state.moduleTabs.shares = "accounts";
const sharesAccountHtml = sandbox.sharesView();
assert.match(sharesAccountHtml, /Open Shares account/);
assert.match(sharesAccountHtml, /Link an active member to a shares product/);
assert.match(sharesAccountHtml, /SHARE-STD - Standard Shares/);

sandbox.state.moduleTabs.shares = "register";
const sharesRegisterHtml = sandbox.sharesView();
assert.match(sharesRegisterHtml, /Share register/);
assert.match(sharesRegisterHtml, /Standard Shares/);
assert.match(sharesRegisterHtml, /SHR-0001/);

sandbox.state.moduleTabs.welfare = "claims";
const welfareClaimsHtml = sandbox.welfareView();
assert.match(welfareClaimsHtml, /Welfare claim submission/);
assert.match(welfareClaimsHtml, /id="welfareClaimForm"/);
assert.match(welfareClaimsHtml, /Submit welfare claim/);
assert.match(welfareClaimsHtml, /Welfare claims/);
assert.match(welfareClaimsHtml, /WEL-001/);

sandbox.state.moduleTabs.welfare = "detail";
sandbox.state.selectedWelfareClaimId = "claim_2";
const welfareDetailHtml = sandbox.welfareView();
assert.match(welfareDetailHtml, /Welfare claim decision/);
assert.match(welfareDetailHtml, /Member welfare balance/);
assert.match(welfareDetailHtml, /Ready to pay/);
assert.match(welfareDetailHtml, /id="welfareClaimDecisionForm"/);
assert.match(welfareDetailHtml, /Pay claim/);
assert.match(welfareDetailHtml, /mobile_money/);
assert.match(welfareDetailHtml, /Bank/);

sandbox.state.moduleTabs.accounting = "capture";
const accountingCaptureHtml = sandbox.accountingView();
assert.match(accountingCaptureHtml, /Expense capture/);
assert.match(accountingCaptureHtml, /id="expenseForm"/);
assert.match(accountingCaptureHtml, /Post expense/);
assert.match(accountingCaptureHtml, /Fixed asset register/);
assert.match(accountingCaptureHtml, /id="assetForm"/);
assert.match(accountingCaptureHtml, /Register asset/);
assert.match(accountingCaptureHtml, /Office expenses/);
assert.match(accountingCaptureHtml, /Office equipment/);

sandbox.state.moduleTabs.accounting = "journals";
const accountingJournalsHtml = sandbox.accountingView();
assert.match(accountingJournalsHtml, /Recent journal entries/);
assert.match(accountingJournalsHtml, /JNL-001/);
assert.match(accountingJournalsHtml, /Mobile money loan repayment/);

sandbox.state.moduleTabs.accounting = "registers";
const accountingRegistersHtml = sandbox.accountingView();
assert.match(accountingRegistersHtml, /Expenses/);
assert.match(accountingRegistersHtml, /EXP-001/);
assert.match(accountingRegistersHtml, /Assets/);
assert.match(accountingRegistersHtml, /Office laptop/);

sandbox.state.moduleTabs.accounting = "setup";
const accountingSetupHtml = sandbox.accountingView();
assert.match(accountingSetupHtml, /Chart of accounts/);
assert.match(accountingSetupHtml, /Accounting periods/);
assert.match(accountingSetupHtml, /FY 2026/);

sandbox.state.data.branches = [
  { id: "branch_hq", tenantId: "tenant_green", code: "HQ", name: "Main branch", managerUserId: "user_green_admin", address: "Kampala", status: "active", createdAt: "2026-08-01T09:00:00.000Z" }
];
sandbox.state.saccoSettingsTab = "overview";
const settingsOverviewHtml = sandbox.settingsView();
assert.match(settingsOverviewHtml, /SACCO operating settings/);
assert.match(settingsOverviewHtml, /Allowed by platform/);
assert.match(settingsOverviewHtml, /Save collection settings/);
assert.match(settingsOverviewHtml, /Product coverage/);
assert.match(settingsOverviewHtml, /Core contribution types ready/);
assert.match(settingsOverviewHtml, /Ready/);

sandbox.state.saccoSettingsTab = "branches";
const branchSettingsHtml = sandbox.settingsView();
assert.match(branchSettingsHtml, /Branch setup/);
assert.match(branchSettingsHtml, /id="branchSetupForm"/);
assert.match(branchSettingsHtml, /Create branch/);

sandbox.state.saccoSettingsTab = "products";
const productSettingsHtml = sandbox.settingsView();
assert.match(productSettingsHtml, /Contribution product setup/);
assert.match(productSettingsHtml, /Savings/);
assert.match(productSettingsHtml, /Shares/);
assert.match(productSettingsHtml, /Welfare/);
assert.match(productSettingsHtml, /Create product/);

sandbox.state.saccoSettingsTab = "records";
const settingsRecordsHtml = sandbox.settingsView();
assert.match(settingsRecordsHtml, /Branch setup/);
assert.match(settingsRecordsHtml, /Main branch/);
assert.match(settingsRecordsHtml, /Financial product setup/);
assert.match(settingsRecordsHtml, /SAV-MONTHLY/);

sandbox.applyStaffSession({
  token: "staff-secretary-token",
  user: { id: "user_green_secretary", tenantId: "tenant_green", email: "secretary@greenvalley.local" },
  tenant: { id: "tenant_green", name: "Green Valley SACCO" },
  roleNames: ["Secretary"],
  permissionIds: ["dashboard:view", "members:view", "reports:view"],
  expiresAt: ""
});
const readonlyTransactionFormHtml = sandbox.transactionFormPanel();
assert.match(readonlyTransactionFormHtml, /View only/);
assert.match(readonlyTransactionFormHtml, /id="newTransactionType" disabled/);
const readonlyPaymentRequestsHtml = sandbox.paymentRequestOperationsPanel(sandbox.state.data.mobileMoneyPaymentRequests);
assert.match(readonlyPaymentRequestsHtml, /Only users with posting rights can change payment request status/);
assert.match(readonlyPaymentRequestsHtml, /id="paymentRequestReason"[^>]*disabled/);
assert.match(readonlyPaymentRequestsHtml, /data-payment-request-status="failed" disabled/);
const readonlyLoanApplicationHtml = sandbox.loanApplicationPanel();
assert.match(readonlyLoanApplicationHtml, /View only/);
assert.match(readonlyLoanApplicationHtml, /id="newLoanMemberId" disabled/);
const readonlyMemberRegistrationHtml = sandbox.memberRegistrationPanel();
assert.match(readonlyMemberRegistrationHtml, /View only/);
assert.match(readonlyMemberRegistrationHtml, /id="newMemberFullName"[^>]*disabled/);
const readonlyMemberDuesHtml = sandbox.memberDuesPaymentPanel([{ id: "dues_1", memberId: "member_green_amina", planName: "Annual dues", balanceDue: 5000 }], { id: "dues_1", memberId: "member_green_amina", planName: "Annual dues", balanceDue: 5000 });
assert.match(readonlyMemberDuesHtml, /Only users with transaction capture rights can collect member subscription payments/);
assert.doesNotMatch(readonlyMemberDuesHtml, /data-pay-member-dues="1"/);
const readonlyLoanRows = sandbox.buildLoanRows({
  loans: sandbox.dataRows("loans"),
  memberName: sandbox.memberName,
  labelize: sandbox.labelize,
  formatMoney: (value) => `USh ${Number(value || 0).toLocaleString("en-UG")}`
});
const readonlyLoanDetailHtml = sandbox.loanDetailPanel(readonlyLoanRows);
assert.match(readonlyLoanDetailHtml, /View only/);
assert.match(readonlyLoanDetailHtml, /id="loanRepaymentAmount"[^>]*disabled/);
assert.doesNotMatch(readonlyLoanDetailHtml, /Approve loan<\/button>/);

await sandbox.createMemberFromForm({ preventDefault() {} });
assert.match(sandbox.state.memberFormError, /Member creation permission is required/);
await sandbox.recordMemberDuesPayment();
assert.match(sandbox.state.memberDuesError, /Transaction capture permission is required/);

sandbox.state.auth = "member";
sandbox.state.user = null;
sandbox.state.roleNames = [];
sandbox.state.permissionIds = [];
const memberModules = sandbox.visibleModules().map(([id]) => id);
assert.equal(JSON.stringify(memberModules), JSON.stringify(["home", "money", "loans", "payments", "notifications", "complaints", "profile"]));
assert.equal(sandbox.canAccessView("users"), false);

sandbox.state.memberData.dashboard = { tenant: { mobileMoneyCollectionAvailable: false, bankCollectionAvailable: false } };
const noPaymentHtml = sandbox.memberPaymentFormPanel([]);
assert.match(noPaymentHtml, /Payments not available/);
assert.doesNotMatch(noPaymentHtml, /id="memberPaymentForm"/);

sandbox.state.memberData.dashboard = { tenant: { mobileMoneyCollectionAvailable: false, bankCollectionAvailable: true } };
const bankOnlyHtml = sandbox.memberPaymentFormPanel([{ id: "loan_1", product: "Development Loan", outstandingBalance: 120000 }]);
assert.match(bankOnlyHtml, /Bank collection/);
assert.match(bankOnlyHtml, /value="bank_collection"/);
assert.match(bankOnlyHtml, /Development Loan/);
assert.doesNotMatch(bankOnlyHtml, /network-picker/);

sandbox.state.memberData.dashboard = {
  tenant: { mobileMoneyCollectionAvailable: true, bankCollectionAvailable: true },
  paymentProviders: [
    { network: "mtn", label: "MTN MoMo", providerId: "mtn", available: true },
    { network: "airtel", label: "Airtel Money", providerId: "airtel", available: true },
    { network: "mpesa", label: "M-PESA", providerId: "mpesa", available: true },
    { network: "offline", label: "Offline", providerId: "offline", available: false }
  ]
};
const mobileMoneyHtml = sandbox.memberPaymentFormPanel([]);
assert.match(mobileMoneyHtml, /Pay by mobile money/);
assert.match(mobileMoneyHtml, /Bank collection also enabled/);
assert.match(mobileMoneyHtml, /MTN/);
assert.match(mobileMoneyHtml, /Airtel/);
assert.doesNotMatch(mobileMoneyHtml, /M-PESA/);
assert.doesNotMatch(mobileMoneyHtml, /Offline/);

sandbox.state.auth = "staff";
sandbox.state.user = { id: "user_platform_super", tenantId: "tenant_platform", email: "admin@platform.local" };
sandbox.state.roleNames = ["Platform Super Admin"];
sandbox.state.permissionIds = ["notifications:view", "notifications:manage"];
sandbox.state.moduleTabs.notifications = "system-alerts";
sandbox.state.data.tenants = [{ id: "tenant_green", name: "Green Valley SACCO", abbreviation: "GREE" }];
sandbox.state.data.users = [{ id: "user_green_admin", fullName: "Grace Admin", email: "admin@greenvalley.local" }];
sandbox.state.data.members = [{ id: "member_green_amina", membershipNo: "GREE-0001", fullName: "Amina Naki" }];
sandbox.state.data.notifications = [
  {
    id: "delivery_1",
    notificationId: "notification_1",
    tenantId: "tenant_green",
    userId: "user_green_admin",
    eventType: "payment_request_closed",
    channel: "in_app",
    provider: "Tereka",
    recipient: "admin@greenvalley.local",
    status: "sent",
    notificationStatus: "unread",
    message: "Provider prompt expired before member approval.",
    resourceType: "payment_request",
    resourceId: "MMREQ-001",
    createdAt: "2026-08-08T08:30:00.000Z"
  },
  {
    id: "delivery_2",
    notificationId: "notification_2",
    tenantId: "tenant_green",
    memberId: "member_green_amina",
    eventType: "payment_posted",
    channel: "sms",
    provider: "AfroSMS",
    recipient: "+256700000001",
    status: "sent",
    notificationStatus: "read",
    readAt: "2026-08-08T09:00:00.000Z",
    message: "Deposit posted.",
    createdAt: "2026-08-08T09:00:00.000Z"
  }
];
sandbox.state.providerOperationalEvidence = {
  evidenceStatus: "ready",
  notificationProvidersReady: 2,
  notificationProvidersUnavailable: 0,
  mobileMoney: { paymentRequests: 1, pendingPaymentRequests: 0, failedPaymentRequests: 1, callbacksReceived: 1 }
};
const notificationHtml = sandbox.notificationsView();
assert.match(notificationHtml, /Delivered Notifications/);
assert.match(notificationHtml, /Delivery Exceptions/);
assert.match(notificationHtml, /Pending Deliveries/);
assert.match(notificationHtml, /Login Risk Alerts/);
assert.match(notificationHtml, /Compose Notification/);
assert.match(notificationHtml, /System Alerts/);
assert.match(notificationHtml, /Payment exceptions/);
assert.match(notificationHtml, /Payment exception alerts/);
assert.match(notificationHtml, /1 unread/);
assert.match(notificationHtml, /Provider prompt expired before member approval/);
assert.match(notificationHtml, /Payment request MMREQ-001/);
assert.doesNotMatch(notificationHtml, /Deposit posted/);

sandbox.state.moduleTabs.notifications = "delivery-log";
sandbox.state.selectedNotificationDeliveryId = "delivery_2";
const notificationDeliveryHtml = sandbox.notificationsView();
assert.match(notificationDeliveryHtml, /Notification delivery monitor/);
assert.match(notificationDeliveryHtml, /Delivery evidence/);
assert.match(notificationDeliveryHtml, /AfroSMS/);
assert.match(notificationDeliveryHtml, /Deposit posted/);

sandbox.state.moduleTabs.notifications = "compose";
const notificationComposerHtml = sandbox.notificationsView();
assert.match(notificationComposerHtml, /Create Notification/);
assert.match(notificationComposerHtml, /Delivery channels/);
assert.match(notificationComposerHtml, /SACCO \/ recipients/);
assert.match(notificationComposerHtml, /Send Notification/);
assert.ok(sandbox.notificationEventOptions().some((option) => option.value === "payment_request_closed"));

sandbox.state.moduleTabs.settings = "profile";
const platformSettingsProfileHtml = sandbox.platformSettingsView();
assert.match(platformSettingsProfileHtml, /System Settings/);
assert.match(platformSettingsProfileHtml, /Platform Profile/);
assert.match(platformSettingsProfileHtml, /Access &amp; Roles|Access & Roles/);
assert.match(platformSettingsProfileHtml, /Billing &amp; Packages|Billing & Packages/);
assert.match(platformSettingsProfileHtml, /Backup &amp; Recovery|Backup & Recovery/);
assert.match(platformSettingsProfileHtml, /Platform Overview/);
assert.match(platformSettingsProfileHtml, /System Health/);
assert.match(platformSettingsProfileHtml, /Quick Configuration/);
assert.match(platformSettingsProfileHtml, /id="platformProfileForm"/);
assert.match(platformSettingsProfileHtml, /Save platform profile/);
assert.doesNotMatch(platformSettingsProfileHtml, /Profile persistence endpoint pending/);

sandbox.state.moduleTabs.settings = "billing";
const platformSettingsBillingHtml = sandbox.platformSettingsView();
assert.match(platformSettingsBillingHtml, /Subscription and billing settings/);
assert.match(platformSettingsBillingHtml, /Mobile money integrations/);
assert.match(platformSettingsBillingHtml, /Platform mobile-money receiving accounts/);
assert.match(platformSettingsBillingHtml, /SACCO payment accounts/);

sandbox.state.moduleTabs.settings = "security";
const platformSettingsSecurityHtml = sandbox.platformSettingsView();
assert.match(platformSettingsSecurityHtml, /Password and lockout policy/);
assert.match(platformSettingsSecurityHtml, /Compliance and audit settings/);
assert.match(platformSettingsSecurityHtml, /System health and operations settings/);

console.log("Frontend helper tests passed (tables, login fields, role routing, session labels, platform user management, SACCO registration, SACCO member management, SACCO finance/payment workflows, SACCO loan workflows, shares, welfare, accounting, settings, governance, chat, notifications, audit evidence, member payment routes, payment exception alerts).");
