// Startup, login, session restore, refresh and security actions for Tereka Online.
// Loaded before app.js; functions intentionally remain global for classic script compatibility.

async function init() {
  applyRegionalDocumentSettings();
  if (new URLSearchParams(location.search).get("workspace") === "portal") {
    state.theme = "dark";
    applyTheme(state.theme);
    const token = sessionStorage.getItem("tereka-portal-token");
    const kind = sessionStorage.getItem("tereka-portal-kind");
    if (!token || !["staff", "member"].includes(kind)) {
      location.replace("/portal/");
      return;
    }
    bindNetworkStatusEvents();
    startChatPolling();
    state.token = token;
    await (kind === "staff" ? restoreStaff() : restoreMember());
    return;
  }
  bindNetworkStatusEvents();
  startChatPolling();
  await loadRuntimeMetadata();
  state.token = localStorage.getItem(STAFF_TOKEN_KEY) || "";
  const memberToken = localStorage.getItem(MEMBER_TOKEN_KEY) || "";
  if (state.token) {
    restoreStaff();
  } else if (memberToken) {
    state.token = memberToken;
    restoreMember();
  } else {
    renderLogin();
  }
}

async function loadRuntimeMetadata() {
  try {
    const health = await api("/health", {}, "");
    state.runtime = {
      ...state.runtime,
      demoLoginsEnabled: health.demoLoginsEnabled === true,
      healthChecked: true
    };
  } catch {
    state.runtime = {
      ...state.runtime,
      demoLoginsEnabled: false,
      healthChecked: true
    };
  }
}

function demoToolsEnabled() {
  return DEMO_TOOLS_REQUESTED && state.runtime.demoLoginsEnabled === true;
}

function bindNetworkStatusEvents() {
  window.addEventListener("online", () => {
    state.networkOnline = true;
    if (state.auth !== "none") renderShell();
  });
  window.addEventListener("offline", () => {
    state.networkOnline = false;
    if (state.auth !== "none") renderShell();
  });
}

async function restoreStaff() {
  state.auth = "staff";
  renderLoading("Restoring staff session");
  try {
    const session = await api("/auth/me");
    applyStaffSession(session);
    await refreshAll();
  } catch {
    if (exitPortalWorkspace()) return;
    localStorage.removeItem(STAFF_TOKEN_KEY);
    state.auth = "none";
    state.token = "";
    renderLogin();
  }
}

async function restoreMember() {
  state.auth = "member";
  renderLoading("Restoring member session");
  try {
    const session = await api("/member-auth/me");
    state.member = session.member;
    state.tenant = session.tenant;
    state.memberData.balances = session.balances;
    state.memberData.sessionExpiresAt = session.expiresAt || "";
    state.sessionExpiresAt = session.expiresAt || "";
    state.memberData.drafts = loadMemberDrafts(session.member);
    await refreshMember();
  } catch {
    if (exitPortalWorkspace()) return;
    localStorage.removeItem(MEMBER_TOKEN_KEY);
    state.auth = "none";
    state.token = "";
    renderLogin();
  }
}

async function login(code, username, password) {
  state.loading = true;
  try {
    state.lastError = "";
    const staff = await tryStaffLogin(code, username, password);
    if (staff) {
      if (staff.passwordChangeRequired) {
        state.firstLoginCode = code;
        state.firstLoginUsername = username;
        state.firstLoginTemporaryPassword = password;
        state.firstLoginVerificationChannel = staff.verificationChannel || "";
        state.firstLoginError = "";
        renderLogin();
        return;
      }
      if (staff.mfaRequired) {
        state.mfaChallengeId = staff.challengeId || "";
        state.mfaDeliveryChannel = staff.deliveryChannel || "";
        state.mfaDemoCode = staff.demoCode || "";
        state.mfaExpiresAt = staff.expiresAt || "";
        state.mfaMessage = "Enter the verification code to complete staff login.";
        state.mfaError = "";
        renderLogin();
        return;
      }
      applyStaffSession(staff);
      localStorage.setItem(STAFF_TOKEN_KEY, staff.token);
      localStorage.removeItem(MEMBER_TOKEN_KEY);
      await refreshAll();
      return;
    }
    const member = await api("/member-auth/login", {
      method: "POST",
      body: JSON.stringify({ saccoCode: code, identifier: username, password })
    }, "");
    state.auth = "member";
    state.token = member.token;
    state.member = member.member;
    state.tenant = member.tenant;
    state.memberData.balances = member.balances;
    state.memberData.sessionExpiresAt = member.expiresAt || "";
    state.sessionExpiresAt = member.expiresAt || "";
    state.memberData.drafts = loadMemberDrafts(member.member);
    localStorage.setItem(MEMBER_TOKEN_KEY, member.token);
    localStorage.removeItem(STAFF_TOKEN_KEY);
    state.currentView = "home";
    await refreshMember();
  } finally {
    state.loading = false;
  }
}

async function changeFirstLoginPasswordFromForm(event) {
  event.preventDefault();
  const newPassword = value("firstLoginNewPassword");
  const confirmPassword = value("firstLoginConfirmPassword");
  if (newPassword !== confirmPassword) {
    state.firstLoginError = "The new passwords do not match.";
    renderLogin();
    return;
  }
  const button = document.getElementById("firstLoginPasswordButton");
  if (button) {
    button.disabled = true;
    button.textContent = "Changing...";
  }
  try {
    await api("/auth/first-login-password", {
      method: "POST",
      body: JSON.stringify({
        saccoCode: state.firstLoginCode,
        username: state.firstLoginUsername,
        temporaryPassword: state.firstLoginTemporaryPassword,
        newPassword
      })
    }, "");
    clearFirstLoginState();
    state.lastError = "Password changed. Sign in with your new password.";
    renderLogin();
  } catch (error) {
    state.firstLoginError = error.message;
    renderLogin();
  }
}

function clearFirstLoginState() {
  state.firstLoginCode = "";
  state.firstLoginUsername = "";
  state.firstLoginTemporaryPassword = "";
  state.firstLoginVerificationChannel = "";
  state.firstLoginError = "";
}

async function verifyMfaFromForm(event) {
  event.preventDefault();
  state.mfaMessage = "";
  state.mfaError = "";
  const button = document.getElementById("mfaVerifyButton");
  if (button) {
    button.disabled = true;
    button.textContent = "Verifying...";
  }
  try {
    const session = await api("/auth/mfa/verify", {
      method: "POST",
      body: JSON.stringify({
        challengeId: state.mfaChallengeId,
        code: value("mfaCode")
      })
    }, "");
    clearMfaState();
    applyStaffSession(session);
    localStorage.setItem(STAFF_TOKEN_KEY, session.token);
    localStorage.removeItem(MEMBER_TOKEN_KEY);
    await refreshAll();
  } catch (error) {
    state.mfaError = error.message;
    renderLogin();
  } finally {
    if (button) {
      button.disabled = false;
      button.textContent = "Verify and continue";
    }
  }
}

function clearMfaState() {
  state.mfaChallengeId = "";
  state.mfaDeliveryChannel = "";
  state.mfaDemoCode = "";
  state.mfaExpiresAt = "";
  state.mfaMessage = "";
  state.mfaError = "";
}

async function tryStaffLogin(code, username, password) {
  try {
    return await api("/auth/login", {
      method: "POST",
      body: JSON.stringify({ code, saccoCode: code, username, password })
    }, "");
  } catch (error) {
    if (error.code === "PASSWORD_RESET_REQUIRED" || error.status === 423) {
      state.authTab = "forgot";
      state.passwordResetMessage = "Password reset is required before this account can login. Request or enter the reset token to continue.";
      state.passwordResetError = "";
      state.passwordResetConfirmError = "";
      state.passwordResetConfirmMessage = "";
      renderLogin();
      throw error;
    }
    state.lastError = error.message;
    return null;
  }
}

async function requestPasswordResetFromForm(event) {
  event.preventDefault();
  state.passwordResetMessage = "";
  state.passwordResetError = "";
  state.passwordResetToken = "";
  state.passwordResetExpiresAt = "";
  state.passwordResetConfirmMessage = "";
  state.passwordResetConfirmError = "";
  try {
    const response = await api("/auth/password-reset/request", {
      method: "POST",
      body: JSON.stringify({ email: value("passwordResetEmail") })
    }, "");
    state.passwordResetMessage = "If the staff email is active, a password reset request has been recorded.";
    state.passwordResetToken = response.resetToken || "";
    state.passwordResetExpiresAt = response.expiresAt || "";
    renderLogin();
  } catch (error) {
    state.passwordResetError = error.message;
    renderLogin();
  }
}

async function confirmPasswordResetFromForm(event) {
  event.preventDefault();
  state.passwordResetConfirmMessage = "";
  state.passwordResetConfirmError = "";
  try {
    await api("/auth/password-reset/confirm", {
      method: "POST",
      body: JSON.stringify({
        token: value("passwordResetToken"),
        newPassword: value("passwordResetNewPassword")
      })
    }, "");
    state.passwordResetConfirmMessage = "Password reset complete. You can login with the new password.";
    state.passwordResetToken = "";
    state.passwordResetExpiresAt = "";
    renderLogin();
  } catch (error) {
    state.passwordResetConfirmError = error.message;
    renderLogin();
  }
}

function clearPasswordResetState() {
  state.passwordResetMessage = "";
  state.passwordResetError = "";
  state.passwordResetToken = "";
  state.passwordResetExpiresAt = "";
  state.passwordResetConfirmMessage = "";
  state.passwordResetConfirmError = "";
  state.memberResetMessage = "";
  state.memberResetError = "";
  state.memberResetToken = "";
  state.memberResetExpiresAt = "";
  state.memberResetPaymentRequired = false;
  state.memberResetReference = "";
  state.memberResetAmount = 0;
  state.memberResetConfirmMessage = "";
  state.memberResetConfirmError = "";
}

async function requestMemberPasswordResetFromForm(event) {
  event.preventDefault();
  state.memberResetMessage = "";
  state.memberResetError = "";
  state.memberResetToken = "";
  state.memberResetPaymentRequired = false;
  state.memberResetReference = "";
  state.memberResetConfirmMessage = "";
  state.memberResetConfirmError = "";
  try {
    const response = await api("/member-auth/password-reset/request", {
      method: "POST",
      body: JSON.stringify({
        saccoCode: value("memberResetSacco"),
        identifier: value("memberResetIdentifier"),
        channel: value("memberResetChannel")
      })
    }, "");
    state.memberResetPaymentRequired = Boolean(response.paymentRequired);
    state.memberResetReference = response.externalReference || "";
    state.memberResetAmount = response.amount || 0;
    state.memberResetToken = response.resetToken || "";
    state.memberResetExpiresAt = response.expiresAt || "";
    state.memberResetMessage = response.paymentRequired
      ? `To receive your code by SMS, pay UGX ${response.amount} via mobile money using reference ${response.externalReference}. The code activates once payment is confirmed.`
      : "If the account exists, a reset code has been sent to your chosen channel.";
    renderLogin();
  } catch (error) {
    state.memberResetError = error.message;
    renderLogin();
  }
}

async function confirmMemberPasswordResetFromForm(event) {
  event.preventDefault();
  state.memberResetConfirmMessage = "";
  state.memberResetConfirmError = "";
  try {
    await api("/member-auth/password-reset/confirm", {
      method: "POST",
      body: JSON.stringify({
        token: value("memberResetToken"),
        newPassword: value("memberResetNewPassword")
      })
    }, "");
    state.memberResetConfirmMessage = "Password reset complete. You can now log in with your new password.";
    state.memberResetToken = "";
    state.memberResetPaymentRequired = false;
    renderLogin();
  } catch (error) {
    state.memberResetConfirmError = error.message;
    renderLogin();
  }
}

function applyStaffSession(session) {
  state.auth = "staff";
  state.token = session.token || state.token;
  state.user = session.user;
  state.roleNames = session.roleNames || [];
  state.permissionIds = session.permissionIds || [];
  state.tenant = session.tenant || null;
  state.sessionExpiresAt = session.expiresAt || "";
  state.currentView = visibleModules()[0]?.[0] || "dashboard";
}

async function refreshAll() {
  if (!state.networkOnline) {
    state.lastError = t("offlineActionBlocked");
    renderShell();
    return;
  }
  state.loading = true;
  state.lastError = "";
  renderShell();
  const sharedEndpoints = [
    ["tenants", "/tenants"],
    ["subscriptions", "/subscriptions"],
    ["subscriptionPayments", "/subscription-payments"],
    ["subscriptionPackages", "/subscription-packages"],
    ["operations", "/operations/status"],
    ["notifications", "/notifications/deliveries"],
    ["complaints", "/complaints"],
    ["chatThreads", "/chat/threads"],
    ["users", "/users"],
    ["notificationTemplates", "/notification-templates"],
    ["roles", "/roles"],
    ["permissions", "/permissions"],
    ["auditEvents", "/audit-events"],
    ["regulatoryReport", "/regulatory-report"],
    ["securitySummary", "/auth/security-summary"]
  ];
  const tenantOperationalEndpoints = [
    ["members", "/members"],
    ["transactions", "/financial-transactions"],
    ["loans", "/loans"],
    ["pendingLoanRepayments", "/loans/repayments/pending"],
    ["branches", "/branches"],
    ["financialProducts", "/financial-products"],
    ["financialAccounts", "/financial-accounts"],
    ["welfareClaims", "/welfare-claims"],
    ["accountingPeriods", "/accounting-periods"],
    ["chartOfAccounts", "/chart-of-accounts"],
    ["journalEntries", "/journal-entries"],
    ["suppliers", "/suppliers"],
    ["expenses", "/expenses"],
    ["assets", "/assets"],
    ["governanceMeetings", "/governance-meetings"],
    ["statementLines", "/statement-lines"],
    ["reconciliation", "/reconciliation"],
    ["mobileMoneyCallbacks", "/integrations/mobile-money/callbacks"],
    ["mobileMoneyPaymentRequests", "/integrations/mobile-money/payment-requests"]
  ];
  const endpoints = isPlatform() ? [...sharedEndpoints] : [...sharedEndpoints, ...tenantOperationalEndpoints];
  if (isPlatform() && hasPermission("transactions:view")) endpoints.push(["transactions", "/financial-transactions"]);
  if (isPlatform() && hasPermission("transactions:view")) {
    endpoints.push(["platformPaymentApprovalQueue", "/financial-transactions/approval-queue?page=0&size=50"]);
    endpoints.push(["platformPaymentApprovalSummary", "/financial-transactions/approval-summary"]);
  }
  if (isPlatform() && hasPermission("tenants:view")) {
    endpoints.push(["fleetTenants", "/tenants/fleet"]);
    endpoints.push(["fleetSummary", "/tenants/fleet/summary"]);
    endpoints.push(["fleetSavedViews", "/tenants/fleet/views"]);
    endpoints.push(["fleetBulkJobs", "/tenants/fleet/jobs"]);
    endpoints.push(["fleetApprovalQueue", "/tenants/fleet/jobs/approval-queue?page=0&size=50"]);
    endpoints.push(["fleetApprovalSummary", "/tenants/fleet/jobs/approval-summary"]);
    endpoints.push(["fleetIncidentStates", "/tenants/fleet/incidents"]);
    if (hasPermission("subscriptions:view")) endpoints.push(["fleetForecastScenarios", "/tenants/fleet/forecast-scenarios"]);
  }
  if (isPlatform()) endpoints.push(["platformSecurityPolicy", "/platform-security-policy"]);
  if (isPlatform() && hasPermission("subscriptions:view")) endpoints.push(["billingCatalog", "/platform-billing/catalog"]);
  if (isPlatform() && hasPermission("tenants:view")) endpoints.push(["platformPaymentAccounts", "/sacco-payment-accounts?tenantId=tenant_platform"]);
  if (state.user?.tenantId && (hasPermission("tenants:view") || hasPermission("tenants:manage") || hasPermission("sacco-profile:manage"))) {
    endpoints.push(["saccoProfile", `/tenants/${encodeURIComponent(state.user.tenantId)}/profile`]);
  }
  if (!isPlatform()) {
    endpoints.push(["saccoPaymentAccounts", "/sacco-payment-accounts"]);
    endpoints.push(["memberKycPolicy", "/member-kyc-policy"]);
  }
  if (hasPermission("finance-source:view")) endpoints.push(["fundingSources", "/funding-sources"]);
  if (hasPermission("fund-types:view")) endpoints.push(["fundTypes", "/fund-types"]);
  if (!isPlatform() && hasPermission("members:view")) endpoints.push(["memberFundBalances", "/members/fund-balances"]);
  if (!isPlatform() && hasPermission("member-subscription:view")) endpoints.push(["memberSubscriptions", "/member-subscriptions"]);
  if (!isPlatform() && hasPermission("members:approve")) endpoints.push(["staffDirectory", "/members/staff-directory"]);
  if (hasPermission("loans:view")) endpoints.push(["guarantorRequests", "/loans/guarantor-requests"]);
  if (hasPermission("savings-transfer:view")) endpoints.push(["savingsTransfers", "/savings-transfers"]);
  if (isPlatform() && hasPermission("roles:create")) endpoints.push(["notificationIntegrationConfig", "/platform-integrations/notification-config"]);
  if (isPlatform() && hasPermission("roles:create")) endpoints.push(["mobileMoneyIntegrationConfig", "/platform-integrations/mobile-money-config"]);
  if (canAccessView("notifications")) endpoints.push(["notificationProviderStatus", "/notifications/provider-status"]);
  if (canAccessView("notifications")) endpoints.push(["providerOperationalEvidence", "/notifications/provider-evidence"]);
  if (canAccessView("notifications")) endpoints.push(["providerJobRuns", "/notifications/provider-job-runs"]);
  if (canAccessView("notifications")) endpoints.push(["messages", "/notifications/messages"]);
  if (canAccessView("notifications")) endpoints.push(["notificationChannels", "/notification-channels"]);
  const objectKeys = new Set(["operations", "regulatoryReport", "reconciliation", "securitySummary", "platformSecurityPolicy", "notificationIntegrationConfig", "mobileMoneyIntegrationConfig", "providerOperationalEvidence", "notificationChannels", "saccoProfile", "memberKycPolicy", "fleetSummary", "platformPaymentApprovalSummary"]);
  const results = await Promise.all(endpoints.map(async ([key, path]) => {
    const resolvedPath = pagedEndpointPath(key, path);
    return [key, await optionalApi(resolvedPath, objectKeys.has(key) ? null : [])];
  }));
  results.forEach(([key, value]) => {
    if (key === "notificationProviderStatus") {
      state.notificationProviderStatus = Array.isArray(value) ? value : [];
      state.notificationProviderStatusCheckedAt = new Date().toISOString();
    } else if (key === "providerOperationalEvidence") {
      state.providerOperationalEvidence = value || null;
    } else if (key === "notificationChannels") {
      state.notificationChannels = value && typeof value === "object" ? value : {};
    } else {
      state.pageMeta[key] = pageEnvelope(value);
      state.data[key] = value;
    }
  });
  state.lastSync = new Date().toISOString();
  state.loading = false;
  renderShell();
}

async function refreshMember() {
  if (!state.networkOnline) {
    state.lastError = t("offlineActionBlocked");
    renderShell();
    return;
  }
  state.loading = true;
  state.lastError = "";
  renderShell();
  const dashboard = await optionalApi("/member-auth/mobile-dashboard", null);
  const paymentRequests = await optionalApi("/integrations/mobile-money/payment-requests", []);
  state.memberData.dashboard = dashboard || {};
  state.memberData.balances = dashboard?.balances || state.memberData.balances;
  state.memberData.loans = dashboard?.loans || [];
  state.memberData.notifications = dashboard?.notifications || [];
  state.memberData.pendingGuarantors = dashboard?.pendingGuarantorRequests || dashboard?.pendingGuarantors || [];
  state.memberData.paymentRequests = paymentRequests;
  state.memberData.complaints = await optionalApi("/member-auth/complaints", []);
  state.memberData.chatThreads = await optionalApi("/member-auth/chat/threads", []);
  state.memberData.privacyRequests = await optionalApi("/member-auth/privacy-requests", []);
  state.memberData.collectionAccounts = await optionalApi("/member-auth/collection-accounts", []);
  state.memberData.fundBalances = await optionalApi("/member-auth/fund-balances", []);
  state.memberData.loanProducts = await optionalApi("/member-auth/loan-products", []);
  state.memberData.notificationPreferences = await optionalApi("/member-auth/notification-preferences", {});
  state.memberData.guarantorListing = await optionalApi("/member-auth/guarantor-listing", { optOut: false });
  state.memberData.membership = await optionalApi("/member-auth/membership", null);
  state.memberData.drafts = loadMemberDrafts();
  state.lastSync = new Date().toISOString();
  state.loading = false;
  renderShell();
}

function exportSummaryPdf() {
  if (state.currentView === "member-dues" && typeof exportMemberSubscriptionsSummaryPdf === "function") {
    exportMemberSubscriptionsSummaryPdf();
    return;
  }
  const previousTitle = document.title;
  const label = state.auth === "member" ? "Member Account Summary" : `${currentModule()[1]} Summary`;
  document.title = `${contextName()} - ${label} - Powered by Tereka Online`;
  const restore = () => {
    document.title = previousTitle;
    window.removeEventListener("afterprint", restore);
  };
  window.addEventListener("afterprint", restore);
  window.print();
  setTimeout(restore, 2000);
}

function blockOfflineMemberAction(errorKey) {
  if (state.networkOnline) return false;
  state[errorKey] = t("offlineActionBlocked");
  renderShell();
  return true;
}

async function logout() {
  const staff = state.auth === "staff";
  try {
    if (state.token) await api(staff ? "/auth/logout" : "/member-auth/logout");
  } catch {}
  if (exitPortalWorkspace()) return;
  localStorage.removeItem(STAFF_TOKEN_KEY);
  localStorage.removeItem(MEMBER_TOKEN_KEY);
  Object.assign(state, {
    auth: "none",
    authTab: "login",
    token: "",
    user: null,
    member: null,
    tenant: null,
    roleNames: [],
    permissionIds: [],
    currentView: "dashboard",
    sessionMenuOpen: false,
    helpMenuOpen: false,
    accountMenuOpen: false,
    moduleTabs: {},
    chatFilters: {},
    sessionExpiresAt: "",
    passwordResetMessage: "",
    passwordResetError: "",
    passwordResetToken: "",
    passwordResetExpiresAt: "",
    passwordResetConfirmMessage: "",
    passwordResetConfirmError: "",
    mfaChallengeId: "",
    mfaDeliveryChannel: "",
    mfaDemoCode: "",
    mfaExpiresAt: "",
    mfaMessage: "",
    mfaError: "",
    userFormMessage: "",
    userFormError: "",
    selectedUserId: "",
    selectedUserRoles: [],
    selectedUserSessions: [],
    selectedUserPasswordResets: [],
    selectedUserResetToken: "",
    selectedUserResetExpiresAt: "",
    selectedUserMessage: "",
    selectedUserError: "",
    userAdminTab: "add",
    selectedTenantId: "",
    selectedTenant: null,
    selectedTenantProfile: null,
    selectedTenantMessage: "",
    selectedTenantError: "",
    tenantFormMessage: "",
    tenantFormError: "",
    saccoRegistrationTab: "applications",
    saccoApplicationApprovalFilter: "",
    saccoApplicationAccessFilter: "",
    saccoApplicationYearFilter: "",
    saccoApplicationMonthFilter: "",
    publicRegistrationMessage: "",
    publicRegistrationError: "",
    selectedSubscriptionId: "",
    selectedSubscriptionMessage: "",
    selectedSubscriptionError: "",
    selectedPackageId: "",
    selectedPackageMessage: "",
    selectedPackageError: "",
    platformPolicyMessage: "",
    platformPolicyError: "",
    memberFormMessage: "",
    memberFormError: "",
    memberTab: "list",
    selectedMemberId: "",
    selectedMember: null,
    selectedMemberStatement: null,
    selectedMemberNextOfKin: [],
    selectedMemberBeneficiaries: [],
    selectedMemberDocuments: [],
    selectedMemberMessage: "",
    selectedMemberError: "",
    transactionFormMessage: "",
    transactionFormError: "",
    selectedTransactionId: "",
    selectedTransactionReceipt: null,
    selectedTransactionMessage: "",
    selectedTransactionError: "",
    loanFormMessage: "",
    loanFormError: "",
  selectedLoanId: "",
  selectedLoanGuarantors: [],
  selectedLoanRepayments: [],
  selectedLoanSchedule: [],
  selectedLoanMessage: "",
    selectedLoanError: "",
    complaintFormMessage: "",
    complaintFormError: "",
    selectedComplaintId: "",
    selectedComplaintMessage: "",
    selectedComplaintError: "",
    notificationTemplateMessage: "",
    notificationTemplateError: "",
    notificationMessage: "",
    notificationError: "",
    selectedTemplateId: "",
    selectedTemplateMessage: "",
    selectedTemplateError: "",
    branchFormMessage: "",
    branchFormError: "",
    productFormMessage: "",
    productFormError: "",
    saccoSettingsTab: "overview",
    accountFormMessage: "",
    accountFormError: "",
    memberLoanMessage: "",
    memberLoanError: "",
    memberPaymentMessage: "",
    memberPaymentError: "",
    memberComplaintMessage: "",
    memberComplaintError: "",
    memberNotificationMessage: "",
    memberNotificationError: "",
    memberPrivacyMessage: "",
    memberPrivacyError: "",
    memberPrivacyRequestMessage: "",
    memberPrivacyRequestError: "",
    memberGuarantorMessage: "",
    memberGuarantorError: "",
    welfareClaimMessage: "",
    welfareClaimError: "",
    selectedWelfareClaimId: "",
    selectedWelfareClaimMessage: "",
    selectedWelfareClaimError: "",
    expenseFormMessage: "",
    expenseFormError: "",
    assetFormMessage: "",
    assetFormError: "",
    governanceMeetingMessage: "",
    governanceMeetingError: "",
    selectedMeetingId: "",
    selectedMeetingMessage: "",
    selectedMeetingError: "",
    data: emptyData(),
    pageMeta: {},
    memberData: emptyMemberData()
  });
  renderLogin();
}

function exitPortalWorkspace() {
  const currentLocation = globalThis.location;
  if (!currentLocation || new URLSearchParams(currentLocation.search).get("workspace") !== "portal") return false;
  sessionStorage.removeItem("tereka-portal-token");
  sessionStorage.removeItem("tereka-portal-kind");
  currentLocation.replace("/portal/");
  return true;
}

async function extendSession() {
  if (state.auth === "none") return;
  state.loading = true;
  state.lastError = "";
  state.sessionMenuOpen = false;
  renderShell();
  try {
    const response = await api(state.auth === "member" ? "/member-auth/extend-session" : "/auth/extend-session", { method: "POST" });
    state.sessionExpiresAt = response.expiresAt || "";
    if (state.auth === "member") state.memberData.sessionExpiresAt = response.expiresAt || "";
    await (state.auth === "member" ? refreshMember() : refreshAll());
  } catch (error) {
    state.lastError = error.message || "Could not extend the current session.";
  } finally {
    state.loading = false;
    renderShell();
  }
}

async function updateCurrentUserMfa(enabled) {
  if (state.auth !== "staff") return;
  state.loading = true;
  state.lastError = "";
  renderShell();
  try {
    await api(enabled ? "/auth/mfa/enable" : "/auth/mfa/disable", { method: "POST" });
    if (state.user) state.user.mfaEnabled = enabled;
    await refreshAll();
  } catch (error) {
    state.lastError = error.message || "Could not update MFA status.";
  } finally {
    state.loading = false;
    renderShell();
  }
}
