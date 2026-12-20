(() => {
  "use strict";

  const API = "/api/v1";
  const TOKEN_KEY = "tereka-portal-token";
  const SESSION_KIND_KEY = "tereka-portal-kind";
  const SETUP_STEPS = ["fund-sources", "withdrawal-fees", "withdrawal-window", "loan-charge", "confirm"];
  const SETUP_TABS = [3, 0, 1, 2, 6];
  const SETTINGS_TABS = [3, 4, 5, 0, 1, 2, 7, 8];
  const adminPortal = /^\/AdminPortal\/?$/.test(location.pathname);
  const state = {
    accountType: "staff",
    token: sessionStorage.getItem(TOKEN_KEY) || "",
    kind: sessionStorage.getItem(SESSION_KIND_KEY) || "",
    session: null,
    subscriptions: [],
    packages: [],
    subscriptionFleet: { search: "", page: 0, size: 20, renewal: "" },
    adminSacco: null,
    adminSaccoSection: "profile",
    adminRelworxSacco: null,
    membership: null,
    smsWallet: null,
    smsWalletRestriction: "",
    currentView: "overview",
    memberOverviewTab: "savings",
    setupRequired: false,
    setupStep: 0,
    chairSettingTab: 3,
    register: null,
    auditMemberId: null,
    auditFund: "",
    auditReturn: null,
    staffMemberSelection: null,
    purchase: null,
    challengeId: ""
  };

  const byId = (id) => document.getElementById(id);
  const money = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 0 });
  const integer = new Intl.NumberFormat("en-UG", { maximumFractionDigits: 0 });
  const platformCan = (permission) => (state.session?.permissionIds || []).includes(permission);
  const adminWorkspace = window.createTerekaAdminWorkspace({
    api, can: platformCan, escapeHtml, number, integer, money, date, label, empty, showMessage, bindSettingsForm,
    sessionUserId: () => state.session?.user?.id,
    canEditPlatformRoles: () => platformCan("users:create") && (state.session?.roleNames ?? [])
      .some((role) => ["platform admin", "platform super admin"].includes(role.trim().toLowerCase())),
    downloadEvidence: async (path, filename) => {
      const response = await fetch(API + path, { headers: { Authorization: `Bearer ${state.token}` } });
      if (!response.ok) throw new Error("Unable to download this document.");
      const link = document.createElement("a");
      link.download = filename || "sacco-evidence";
      link.href = URL.createObjectURL(await response.blob());
      document.body.append(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    }
  });

  document.addEventListener("DOMContentLoaded", init);

  async function init() {
    configurePortalInstall();
    bindEvents();
    if (adminPortal) {
      byId("loginTitle").textContent = "Platform admin sign in";
      document.querySelector(".login-copy h1").textContent = "Manage the Tereka platform.";
      document.querySelector(".login-kicker").textContent = "Administration";
      document.querySelector(".login-provider").hidden = true;
      byId("identifierLabel").textContent = "Username";
      byId("saccoCodeField").hidden = true;
      byId("saccoCode").disabled = true;
      byId("publicAccountActions").hidden = true;
      document.querySelector(".account-switch").hidden = true;
      document.title = "Tereka Online Admin Portal";
    }
    if (!state.token || !state.kind) return showLogin();
    try {
      state.session = await api(state.kind === "member" ? "/member-auth/me" : "/auth/me");
      if (adminPortal !== isPlatform()) {
        location.replace(isPlatform() ? "/AdminPortal/" : "/portal/");
        return;
      }
      await loadPortalData();
      showApp();
    } catch {
      clearSession();
      showLogin("Your portal session expired. Sign in again.");
    }
  }

  function configurePortalInstall() {
    const app = adminPortal ? "admin" : "sacco";
    byId("portalInstallManifest").href = `/portal/${app}.webmanifest`;
    byId("portalTouchIcon").href = `/portal/${app}-192.png`;
    if ("serviceWorker" in navigator) {
      navigator.serviceWorker.register("/portal-worker.js", {
        scope: adminPortal ? "/AdminPortal" : "/portal"
      }).catch(() => { /* Browser installation still uses the manifest where supported. */ });
    }
  }

  function bindEvents() {
    const phoneLayout = matchMedia("(max-width: 767px), (max-width: 900px) and (max-height: 600px) and (pointer: coarse)");
    const app = byId("appView");
    const sidebar = app.querySelector(".side-card");
    const menu = app.querySelector(".portal-nav");
    const assistance = app.querySelector(".support-note");
    const placeNavigation = () => {
      if (phoneLayout.matches) {
        app.prepend(menu);
        app.append(assistance);
        revealSelectedPhoneMenuItem();
      } else {
        sidebar.append(menu, assistance);
      }
    };
    phoneLayout.addEventListener("change", placeNavigation);
    placeNavigation();
    document.querySelectorAll("[data-account-type]").forEach((button) => button.addEventListener("click", () => setAccountType(button.dataset.accountType)));
    document.querySelectorAll("[data-view]").forEach((button) => button.addEventListener("click", () => {
      if (button.dataset.view === "member-audit") {
        state.auditMemberId = null;
        state.auditFund = "";
        state.auditReturn = null;
      }
      setView(button.dataset.view);
    }));
    byId("loginForm").addEventListener("submit", login);
    byId("openPasswordReset").addEventListener("click", openPasswordReset);
    byId("openGroupRegistration").addEventListener("click", openGroupRegistration);
    byId("passwordToggle").addEventListener("click", () => setPasswordVisible(byId("password").type === "password"));
    byId("logoutButton").addEventListener("click", logout);
    byId("refreshButton").addEventListener("click", refresh);
    byId("purchaseForm").addEventListener("submit", submitPurchase);
    const purchaseDialog = byId("purchaseDialog");
    purchaseDialog.querySelectorAll("[data-close-purchase]").forEach((button) => {
      button.addEventListener("click", () => purchaseDialog.close());
    });
    byId("mfaForm").addEventListener("submit", verifyMfa);
    byId("mfaCancel").addEventListener("click", () => byId("mfaDialog").close());
    byId("workspaceContent").addEventListener("click", handleWorkspaceAction);
  }

  function setAccountType(type) {
    state.accountType = type === "member" ? "member" : "staff";
    const member = state.accountType === "member";
    document.querySelectorAll("[data-account-type]").forEach((button) => {
      const selected = button.dataset.accountType === state.accountType;
      button.classList.toggle("active", selected);
      button.setAttribute("aria-pressed", String(selected));
    });
    byId("identifierLabel").textContent = member ? "Member username" : "Email, phone or username";
    byId("identifier").placeholder = member ? "e.g. HOIM-0001" : "";
  }

  function setPasswordVisible(visible) {
    byId("password").type = visible ? "text" : "password";
    byId("passwordToggle").setAttribute("aria-pressed", String(visible));
  }

  function showAccountDialog(title, fields, submitLabel, submit) {
    const dialog = byId("accountDialog");
    dialog.innerHTML = `<form class="form-stack">
      <div class="dialog-heading"><h2 id="accountDialogTitle">${title}</h2>
        <button type="button" class="icon-button" aria-label="Close">&times;</button></div>
      ${fields}
      <p class="message" role="status" hidden></p>
      <button class="button primary" type="submit">${submitLabel}</button>
    </form>`;
    const form = dialog.querySelector("form");
    const status = form.querySelector('[role="status"]');
    form.querySelector(".icon-button").addEventListener("click", () => dialog.close());
    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const button = event.submitter;
      button.disabled = true;
      showMessage(status, "");
      try {
        await submit(new FormData(form), () => dialog.open && form.isConnected, status);
      } catch (error) {
        if (dialog.open && form.isConnected) showMessage(status, error.message, "error");
      } finally {
        button.disabled = false;
      }
    });
    if (!dialog.open) dialog.showModal();
    form.querySelector("input")?.focus();
  }

  function openPasswordReset() {
    const member = state.accountType === "member";
    const endpoint = member ? "/member-auth/password-reset" : "/auth/password-reset";
    showAccountDialog("Forgot password?", `
      <label><span>SACCO ID</span><input name="saccoCode" value="${escapeHtml(byId("saccoCode").value.trim())}" autocomplete="organization" required></label>
      <label><span>${member ? "Member username" : "Email, phone or username"}</span><input name="identifier" value="${escapeHtml(byId("identifier").value.trim())}" autocomplete="username" required></label>
      <label><span>Send reset code by</span><select name="channel"><option value="email">Email</option><option value="sms">SMS</option></select></label>
      <p class="muted">SMS delivery uses available SMS credits.</p>`, "Send reset code", async (data, current) => {
      const saccoCode = data.get("saccoCode").trim();
      const identifier = data.get("identifier").trim();
      if (!saccoCode || !identifier) throw new Error("Enter your SACCO ID and username.");
      if (saccoCode.toUpperCase() === "PLATFORM") throw new Error("Use your platform account recovery process.");
      await api(`${endpoint}/request`, { method: "POST", body: { saccoCode, identifier, channel: data.get("channel") } }, "");
      if (current()) openResetConfirmation(endpoint, member);
    });
  }

  function openResetConfirmation(endpoint, member) {
    const minimum = member ? 8 : 12;
    showAccountDialog("Set a new password", `
      <p class="muted">If the account is eligible, a reset code will be sent to the selected contact.</p>
      <label><span>Reset code</span><input name="token" autocomplete="one-time-code" required></label>
      <label><span>New password</span><input name="password" type="password" autocomplete="new-password" minlength="${minimum}" required></label>
      <label><span>Confirm new password</span><input name="confirm" type="password" autocomplete="new-password" minlength="${minimum}" required></label>`,
    "Reset password", async (data, current) => {
      const newPassword = data.get("password");
      if (newPassword !== data.get("confirm")) throw new Error("The passwords do not match.");
      await api(`${endpoint}/confirm`, { method: "POST", body: { token: data.get("token").trim(), newPassword } }, "");
      if (!current()) return;
      byId("accountDialog").close();
      byId("password").value = "";
      showMessage(byId("loginMessage"), "Password reset. Sign in with your new password.", "success");
    });
  }

  function openFirstLoginPassword(saccoCode, username, temporaryPassword, verificationChannel) {
    showAccountDialog("Choose a permanent password", `
      <p class="muted">Your temporary password verified access to your ${escapeHtml(verificationChannel || "registered contact")}. Choose a permanent password to continue.</p>
      <label><span>New password</span><input name="password" type="password" autocomplete="new-password" minlength="12" required></label>
      <label><span>Confirm new password</span><input name="confirm" type="password" autocomplete="new-password" minlength="12" required></label>`,
    "Change password", async (data, current) => {
      const newPassword = data.get("password");
      if (newPassword !== data.get("confirm")) throw new Error("The passwords do not match.");
      await api("/auth/first-login-password", {
        method: "POST",
        body: { saccoCode, username, temporaryPassword, newPassword }
      }, "");
      if (!current()) return;
      byId("accountDialog").close();
      byId("password").value = "";
      showMessage(byId("loginMessage"), "Password changed. Sign in with your new password.", "success");
      byId("password").focus();
    });
  }

  function openGroupRegistration() {
    const officials = [["chairman", "Chairperson"], ["viceChairPerson", "Vice Chairperson"], ["secretary", "Secretary"], ["treasurer", "Treasurer"]];
    const endpoint = "/public/group-registrations";
    showAccountDialog("Register group", `
      <label><span>SACCO / group name</span><input name="groupName" maxlength="160" aria-describedby="groupNameAvailability" required></label>
      <div class="action-row"><button id="checkGroupName" class="button ghost" type="button">Check SACCO name</button></div>
      <p id="groupNameAvailability" class="message" aria-live="polite" hidden></p>
      <label><span>Address</span><input name="address" maxlength="240" required></label>
      <label><span>Expected total members</span><input name="expectedMemberCount" type="number" inputmode="numeric" min="4" max="250" step="1" value="4" aria-describedby="groupBillingEstimate" required></label>
      <p id="groupBillingEstimate" class="registration-estimate" aria-live="polite"></p>
      <p class="muted">Include the four officials in the expected total. Each registered person costs UGX 5,000 per year. This is a planning estimate; the payable balance follows the people actually registered.</p>
      <p class="muted">Register all four officials. Each official needs a different active Ugandan mobile number. Email is optional. Temporary-password SMS costs are covered by the proprietor SMS account.</p>
      ${officials.map(([name, title]) => `<fieldset class="registration-official"><legend>${title}</legend>
        <label><span>Full name</span><input name="${name}.fullName" maxlength="160" required></label>
        <label><span>Active telephone</span><input name="${name}.phone" type="tel" inputmode="tel" maxlength="40" placeholder="e.g. 0772123456" required></label>
        <label><span>Email (optional)</span><input name="${name}.email" type="email" maxlength="160"></label>
    </fieldset>`).join("")}`, "Register group", async (data, current) => {
      const groupName = data.get("groupName").trim();
      const address = data.get("address").trim();
      if (!groupName || !address) throw new Error("Enter the group name and address.");
      const expectedMemberCount = Number(data.get("expectedMemberCount"));
      if (!Number.isInteger(expectedMemberCount) || expectedMemberCount < 4 || expectedMemberCount > 250) {
        throw new Error("Enter an expected membership between 4 and 250 people, including the four officials.");
      }
      const body = { groupName, address, expectedMemberCount };
      const phones = new Set();
      const emails = new Set();
      for (const [key, title] of officials) {
        const fullName = data.get(`${key}.fullName`).trim();
        const phone = data.get(`${key}.phone`).trim();
        const email = data.get(`${key}.email`).trim();
        if (!fullName || !phone) throw new Error(`Enter a name and telephone number for the ${title}.`);
        const normalizedPhone = phone.replace(/[()\s-]/g, "").replace(/^\+256/, "0").replace(/^256/, "0");
        if (!/^07\d{8}$/.test(normalizedPhone)) {
          throw new Error(`Enter an active Ugandan mobile number for the ${title}, such as 0772123456.`);
        }
        if (phones.has(normalizedPhone)) throw new Error("Each group official must have a different telephone number.");
        phones.add(normalizedPhone);
        const normalizedEmail = email.toLowerCase();
        if (normalizedEmail && emails.has(normalizedEmail)) throw new Error("Each group official must have a different email address.");
        if (normalizedEmail) emails.add(normalizedEmail);
        body[key] = { fullName, phone, ...(email ? { email } : {}) };
      }
      if (checkedGroupName !== normalizedGroupName(groupName)) {
        const available = await checkGroupNameAvailability(groupName, current);
        if (!available) throw new Error("A SACCO with the same or a similar name already exists.");
      }
      const result = await api(endpoint, { method: "POST", body }, "");
      if (!current()) return;
      setAccountType("staff");
      byId("saccoCode").value = result.organizationCode || "";
      showGroupRegistrationSuccess(result);
    });
    const dialog = byId("accountDialog");
    const groupNameField = dialog.querySelector('[name="groupName"]');
    const checkNameButton = byId("checkGroupName");
    const nameAvailability = byId("groupNameAvailability");
    let checkedGroupName = "";
    const normalizedGroupName = (value) => value.trim().replace(/\s+/g, " ").toLowerCase();
    const checkGroupNameAvailability = async (groupName, current) => {
      const name = groupName.trim();
      if (!name || name.length > 160) throw new Error("Enter a SACCO name up to 160 characters.");
      setBusy(checkNameButton, true, "Checking…");
      showMessage(nameAvailability, "Checking whether this SACCO name is available…");
      try {
        const match = await api(`${endpoint}/name-availability?name=${encodeURIComponent(name)}`, {}, "");
        if (!current()) return false;
        checkedGroupName = match.available ? normalizedGroupName(name) : "";
        showMessage(nameAvailability, match.available
          ? "This SACCO name is available."
          : "A SACCO with the same or a similar name already exists.", match.available ? "success" : "error");
        return Boolean(match.available);
      } catch (error) {
        if (current()) showMessage(nameAvailability, error.message, "error");
        throw error;
      } finally {
        if (current()) setBusy(checkNameButton, false, "Check SACCO name");
      }
    };
    checkNameButton.addEventListener("click", () => {
      void checkGroupNameAvailability(groupNameField.value, () => dialog.open && groupNameField.isConnected)
        .catch(() => { /* The inline availability message already explains the failure. */ });
    });
    groupNameField.addEventListener("input", () => {
      if (checkedGroupName !== normalizedGroupName(groupNameField.value)) {
        checkedGroupName = "";
        showMessage(nameAvailability, "");
      }
    });
    const expectedMembers = dialog.querySelector('[name="expectedMemberCount"]');
    const estimate = byId("groupBillingEstimate");
    const updateEstimate = () => {
      const count = Number(expectedMembers.value);
      estimate.textContent = Number.isInteger(count) && count >= 4 && count <= 250
        ? `${integer.format(count)} expected members × UGX 5,000 = UGX ${integer.format(count * 5000)} estimated per year.`
        : "Enter between 4 and 250 expected members.";
    };
    expectedMembers.addEventListener("input", updateEstimate);
    updateEstimate();
  }

  function showGroupRegistrationSuccess(result) {
    const dialog = byId("accountDialog");
    const code = result.organizationCode || "Check your registration notice";
    const expectedMembers = Number(result.expectedMemberCount || 0);
    const estimate = Number(result.estimatedAnnualSubscription || 0);
    dialog.innerHTML = `<section class="registration-success" aria-labelledby="registrationSuccessTitle">
      <div class="dialog-heading"><h2 id="registrationSuccessTitle">Group registered</h2>
        <button type="button" class="icon-button" aria-label="Close">&times;</button></div>
      <p>Your SACCO ID is:</p>
      <strong class="registration-code">${escapeHtml(code)}</strong>
      <ol>
        <li>Share this SACCO ID with the Chairperson, Vice Chairperson, Secretary, and Treasurer.</li>
        <li>Each official should check their active telephone for a temporary password. Email is an optional additional contact.</li>
        <li>Sign in as Staff and choose a permanent password when prompted.</li>
      </ol>
      ${expectedMembers > 0 && estimate > 0 ? `<p><strong>Planning estimate:</strong> ${integer.format(expectedMembers)} people × UGX 5,000 = UGX ${integer.format(estimate)} per year. Your payable balance is recalculated from people actually registered.</p>` : ""}
      <p class="muted">Registration SMS costs are covered by the proprietor SMS account. Each official uses their own contact and password. Do not share temporary passwords.</p>
      <button class="button primary" type="button" data-continue-login>Continue to sign in</button>
    </section>`;
    const close = () => {
      dialog.close();
      showMessage(byId("loginMessage"), `Group registered. SACCO ID: ${code}.`, "success");
      byId("identifier").focus();
    };
    dialog.querySelector(".icon-button").addEventListener("click", close);
    dialog.querySelector("[data-continue-login]").addEventListener("click", close);
  }

  async function login(event) {
    event.preventDefault();
    setBusy(byId("loginButton"), true, "Signing in...");
    showMessage(byId("loginMessage"), "");
    const identifier = byId("identifier").value.trim();
    const password = byId("password").value;
    const accountType = state.accountType;
    const saccoCode = adminPortal ? "PLATFORM" : byId("saccoCode").value.trim();
    setPasswordVisible(false);
    try {
      if (!adminPortal && saccoCode.toUpperCase() === "PLATFORM") {
        throw new Error("Platform accounts sign in at /AdminPortal/.");
      }
      const result = await api(accountType === "member" ? "/member-auth/login" : "/auth/login", {
        method: "POST",
        body: accountType === "member"
          ? { saccoCode, identifier, password, deviceLabel: webDeviceLabel(), platform: "web" }
          : { code: saccoCode, saccoCode, username: identifier, password, deviceLabel: webDeviceLabel(), platform: "web" }
      }, "");
      if (result.passwordChangeRequired) {
        openFirstLoginPassword(saccoCode, identifier, password, result.verificationChannel);
        return;
      }
      byId("password").value = "";
      if (result.mfaRequired) {
        state.challengeId = result.challengeId;
        byId("mfaDialog").showModal();
        byId("mfaCode").focus();
        return;
      }
      await completeLogin(result, accountType);
    } catch (error) {
      showMessage(byId("loginMessage"), error.message, "error");
    } finally {
      setBusy(byId("loginButton"), false, "Sign in");
    }
  }

  async function verifyMfa(event) {
    event.preventDefault();
    showMessage(byId("mfaMessage"), "");
    try {
      const result = await api("/auth/mfa/verify", { method: "POST", body: { challengeId: state.challengeId, code: byId("mfaCode").value.trim() } }, "");
      byId("mfaDialog").close();
      await completeLogin(result, "staff");
    } catch (error) {
      showMessage(byId("mfaMessage"), error.message, "error");
    }
  }

  async function completeLogin(result, kind) {
    const platform = kind === "staff" && (result.user?.tenantId === "tenant_platform" || result.tenant?.id === "tenant_platform");
    if (adminPortal !== platform) {
      if (result.token) {
        try { await api(kind === "member" ? "/member-auth/logout" : "/auth/logout", { method: "POST" }, result.token); } catch { /* do not retain a token for another portal */ }
      }
      throw new Error(adminPortal ? "A platform account is required." : "Platform accounts sign in at /AdminPortal/.");
    }
    state.token = result.token;
    state.kind = kind;
    state.session = result;
    sessionStorage.setItem(TOKEN_KEY, state.token);
    sessionStorage.setItem(SESSION_KIND_KEY, kind);
    await loadPortalData();
    showApp();
  }

  async function logout() {
    try { await api(state.kind === "member" ? "/member-auth/logout" : "/auth/logout", { method: "POST" }); } catch { /* local logout remains authoritative */ }
    clearSession();
    showLogin("You have signed out.");
  }

  function clearSession() {
    state.setupRequired = false;
    state.setupStep = 0;
    state.chairSettingTab = 3;
    state.register = null;
    state.token = "";
    state.kind = "";
    state.session = null;
    state.subscriptions = [];
    state.subscriptionFleet = { search: "", page: 0, size: 20, renewal: "" };
    state.adminSacco = null;
    state.adminSaccoSection = "profile";
    state.adminRelworxSacco = null;
    state.membership = null;
    state.smsWallet = null;
    state.smsWalletRestriction = "";
    state.currentView = "overview";
    state.memberOverviewTab = "savings";
    state.auditMemberId = null;
    state.auditFund = "";
    state.auditReturn = null;
    state.staffMemberSelection = null;
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(SESSION_KIND_KEY);
  }

  async function loadPortalData() {
    if (state.kind === "member") {
      const [membership, wallet] = await Promise.all([
        optionalApi("/member-auth/membership", null),
        optionalApi("/member-auth/sms/wallet", null)
          .then((data) => ({ data, restriction: "" }))
          .catch((error) => {
            if (error.status !== 402 || !["MEMBER_APP_SUBSCRIPTION_REQUIRED", "SACCO_SUBSCRIPTION_REQUIRED"].includes(error.code)) throw error;
            return { data: null, restriction: error.code };
          })
      ]);
      state.membership = membership;
      state.smsWallet = wallet.data;
      state.smsWalletRestriction = wallet.restriction;
      return;
    }
    if (isPlatform()) return;
    const [subscriptions, packages, setup] = await Promise.all([
      optionalApi("/subscriptions", []),
      optionalApi("/subscription-packages", []),
      cashRole("chairperson") ? api("/financial-products/confirm-setup") : null
    ]);
    const nextStep = setup?.missingSteps?.[0] || "confirm";
    Object.assign(state, {
      subscriptions, packages,
      setupRequired: setup?.confirmed === false,
      setupStep: setup?.confirmed === false ? Math.max(0, SETUP_STEPS.indexOf(nextStep)) : 0
    });
  }

  async function refresh() {
    setBusy(byId("refreshButton"), true, "Refreshing...");
    try {
      if (state.currentView === "guarantees") {
        await renderMemberGuarantees();
        return;
      }
      if (state.currentView === "profile") {
        await renderMemberProfile();
        return;
      }
      if (state.currentView === "sessions") {
        await renderSessions();
        return;
      }
      if (state.currentView === "support") {
        await renderMemberSupport();
        return;
      }
      if (state.currentView === "meetings") {
        await renderMeetings();
        return;
      }
      if (state.currentView === "cash-closing") {
        await renderCashClosing();
        return;
      }
      if (state.currentView === "bulk-withdrawals") {
        await renderBulkWithdrawals();
        return;
      }
      if (state.currentView === "loan-follow-up") {
        await renderLoanFollowUp();
        return;
      }
      if (state.currentView === "statement") {
        await renderMemberStatement();
        return;
      }
      if (state.currentView === "inbox") {
        await renderMemberInbox();
        return;
      }
      if (["balances", "loans"].includes(state.currentView)) {
        await renderOperations();
        return;
      }
      await loadPortalData();
      render();
      showMessage(byId("statusMessage"), "Account information refreshed.", "success");
    } catch (error) {
      showMessage(byId("statusMessage"), error.message, "error");
    } finally {
      setBusy(byId("refreshButton"), false, "Refresh");
    }
  }

  function showLogin(message = "") {
    document.body.classList.add("portal-sign-in");
    document.body.classList.remove("member-workspace", "staff-workspace", "light-staff-workspace");
    byId("loginView").hidden = false;
    byId("appView").hidden = true;
    byId("sessionActions").hidden = true;
    if (message) showMessage(byId("loginMessage"), message, "success");
  }

  function showApp() {
    document.body.classList.remove("portal-sign-in");
    const isMember = state.kind === "member";
    const isStaff = state.kind === "staff" && !isPlatform();
    document.body.classList.toggle("member-workspace", isMember);
    document.body.classList.toggle("staff-workspace", isStaff);
    document.body.classList.toggle("light-staff-workspace", !isMember && (isPlatform()
      || (isStaff && financialOfficialRole())));
    byId("loginView").hidden = true;
    byId("appView").hidden = false;
    byId("sessionActions").hidden = false;
    const identity = identityDetails();
    byId("sessionIdentity").textContent = identity.context;
    byId("memberTopIdentity").hidden = !isMember;
    document.querySelector(".member-sidebar-brand").hidden = !isMember;
    byId("memberTopName").textContent = identity.name;
    byId("memberTopInitial").textContent = identity.name.slice(0, 1).toUpperCase();
    if (isMember || isStaff) addPortalNavigationIcons();
    byId("profileName").textContent = identity.name;
    byId("profileContext").textContent = identity.context;
    const workspaceLabel = byId("profileWorkspace");
    workspaceLabel.hidden = !isStaff;
    workspaceLabel.textContent = isStaff ? staffWorkspaceLabel() : "";
    byId("profileInitial").textContent = identity.name.slice(0, 1).toUpperCase();
    document.querySelector('[data-view="members"]').hidden = !isStaff
      || !state.session?.permissionIds?.some((permission) => ["members:view", "members:create", "members:approve"].includes(permission));
    document.querySelector('[data-view="staff-access"]').hidden = !isStaff
      || !state.session?.permissionIds?.includes("users:view");
    document.querySelector('[data-view="member-dues"]').hidden =
      !isStaff || !(cashRole("chairperson") || cashRole("secretary"));
    document.querySelector('[data-view="chairperson-settings"]').hidden =
      !isStaff || !cashRole("chairperson") || (!state.setupRequired && !state.session?.permissionIds?.includes("sacco-profile:manage"));
    document.querySelector('[data-view="branches"]').hidden =
      !isStaff || !state.session?.permissionIds?.includes("sacco-profile:manage");
    document.querySelector('[data-view="support-queue"]').hidden =
      (!isStaff && !isPlatform()) || !state.session?.permissionIds?.includes("complaints:view");
    document.querySelector('[data-view="platform-relworx"]').hidden = !adminPortal || !isPlatform() || !(platformCan("tenants:view") && platformCan("tenants:manage"));
    document.querySelector('[data-view="platform-saccos"]').hidden = !isPlatform() || !platformCan("tenants:view");
    document.querySelector('[data-view="platform-security"]').hidden = !isPlatform()
      || !(platformCan("audit:view") || platformCan("roles:view") || platformCan("users:view"));
    document.querySelector('[data-view="platform-payment-methods"]').hidden = !isPlatform() || !platformCan("subscriptions:view");
    document.querySelector('[data-view="platform-deposit-channels"]').hidden = !isPlatform() || !platformCan("reports:view");
    document.querySelector('[data-view="subscriptions"]').hidden = isPlatform() && !platformCan("subscriptions:view");
    document.querySelector('[data-view="sms"]').hidden = isPlatform() && !platformCan("subscriptions:view");
    document.querySelector('[data-view="balances"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="statement"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="inbox"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="meetings"]').hidden =
      state.kind !== "member" && (isPlatform() || !state.session?.permissionIds?.includes("governance:view"));
    document.querySelector('[data-view="support"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="profile"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="sessions"]').hidden = false;
    document.querySelector('[data-view="guarantees"]').hidden = state.kind !== "member";
    document.querySelector('[data-view="loans"]').hidden = isPlatform()
      || (isStaff && !state.session?.permissionIds?.includes("loans:view"));
    document.querySelector('[data-view="payments"]').hidden = !isMember;
    document.querySelector('[data-view="loan-follow-up"]').hidden =
      state.kind !== "staff" || isPlatform() || !state.session?.permissionIds?.includes("loans:view");
    document.querySelector('[data-view="cash-closing"]').hidden =
      state.kind !== "staff" || isPlatform() || (!cashRole("treasurer") && !cashRole("chairperson"));
    document.querySelector('[data-view="collections"]').hidden =
      !isStaff || !cashRole("treasurer") || !state.session?.permissionIds?.includes("transactions:create");
    document.querySelector('[data-view="accounting"]').hidden =
      !isStaff || !state.session?.permissionIds?.includes("accounting:view");
    document.querySelector('[data-view="registers"]').hidden = !isStaff
      || !state.session?.permissionIds?.some((permission) => ["accounting:view", "transactions:view"].includes(permission));
    document.querySelector('[data-view="member-audit"]').hidden =
      !isStaff || !state.session?.permissionIds?.includes("transactions:view");
    document.querySelector('[data-view="bulk-withdrawals"]').hidden =
      state.kind !== "staff" || isPlatform() || !cashRole("treasurer")
      || !state.session?.permissionIds?.includes("transactions:create");
    const requestedView = new URLSearchParams(location.search).get("view");
    setView(state.setupRequired ? "chairperson-settings"
      : state.smsWalletRestriction === "MEMBER_APP_SUBSCRIPTION_REQUIRED" ? "subscriptions" : requestedView || state.currentView);
  }

  function identityDetails() {
    if (state.kind === "member") return {
      name: state.session?.member?.fullName || "Member",
      context: state.session?.tenant?.name || state.session?.member?.membershipNo || "Member portal"
    };
    return {
      name: state.session?.user?.fullName || "Tereka user",
      context: isPlatform() ? "Proprietor portal" : (state.session?.tenant?.name || "SACCO portal")
    };
  }

  function isPlatform() {
    return state.kind === "staff" && (state.session?.user?.tenantId === "tenant_platform" || state.session?.tenant?.id === "tenant_platform");
  }

  function staffWorkspaceLabel() {
    const role = ["secretary", "chairperson", "vice chairperson", "vice-chairperson", "treasurer"].find(cashRole)
      || state.session?.roleNames?.[0] || "staff";
    const normalized = role.trim().toLowerCase().replace(/^sacco[\s_-]+/, "").replaceAll("-", " ");
    return `${label(normalized || "staff")} workspace`;
  }

  function setView(view) {
    if (state.setupRequired && view !== "chairperson-settings" && state.currentView === "chairperson-settings") return;
    if (state.setupRequired) view = "chairperson-settings";
    const navigation = document.querySelectorAll("[data-view]");
    state.currentView = [...navigation].some((item) => item.dataset.view === view && !item.hidden) ? view : "overview";
    navigation.forEach((button) => {
      const selected = button.dataset.view === state.currentView;
      button.classList.toggle("active", selected);
      if (selected) button.setAttribute("aria-current", "page");
      else button.removeAttribute("aria-current");
    });
    revealSelectedPhoneMenuItem();
    render();
    byId("viewTitle").focus();
  }

  function revealSelectedPhoneMenuItem() {
    const menu = document.querySelector("#appView > .portal-nav");
    const selected = menu?.querySelector('[aria-current="page"]');
    if (!selected) return;
    const frame = menu.getBoundingClientRect();
    const item = selected.getBoundingClientRect();
    if (item.left < frame.left) menu.scrollLeft += item.left - frame.left - 8;
    else if (item.right > frame.right) menu.scrollLeft += item.right - frame.right + 8;
  }

  function render() {
    const titles = {
      overview: ["Account overview", `Welcome, ${escapeHtml(identityDetails().name.split(" ")[0])}`],
      members: ["Member register", "Members"],
      "staff-access": ["SACCO administration", "Staff access"],
      "member-dues": ["SACCO membership", "Member dues rates"],
      "chairperson-settings": ["Chairperson workspace", state.setupRequired ? "Set up your SACCO" : "SACCO settings"],
      branches: ["SACCO administration", "Branch management"],
      "support-queue": ["Member services", "Support queue"],
      "platform-relworx": ["Platform administration", "Relworx mobile money"],
      "platform-saccos": ["Platform administration", "SACCO directory"],
      "platform-security": ["Platform administration", "Security and audit"],
      "platform-payment-methods": ["Billing and payments", "Payment methods"],
      "platform-deposit-channels": ["Platform reports", "SACCO deposit channels"],
      balances: ["Member account", "Balances"],
      statement: ["Member account", "Statement"],
      inbox: ["Member account", "Inbox"],
      meetings: ["Governance", "Meetings"],
      support: ["Member account", "SACCO support"],
      profile: ["Member account", "Profile"],
      sessions: ["Account security", "Active sessions"],
      guarantees: ["Loan accounts", "Guarantor requests"],
      loans: ["Loan accounts", state.kind === "member" ? "My loans" : "Loans"],
      payments: ["Member account", "Mobile-money payments"],
      "loan-follow-up": ["Loan accounts", "Loan follow-up and receipts"],
      collections: ["Treasury", "Member collections"],
      accounting: ["Treasury", "Accounting"],
      registers: ["Treasury", "Cash book and transactions"],
      "member-audit": ["Treasury", "Member financial audit"],
      "cash-closing": ["Treasury", "Daily cash closing"],
      "bulk-withdrawals": ["Treasury", "Bulk withdrawals"],
      subscriptions: ["Subscription management", "Access plans and member capacity"],
      sms: ["Messaging wallet", "Purchase SMS credits"]
    };
    byId("viewEyebrow").textContent = titles[state.currentView][0];
    byId("viewTitle").innerHTML = titles[state.currentView][1];
    const content = byId("workspaceContent");
    if (state.currentView === "platform-saccos") {
      renderAdminSacco(content);
      return;
    }
    if (state.currentView === "platform-security") {
      adminWorkspace.security(content);
      return;
    }
    if (state.currentView === "platform-payment-methods") {
      if (isPlatform() && platformCan("subscriptions:view")) adminWorkspace.paymentMethods(content);
      else content.innerHTML = empty("Your account has no access to this report.");
      return;
    }
    if (state.currentView === "platform-deposit-channels") {
      if (isPlatform() && platformCan("reports:view")) adminWorkspace.depositChannels(content);
      else content.innerHTML = empty("Your account has no access to this report.");
      return;
    }
    if (isPlatform() && ["overview", "subscriptions"].includes(state.currentView)) {
      if (!platformCan("subscriptions:view")) {
        content.innerHTML = '<div data-admin-membership></div><article class="content-card"><h2>SACCO directory</h2><div data-admin-directory></div></article>';
        if (!platformCan("tenants:view")) {
          content.innerHTML = empty("Your account has no access to the SACCO directory or subscription fleet.");
          return;
        }
        void adminWorkspace.membershipMetrics(content.querySelector("[data-admin-membership]"));
        adminWorkspace.directory(content.querySelector("[data-admin-directory]"), openAdminSacco);
        return;
      }
      renderSubscriptionFleet(content, state.currentView === "overview");
      return;
    }
    if (isPlatform() && state.currentView === "sms") {
      renderPlatformSms(content);
      return;
    }
    if (state.currentView === "members") {
      if (state.staffMemberSelection) void renderStaffMemberRecord();
      else void renderStaffMembers();
      return;
    }
    if (state.currentView === "staff-access") {
      void renderStaffAccess();
      return;
    }
    if (state.currentView === "sessions") {
      void renderSessions();
      return;
    }
    if (state.currentView === "member-dues") {
      void renderMemberDuesRates();
      return;
    }
    if (state.currentView === "chairperson-settings") {
      void renderChairpersonSettings();
      return;
    }
    if (state.currentView === "branches") {
      void renderBranchManagement();
      return;
    }
    if (state.currentView === "support-queue") {
      void renderStaffSupportQueue();
      return;
    }
    if (state.currentView === "platform-relworx") {
      content.innerHTML = '<article class="content-card" data-relworx-picker></article>';
      adminWorkspace.chooser(content.querySelector("[data-relworx-picker]"), renderRelworxSettings, state.adminRelworxSacco);
      return;
    }
    if (state.currentView === "guarantees") {
      void renderMemberGuarantees();
      return;
    }
    if (state.currentView === "profile") {
      void renderMemberProfile();
      return;
    }
    if (state.currentView === "support") {
      void renderMemberSupport();
      return;
    }
    if (state.currentView === "meetings") {
      void renderMeetings();
      return;
    }
    if (state.currentView === "cash-closing") {
      void renderCashClosing();
      return;
    }
    if (state.currentView === "collections") {
      void renderTreasurerCollections();
      return;
    }
    if (state.currentView === "accounting") {
      void renderTreasurerAccounting();
      return;
    }
    if (state.currentView === "registers") {
      void renderTreasurerRegister();
      return;
    }
    if (state.currentView === "member-audit") {
      void renderMemberAudit();
      return;
    }
    if (state.currentView === "payments") {
      void renderMemberPayments();
      return;
    }
    if (state.currentView === "bulk-withdrawals") {
      void renderBulkWithdrawals();
      return;
    }
    if (state.currentView === "loan-follow-up") {
      void renderLoanFollowUp();
      return;
    }
    if (state.currentView === "statement") {
      void renderMemberStatement();
      return;
    }
    if (state.currentView === "inbox") {
      void renderMemberInbox();
      return;
    }
    if (["balances", "loans"].includes(state.currentView)) {
      void renderOperations();
      return;
    }
    if (state.kind === "member" && state.currentView === "overview") {
      void renderMemberOverview(content);
      return;
    }
    if (state.kind === "staff" && state.currentView === "overview" && financialOfficialRole()) {
      void renderOfficialOverview(content);
      return;
    }
    content.innerHTML = state.kind === "member" ? renderMemberView() : renderStaffView();
    if (state.kind === "member" && state.currentView === "subscriptions") void loadOwnSaccoDues();
  }

  async function renderBranchManagement() {
    const request = ++operationsRequest;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "branches";
    const draw = async (message = "") => {
      content.innerHTML = `<article class="content-card"><div class="card-heading"><div><h2>SACCO branches</h2><p class="muted">Create branches and update their contact details or operating status.</p></div></div>
        <p class="message" role="status" ${message ? "" : "hidden"}>${escapeHtml(message)}</p>
        <form class="form-stack" id="branchCreateForm"><h3>Add branch</h3><div class="form-grid">
          <label><span>Branch code</span><input name="code" maxlength="30" required></label><label><span>Branch name</span><input name="name" maxlength="160" required></label>
          <label><span>Address</span><input name="address" maxlength="240"></label><label><span>Status</span><select name="status"><option value="active">Active</option><option value="inactive">Inactive</option></select></label></div>
          <button class="button primary" type="submit">Create branch</button><p class="message" role="status" hidden></p></form><div id="branchRows"><p class="loading">Loading branches…</p></div></article>`;
      const form = byId("branchCreateForm");
      form.addEventListener("submit", async (event) => {
        event.preventDefault();
        const button = form.querySelector("button[type=submit]");
        button.disabled = true;
        try {
          await api("/branches", { method: "POST", body: Object.fromEntries(new FormData(form)) });
          if (isCurrent()) await draw("Branch created.");
        } catch (error) { if (isCurrent()) showMessage(form.querySelector('[role="status"]'), error.message, "error"); }
        finally { button.disabled = false; }
      });
      try {
        const branches = await api("/branches");
        if (!isCurrent()) return;
        const rows = byId("branchRows");
        rows.innerHTML = branches.length ? branches.map((branch, index) => `<details class="meeting-card"><summary><strong>${escapeHtml(branch.name)}</strong> · ${escapeHtml(branch.code)} · ${escapeHtml(label(branch.status))}</summary>
          <form class="form-stack" data-branch-index="${index}"><div class="form-grid"><label><span>Code</span><input name="code" value="${escapeHtml(branch.code)}" maxlength="30" required></label>
          <label><span>Name</span><input name="name" value="${escapeHtml(branch.name)}" maxlength="160" required></label><label><span>Address</span><input name="address" value="${escapeHtml(branch.address || "")}" maxlength="240"></label>
          <label><span>Status</span><select name="status"><option value="active"${branch.status === "active" ? " selected" : ""}>Active</option><option value="inactive"${branch.status === "inactive" ? " selected" : ""}>Inactive</option></select></label></div>
          <button class="button ghost" type="submit">Save branch</button><p class="message" role="status" hidden></p></form></details>`).join("") : empty("No branches have been created yet.");
        rows.querySelectorAll("form[data-branch-index]").forEach((edit) => edit.addEventListener("submit", async (event) => {
          event.preventDefault();
          const branch = branches[Number(edit.dataset.branchIndex)];
          const button = edit.querySelector("button"); button.disabled = true;
          try { await api(`/branches/${encodeURIComponent(branch.id)}`, { method: "PATCH", body: Object.fromEntries(new FormData(edit)) }); if (isCurrent()) await draw("Branch updated."); }
          catch (error) { if (isCurrent()) showMessage(edit.querySelector('[role="status"]'), error.message, "error"); }
          finally { button.disabled = false; }
        }));
      } catch (error) { if (isCurrent()) byId("branchRows").innerHTML = empty(error.message); }
    };
    await draw();
  }

  async function renderStaffSupportQueue(page = 0, status = "") {
    const request = ++operationsRequest;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "support-queue";
    content.innerHTML = `<article class="content-card"><div class="card-heading"><div><h2>Member support</h2><p class="muted">Review member requests, reply, and route cases to the right official.</p></div></div>
      <form class="admin-search" id="supportQueueFilters"><label><span>Status</span><select name="status"><option value="">All open and closed</option>${["open", "acknowledged", "in_progress", "referred_to_treasurer", "escalated_to_chairman", "awaiting_member_response", "resolved", "closed", "reopened"].map((value) => `<option value="${value}"${value === status ? " selected" : ""}>${escapeHtml(label(value))}</option>`).join("")}</select></label><button class="button ghost" type="submit">Apply</button></form>
      <div id="supportQueueRows" aria-live="polite"><p class="loading">Loading cases…</p></div></article>`;
    byId("supportQueueFilters").addEventListener("submit", (event) => { event.preventDefault(); void renderStaffSupportQueue(0, new FormData(event.currentTarget).get("status")); });
    try {
      const result = await api(`/complaints?page=${page}&size=20${status ? `&status=${encodeURIComponent(status)}` : ""}`, { keepEnvelope: true });
      if (!isCurrent()) return;
      const rows = byId("supportQueueRows");
      rows.innerHTML = result.data?.length ? `<div class="table-wrap"><table><thead><tr>${isPlatform() ? "<th>SACCO</th>" : ""}<th>Member</th><th>Case</th><th>Priority</th><th>Status</th><th>Opened</th><th></th></tr></thead><tbody>${result.data.map((item, index) => { const member = item.messages?.find((message) => message.senderType === "member")?.senderName || item.memberId || "Staff-submitted"; return `<tr>${isPlatform() ? `<td>${escapeHtml(item.tenantId)}</td>` : ""}<td>${escapeHtml(member)}</td><td>${escapeHtml(item.subject)}</td><td>${escapeHtml(label(item.priority))}</td><td>${escapeHtml(label(item.status))}</td><td>${escapeHtml(date(item.createdAt))}</td><td><button class="button ghost compact" type="button" data-case="${index}">Open</button></td></tr>`; }).join("")}</tbody></table></div><nav class="fleet-pages" aria-label="Support queue pages"><span>Page ${(result.page?.number ?? page) + 1} of ${Math.max(1, result.page?.totalPages ?? 1)} · ${result.page?.totalElements ?? result.data.length} cases</span><button class="button ghost compact" type="button" data-page="prev" ${page <= 0 ? "disabled" : ""}>Previous</button><button class="button ghost compact" type="button" data-page="next" ${page + 1 >= (result.page?.totalPages ?? 1) ? "disabled" : ""}>Next</button></nav><div id="supportCaseDetail"></div>` : empty("No cases match this status.");
      rows.querySelector('[data-page="prev"]')?.addEventListener("click", () => void renderStaffSupportQueue(page - 1, status));
      rows.querySelector('[data-page="next"]')?.addEventListener("click", () => void renderStaffSupportQueue(page + 1, status));
      rows.querySelectorAll("[data-case]").forEach((button) => button.addEventListener("click", () => {
        const item = result.data[Number(button.dataset.case)];
        const detail = rows.querySelector("#supportCaseDetail");
        const canManage = state.session?.permissionIds?.includes("complaints:manage");
        const canRoute = state.session?.permissionIds?.includes("complaints:route");
        detail.innerHTML = `<section class="content-card"><h3>${escapeHtml(item.subject)}</h3><p>${escapeHtml(item.description || "")}</p><p class="muted">${escapeHtml(item.category)} · ${escapeHtml(item.channel)} · ${escapeHtml(item.priority)}</p><div class="meeting-card">${(item.messages || []).map((message) => `<p><strong>${escapeHtml(message.senderName || message.senderRole || message.senderType)}</strong> · ${escapeHtml(message.visibility)}<br>${escapeHtml(message.message)}</p>`).join("") || "<p>No replies yet.</p>"}</div>
          ${canManage ? `<form class="form-stack" data-case-action><label><span>Action</span><select name="action"><option value="reply_member">Reply to member</option><option value="internal_note">Add internal note</option>${canRoute ? '<option value="refer_treasurer">Refer to Treasurer</option><option value="escalate_chairman">Escalate to Chairperson</option><option value="resolve">Resolve</option><option value="close">Close</option>' : ""}</select></label><label><span>Reply or note</span><textarea name="message" maxlength="2000" rows="4"></textarea></label><button class="button primary" type="submit">Submit update</button><p class="message" role="status" hidden></p></form>` : '<p class="muted">This account can view cases but cannot post updates.</p>'}</section>`;
        detail.querySelector("form")?.addEventListener("submit", async (event) => {
          event.preventDefault(); const form = event.currentTarget; const submit = form.querySelector("button"); submit.disabled = true;
          try { const body = Object.fromEntries(new FormData(form)); await api(`/complaints/${encodeURIComponent(item.id)}/workflow`, { method: "POST", body }); if (isCurrent()) await renderStaffSupportQueue(page, status); }
          catch (error) { if (isCurrent()) showMessage(form.querySelector('[role="status"]'), error.message, "error"); }
          finally { submit.disabled = false; }
        });
      }));
    } catch (error) { if (isCurrent()) byId("supportQueueRows").innerHTML = empty(error.message); }
  }

  let operationsRequest = 0;
  async function renderChairpersonSettings() {
    const request = ++operationsRequest;
    const session = state.session;
    const current = () => request === operationsRequest && state.currentView === "chairperson-settings" && state.session === session;
    const tenantId = session.tenant?.id || session.user?.tenantId;
    const content = byId("workspaceContent");
    if (!tenantId) {
      content.innerHTML = empty("This session has no SACCO settings.");
      return;
    }
    const tenant = `/tenants/${encodeURIComponent(tenantId)}`;
    const feesPath = "/financial-transactions/withdrawals/fees";
    const chargePath = "/loans/default-charge";
    const profilePath = `${tenant}/profile`;
    const titles = ["Withdrawal fees", "Withdrawal window", "Loan and administration charges", "Fund sources", "Fund products", "Loan products", "Confirm setup", "Share price", "Annual deposit split"];
    const step = state.setupRequired ? SETUP_TABS[state.setupStep] : null;
    const advance = () => { state.setupStep += 1; void renderChairpersonSettings(); };

    if (step === null) {
      const tabs = SETTINGS_TABS;
      content.innerHTML = `<div class="settings-tabs" role="tablist" aria-label="SACCO settings">
        ${tabs.map((index) => `<button type="button" class="settings-tab" role="tab" id="chairTab${index}" aria-controls="chairPanel${index}" data-setting="${index}">
          ${titles[index]} <span class="setting-status" data-setting-status>${index === 4 || index === 5 ? "Optional" : ""}</span></button>`).join("")}
        </div><p class="message error" id="chairStatusError" role="status" hidden></p>
        ${tabs.map((index) => `<article class="content-card" id="chairPanel${index}" role="tabpanel" aria-labelledby="chairTab${index}" tabindex="0" hidden>
          <h2>${titles[index]}</h2><div id="chairSetting${index}"><p class="loading">Loading…</p></div></article>`).join("")}`;
      const buttons = [...content.querySelectorAll('[role="tab"]')];
      const select = (button, focus = false) => {
        state.chairSettingTab = Number(button.dataset.setting);
        for (const tab of buttons) {
          const active = tab === button;
          tab.setAttribute("aria-selected", String(active));
          tab.tabIndex = active ? 0 : -1;
          byId(tab.getAttribute("aria-controls")).hidden = !active;
        }
        button.scrollIntoView({ block: "nearest", inline: "nearest" });
        if (focus) button.focus();
      };
      for (const button of buttons) {
        button.addEventListener("click", () => select(button));
        button.addEventListener("keydown", (event) => {
          const position = buttons.indexOf(button);
          const next = {
            ArrowRight: (position + 1) % buttons.length,
            ArrowLeft: (position + buttons.length - 1) % buttons.length,
            Home: 0,
            End: buttons.length - 1
          }[event.key];
          if (next == null) return;
          event.preventDefault();
          select(buttons[next], true);
        });
      }
      select(byId(`chairTab${state.chairSettingTab}`));
    } else {
      content.innerHTML = `<p class="muted">Step ${state.setupStep + 1} of ${SETUP_TABS.length}. Save each step to continue.</p>
        <article class="content-card"><h2 tabindex="-1">${titles[step]}</h2><div id="chairSetting${step}"><p class="loading">Loading…</p></div></article>` +
        (state.setupStep > 0 ? '<div class="action-row"><button type="button" class="button ghost" id="setupBack">Back</button></div>' : "");
    }
    byId("setupBack")?.addEventListener("click", () => {
      state.setupStep -= 1;
      void renderChairpersonSettings();
    });
    if (state.setupRequired && state.setupStep > 0) content.querySelector("h2").focus();
    if (step === 6) {
      const panel = byId("chairSetting6");
      panel.innerHTML = '<form class="form-stack"><p>Your default Savings, Shares, Welfare and General Loan products are ready. Confirm the withdrawal rules and loan charge to open your workspace. You can add optional products later in Settings.</p><p class="message" role="status" hidden></p><button class="button primary" type="submit">Finish setup</button></form>';
      bindSettingsForm(panel, current, () => api("/financial-products/confirm-setup", { method: "POST" }), () => {
        state.setupRequired = false;
        state.setupStep = 0;
        setView("overview");
      });
      return;
    }
    const moneyField = (name, title, value) => `<label><span>${title}</span><input name="${name}" type="number"
      min="0" step="0.01" inputmode="decimal" required value="${escapeHtml(value ?? "")}"></label>`;
    const feedback = '<p class="message" role="status" hidden></p>';
    const save = (title) => `<button class="button primary" type="submit">${title}</button>`;
    let statusRequest = 0;
    const refreshStatus = async () => {
      if (step !== null) return;
      const revision = ++statusRequest;
      try {
        const status = await api("/financial-products/confirm-setup");
        if (!current() || revision !== statusRequest) return;
        showMessage(byId("chairStatusError"), "");
        for (const [position, key] of SETUP_STEPS.slice(0, -1).entries()) {
          const badge = byId(`chairTab${SETUP_TABS[position]}`).querySelector("[data-setting-status]");
          const missing = status.missingSteps.includes(key);
          badge.textContent = missing ? "Review needed" : "Set";
          badge.classList.toggle("needs-review", missing);
        }
      } catch (error) {
        if (current() && revision === statusRequest) {
          showMessage(byId("chairStatusError"), `Could not check which settings are complete. ${error.message}`, "error");
        }
      }
    };
    const bind = (panel, submit, success) => bindSettingsForm(panel, current, submit, (result, form, message) => {
      success(result, form, message);
      if (state.setupRequired) advance();
      else void refreshStatus();
    });
    const load = async (index, path, render) => {
      const panel = byId(`chairSetting${index}`);
      if (!panel) return;
      try {
        const data = await api(path);
        if (current()) render(panel, data);
      } catch (error) {
        if (current()) panel.innerHTML = empty(error.message);
      }
    };
    await Promise.all([
      refreshStatus(),
      load(8, `/financial-transactions/annual-deposit-policy/${kampalaYear()}`, (panel, data) =>
        renderAnnualDepositPolicy(panel, data, current)),
      load(7, "/financial-transactions/share-price", (panel, price) => {
        const status = byId("chairTab7").querySelector("[data-setting-status]");
        const displayPriceStatus = (value) => {
          status.textContent = value.unitPrice == null ? "Not set" : "Set";
          status.classList.toggle("needs-review", value.unitPrice == null);
        };
        displayPriceStatus(price);
        panel.innerHTML = `<form class="form-stack">
          <p>Each member may buy one share per day, Kampala time. The price applies to new purchases.</p>
          <label><span>Single share value (UGX)</span><input name="unitPrice" type="number" min="0.01"
            step="0.01" inputmode="decimal" required value="${escapeHtml(price.unitPrice ?? "")}"></label>
          ${feedback}${save("Save share price")}</form>`;
        bindSettingsForm(panel, current, (form) => api("/financial-transactions/share-price", {
          method: "PUT", body: { unitPrice: form.elements.unitPrice.value },
        }), (result, _, message) => {
          displayPriceStatus(result);
          showMessage(message, "Share price saved.", "success");
        });
      }),
      load(3, "/fund-types", (panel, sources) => {
        panel.innerHTML = "<p>Savings, Shares and Welfare are the standard fund sources. Their default products and General Loan are already available; optional products can be added later in Settings.</p>" + sources.map((source) => `<div class="detail-row"><span>${escapeHtml(source.name)}</span><strong>${escapeHtml(source.code)}</strong></div>`).join("");
        if (state.setupRequired) {
          panel.insertAdjacentHTML("beforeend", `<form class="form-stack">${feedback}${save("Continue")}</form>`);
          bindSettingsForm(panel, current, () => api("/financial-products/confirm-setup/fund-sources", { method: "POST" }), advance);
        } else {
          panel.insertAdjacentHTML("beforeend", `<form class="form-stack">${feedback}${save("Confirm fund sources")}</form>`);
          bind(panel, () => api("/financial-products/confirm-setup/fund-sources", { method: "POST" }),
            (_, __, message) => showMessage(message, "Fund sources confirmed.", "success"));
        }
      }),
      load(4, "/financial-products", (panel, products) => renderSetupProducts(panel, products, false, current, advance, refreshStatus)),
      load(5, "/financial-products", (panel, products) => renderSetupProducts(panel, products, true, current, advance, refreshStatus)),
      load(0, feesPath, (panel, fees) => {
        const initial = fees.length > 1 ? "ranges" : fees.length ? "fixed" : "none";
        panel.innerHTML = `<form class="form-stack">
          <label><span>Fee method</span><select name="mode" aria-label="Fee method">
            <option value="none">No fee</option><option value="fixed">Fixed fee</option><option value="ranges">Fee by payout range</option>
          </select></label>
          <div id="chairFixedFee">${moneyField("fixedFee", "Fixed fee (UGX)", fees[0]?.fee ?? 0)}</div>
          <div id="chairFeeRanges"><p class="muted">Each range starts at its minimum payout and ends before the next minimum. The last range has no upper limit.</p>
            <div id="chairFeeRows" class="form-stack"></div><button class="button ghost" id="addChairFeeRange" type="button">Add range</button></div>
          ${feedback}${save("Save withdrawal fees")}</form>`;
        const form = panel.querySelector("form");
        const mode = form.elements.mode;
        const rows = byId("chairFeeRows");
        const add = byId("addChairFeeRange");
        const updateRows = () => {
          [...rows.children].forEach((row, index) => {
            const minimum = row.querySelector('input[name="minimum"]');
            if (index === 0) minimum.value = 0;
            minimum.readOnly = index === 0;
            row.querySelector("button").disabled = index === 0;
          });
          add.disabled = rows.children.length >= 50;
        };
        const addRow = (fee = {}) => {
          const row = document.createElement("div");
          row.className = "form-stack";
          row.innerHTML = `${moneyField("minimum", "Minimum payout (UGX)", fee.minimumPayout)}
            ${moneyField("rangeFee", "Range fee (UGX)", fee.fee)}
            <button type="button" class="button ghost">Remove range</button>`;
          row.querySelector("button").addEventListener("click", () => { row.remove(); updateRows(); });
          rows.append(row);
          updateRows();
        };
        for (const fee of fees.length ? fees : [{ minimumPayout: 0, fee: 0 }]) addRow(fee);
        const toggleMode = () => {
          byId("chairFixedFee").hidden = form.elements.fixedFee.disabled = mode.value !== "fixed";
          byId("chairFeeRanges").hidden = mode.value !== "ranges";
          rows.querySelectorAll("input").forEach((input) => { input.disabled = mode.value !== "ranges"; });
        };
        mode.value = initial;
        toggleMode();
        mode.addEventListener("change", toggleMode);
        add.addEventListener("click", () => { addRow(); toggleMode(); });
        bind(panel, (form) => {
          const fields = form.elements;
          let tiers = [];
          if (fields.mode.value === "fixed") tiers = [{ minimumPayout: 0, upperLimit: null, fee: fields.fixedFee.value }];
          if (fields.mode.value === "ranges") {
            const ranges = [...rows.children].map((row) => ({
              minimumPayout: row.querySelector('input[name="minimum"]').value,
              fee: row.querySelector('input[name="rangeFee"]').value,
            }));
            if (ranges.some((row, index) => index > 0 && number(row.minimumPayout) <= number(ranges[index - 1].minimumPayout))) {
              throw new Error("Enter minimum payouts in increasing order.");
            }
            tiers = ranges.map((row, index) => ({ ...row, upperLimit: ranges[index + 1]?.minimumPayout ?? null }));
          }
          return api(feesPath, { method: "PUT", body: { tiers } });
        }, (_, __, message) => showMessage(message, "Withdrawal fees saved.", "success"));
      }),
      load(1, profilePath, (panel, profile) => {
        const field = (name, label, max, fallback) => `<label><span>${label}</span><input type="number" required
          name="${name}" min="1" max="${max}" step="1" value="${escapeHtml(profile[name] ?? fallback)}"></label>`;
        panel.innerHTML = `<form class="form-stack">
          <label><span>Withdrawal schedule</span><select name="savingsCyclePeriod" aria-label="Withdrawal schedule">
            <option value="continuous">Available throughout the year</option><option value="annual">Annual withdrawal window</option>
          </select></label>
          <div class="form-stack" id="chairAnnualWindow">
            ${field("savingsCycleStartMonth", "Start month (1–12)", 12, 1)}
            ${field("savingsCycleStartDay", "Start day of month", 31, 1)}
            ${field("savingsWithdrawalWindowDays", "Window length in days", 366, 30)}
          </div>${feedback}${save("Save withdrawal window")}</form>`;
        const form = panel.querySelector("form");
        const schedule = form.elements.savingsCyclePeriod;
        const annual = byId("chairAnnualWindow");
        const toggle = () => {
          annual.hidden = schedule.value !== "annual";
          annual.querySelectorAll("input").forEach((input) => { input.disabled = annual.hidden; });
        };
        schedule.value = profile.savingsCyclePeriod === "annual" ? "annual" : "continuous";
        toggle();
        schedule.addEventListener("change", toggle);
        bind(panel, (form) => {
          const data = new FormData(form);
          const body = { savingsCyclePeriod: data.get("savingsCyclePeriod") };
          if (body.savingsCyclePeriod === "annual") {
            for (const key of ["savingsCycleStartMonth", "savingsCycleStartDay", "savingsWithdrawalWindowDays"]) body[key] = Number(data.get(key));
          }
          return api(profilePath, { method: "PATCH", body });
        }, (_, __, message) => showMessage(message, "Withdrawal window saved.", "success"));
      }),
      load(2, chargePath, (panel, charge) => {
        panel.innerHTML = `<form class="form-stack">${moneyField("amount", "Default loan charge (UGX)", charge.amount)}
          <p class="muted">Applies to new loans that use the default charge.</p>${feedback}${save("Save loan charge")}</form>`;
        bind(panel, (form) => api(chargePath, { method: "PUT", body: { amount: form.elements.amount.value } }),
          (saved, form, message) => {
            form.elements.amount.value = saved.amount;
            showMessage(message, "Default loan charge saved.", "success");
          });
      }),

    ]);
  }

  function kampalaYear() {
    return Number(new Intl.DateTimeFormat("en-UG", { year: "numeric", timeZone: "Africa/Kampala" }).format(new Date()));
  }

  function renderAnnualDepositPolicy(panel, data, current) {
    const endpoint = "/financial-transactions/annual-deposit-policy";
    const { year, policy, products } = data;
    const badge = byId("chairTab8")?.querySelector("[data-setting-status]");
    if (badge && year === kampalaYear()) {
      badge.textContent = policy ? "Set" : "Not set";
      badge.classList.toggle("needs-review", !policy);
    }
    const options = (choices, selected) => '<option value="">Select a product</option>' + choices.map((product) =>
      `<option value="${escapeHtml(product.purpose)}"${product.purpose === selected ? " selected" : ""}>${escapeHtml(product.name)} · ${escapeHtml(label(product.category))}</option>`).join("");
    const shareProducts = products.filter((product) => product.category === "shares");
    const remainderProducts = products.filter((product) => ["savings", "welfare"].includes(product.category));
    const row = (data = {}) => `<div class="annual-allocation-row">
      <label><span>Fund product</span><select name="purpose" required>${options(remainderProducts, data.purpose)}</select></label>
      <label><span>Percent of remainder</span><input name="percentage" type="number" min=".01" max="100" step=".01"
        inputmode="decimal" required value="${escapeHtml(data.percentage ?? "")}"></label>
      <button class="button ghost compact" type="button" data-remove-allocation>Remove</button></div>`;
    panel.innerHTML = `<form id="annualDepositYear" class="admin-search">
      <label><span>Policy year</span><input name="year" type="number" min="${kampalaYear()}" max="9998" step="1" required value="${year}"></label>
      <button class="button ghost" type="submit">Open year</button></form>
      ${!shareProducts.length || !remainderProducts.length
        ? '<p class="muted">Set up an active Shares product and at least one Savings or Welfare product first.</p>'
        : `<form id="annualDepositForm" class="form-stack">
          <label><span>Share rule</span><select name="shareRequired">
            <option value="true"${policy?.shareRequired !== false ? " selected" : ""}>Include shares automatically</option>
            <option value="false"${policy?.shareRequired === false ? " selected" : ""}>Include shares only when selected</option>
          </select></label>
          <label><span>Share product</span><select name="sharePurpose" required>${options(shareProducts, policy?.sharePurpose)}</select></label>
          <label class="check"><input name="prepay" type="checkbox"${policy?.prepaid ? " checked" : ""}> Allow deposits to prepay future share dates</label>
          <div class="form-stack" data-prepaid-fields${policy?.prepaid ? "" : " hidden"}>
            <label><span>Share price (UGX)</span><input name="prepaidPrice" type="number" min=".01" step=".01" value="${escapeHtml(policy?.prepaid?.price ?? "")}"></label>
            <label><span>Savings product when shares are not selected</span><select name="overflowPurpose">${options(remainderProducts.filter((product) => product.category === "savings"), policy?.prepaid?.overflowPurpose)}</select></label>
            <p class="muted">The price must match the SACCO single share price. A share deposit must be an exact multiple of that price. One share settles per member per day, starting on the next available date and continuing across year-end until fully scheduled.</p>
          </div>
          <div class="form-stack" data-legacy-allocation>
            <p class="muted">The percentages divide the remainder and must total 100%.</p>
            <div id="annualAllocationRows" class="form-stack">${(policy?.lines ?? [{ percentage: 100 }]).map(row).join("")}</div>
            <button class="button ghost compact" type="button" id="addAnnualAllocation">Add product</button>
          </div>
          <p class="message" role="status" hidden></p><button class="button primary" type="submit">Save annual deposit split</button>
        </form>`}`;
    const yearForm = byId("annualDepositYear");
    yearForm.addEventListener("submit", async (event) => {
      event.preventDefault();
      const submit = event.submitter;
      submit.disabled = true;
      try {
        const next = await api(`${endpoint}/${encodeURIComponent(yearForm.elements.year.value)}`);
        if (current() && yearForm.isConnected) renderAnnualDepositPolicy(panel, next, current);
      } catch (error) {
        if (current() && yearForm.isConnected) {
          const message = document.createElement("p");
          message.className = "message error";
          message.textContent = error.message;
          yearForm.after(message);
        }
      } finally {
        submit.disabled = false;
      }
    });
    const rows = byId("annualAllocationRows");
    if (!rows) return;
    const policyForm = byId("annualDepositForm");
    const prepaidFields = policyForm.querySelector("[data-prepaid-fields]");
    const legacyFields = policyForm.querySelector("[data-legacy-allocation]");
    const updatePrepaidFields = () => {
      prepaidFields.hidden = !policyForm.elements.prepay.checked;
      legacyFields.hidden = !prepaidFields.hidden;
      prepaidFields.querySelectorAll("input, select").forEach((field) => {
        field.disabled = prepaidFields.hidden;
        field.required = !prepaidFields.hidden;
      });
      legacyFields.querySelectorAll("input, select, button").forEach((field) => {
        field.disabled = legacyFields.hidden;
      });
    };
    policyForm.elements.prepay.addEventListener("change", updatePrepaidFields);
    updatePrepaidFields();
    rows.addEventListener("click", (event) => {
      const remove = event.target.closest("[data-remove-allocation]");
      if (remove && rows.children.length > 1) remove.closest(".annual-allocation-row").remove();
    });
    byId("addAnnualAllocation").addEventListener("click", () => {
      if (rows.children.length < 20) rows.insertAdjacentHTML("beforeend", row());
    });
    bindSettingsForm(byId("annualDepositForm"), current, (form) => api(`${endpoint}/${year}`, {
      method: "PUT",
      body: {
        shareRequired: form.elements.shareRequired.value === "true",
        sharePurpose: form.elements.sharePurpose.value,
        prepaid: form.elements.prepay.checked ? {
          price: form.elements.prepaidPrice.value,
          dailyLimit: 1,
          overflowPurpose: form.elements.overflowPurpose.value,
        } : null,
        lines: form.elements.prepay.checked ? [{ purpose: form.elements.overflowPurpose.value, percentage: 100 }]
          : [...rows.children].map((line) => ({
          purpose: line.querySelector("select").value, percentage: line.querySelector("input").value,
        })),
      },
    }), (_, __, message) => {
      if (badge && year === kampalaYear()) {
        badge.textContent = "Set";
        badge.classList.remove("needs-review");
      }
      showMessage(message, "Annual deposit split saved.", "success");
    });
  }

  function bindSettingsForm(panel, current, submit, success) {
    const form = panel.matches("form") ? panel : panel.querySelector("form");
    const message = form.querySelector('[role="status"]');
    let busy = false;
    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const buttons = [...form.querySelectorAll('button[type="submit"]')];
      if (busy) return;
      busy = true;
      const enabled = buttons.filter((button) => !button.disabled);
      enabled.forEach((button) => { button.disabled = true; });
      showMessage(message, "");
      try {
        const result = await submit(form, event.submitter);
        enabled.forEach((button) => { button.disabled = false; });
        if (current() && form.isConnected) success(result, form, message);
      } catch (error) {
        enabled.forEach((button) => { button.disabled = false; });
        if (current() && form.isConnected) showMessage(message, error.message, "error");
      } finally {
        busy = false;
      }
    });
  }


  function openAdminSacco(sacco, section = "profile") {
    state.adminSacco = sacco;
    state.adminSaccoSection = section;
    setView("platform-saccos");
  }

  function renderAdminSacco(content) {
    if (!state.adminSacco) {
      content.innerHTML = '<div data-admin-membership></div><article class="content-card"><h2>All SACCOs</h2><div data-admin-directory></div></article>';
      void adminWorkspace.membershipMetrics(content.querySelector("[data-admin-membership]"));
      adminWorkspace.directory(content.querySelector("[data-admin-directory]"), openAdminSacco);
      return;
    }
    adminWorkspace.saccoWorkspace(content, state.adminSacco, state.adminSaccoSection, {
      onBack: () => { state.adminSacco = null; render(); },
      onSection: (section) => { state.adminSaccoSection = section; },
      onRelworx: (sacco) => {
        state.adminRelworxSacco = sacco;
        setView("platform-relworx");
      }
    });
  }

  function renderPlatformSms(content) {
    content.innerHTML = `<div data-admin-inventory></div>${platformCan("tenants:view")
      ? '<article class="content-card admin-section-grid"><h2>SACCO and member SMS wallets</h2><div data-admin-sms-picker></div></article>'
      : ""}`;
    adminWorkspace.inventory(content.querySelector("[data-admin-inventory]"));
    const picker = content.querySelector("[data-admin-sms-picker]");
    if (picker) adminWorkspace.chooser(picker, adminWorkspace.sms);
  }

  async function renderRelworxSettings(panel, sacco) {
    state.adminRelworxSacco = sacco;
    const current = () => panel.isConnected;
    const relworxPath = `/tenants/${encodeURIComponent(sacco.id)}/relworx`;
    const feedback = '<p class="message" role="status" hidden></p>';
    const save = (title) => `<button class="button primary" type="submit">${title}</button>`;
    panel.innerHTML = '<p class="loading">Loading…</p>';
    try {
      const settings = await api(relworxPath);
      if (current()) renderSettings(settings);
    } catch (error) {
      if (current()) panel.innerHTML = empty(error.message);
    }

    function renderSettings(settings) {
      function showSettings(value) {
        settings = value;
        panel.querySelector("[data-relworx-status]").textContent = [
          value.apiVerified ? "Wallet verified" : "Wallet verification pending",
          value.webhookVerified ? "Webhook verified" : "Webhook verification pending",
          value.enabled ? "Collections active" : "Collections inactive",
        ].join(" · ");
        panel.querySelector('button[name="activation"]').textContent = value.enabled ? "Disable collections" : "Enable collections";
        panel.querySelector('button[name="activation"]').disabled = !value.enabled && !(value.apiVerified && value.webhookVerified);
        panel.querySelector("[data-relworx-keys]").textContent =
          `API key ${value.apiKeyStored ? "saved" : "missing"} · Webhook key ${value.webhookKeyStored ? "saved" : "missing"}`;
        panel.querySelector('input[name="accountNumber"]').value = value.accountNumber || "";
        panel.querySelector('input[name="webhookUrl"]').value = value.webhookUrl || "";
        panel.querySelectorAll('input[type="password"]').forEach((input) => { input.value = ""; });
      }
      panel.innerHTML = `<form class="form-stack" autocomplete="off">
        <p data-relworx-status></p><p class="muted" data-relworx-keys></p>
        <label><span>Business account number</span><input name="accountNumber" required minlength="5" maxlength="64" pattern="[A-Za-z0-9_\\-]{5,64}"></label>
        <label><span>API key</span><input type="password" name="apiKey" autocomplete="new-password" maxlength="1024"></label>
        <label><span>Webhook authentication key</span><input type="password" name="webhookAuthenticationKey" autocomplete="new-password" maxlength="1024"></label>
        <label><span>Webhook URL</span><input name="webhookUrl" type="url" readonly></label>
        <p class="muted">Leave saved keys blank to keep them. Changing credentials resets verification and pauses collections until a platform administrator reactivates them.</p>
        ${feedback}<div class="action-row">${save("Save Relworx settings")}
        <button class="button ghost" type="submit" name="verify" formnovalidate>Verify wallet</button><button class="button ghost" type="submit" name="activation" formnovalidate></button></div></form>`;
      showSettings(settings);
      bindSettingsForm(panel, current, async (form, button) => {
        const fields = form.elements;
        const accountNumber = fields.accountNumber.value.trim();
        const apiKey = fields.apiKey.value.trim();
        const webhookAuthenticationKey = fields.webhookAuthenticationKey.value.trim();
        if (["verify", "activation"].includes(button?.name)) {
          if (accountNumber !== settings.accountNumber || apiKey || webhookAuthenticationKey) {
            throw new Error("Save the credentials before verifying the wallet.");
          }
          if (button?.name === "activation") {
            const enabled = !settings.enabled;
            return { settings: await api(relworxPath + "/activation", { method: "PUT", body: { enabled } }), message: enabled ? "Collections enabled." : "Collections disabled." };
          }
          return { settings: await api(`${relworxPath}/verify`, { method: "POST" }), message: "Relworx wallet verified." };
        }
        if (accountNumber !== settings.accountNumber && (!apiKey || !webhookAuthenticationKey)) {
          throw new Error("Enter both keys for a new business account number.");
        }
        const body = { accountNumber };
        if (apiKey) body.apiKey = apiKey;
        if (webhookAuthenticationKey) body.webhookAuthenticationKey = webhookAuthenticationKey;
        return { settings: await api(relworxPath, { method: "PUT", body }), message: "Relworx settings saved." };
      }, (result, _, message) => {
        showSettings(result.settings);
        showMessage(message, result.message, "success");
      });
    }
  }

  function addSetupContinue(panel, advance) {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "button primary";
    button.textContent = "Continue";
    button.addEventListener("click", advance);
    panel.append(button);
  }

  function renderSetupProducts(panel, products, loan, current, advance, refreshStatus) {
    const records = products.filter((product) => (product.productType.toLowerCase() === "loan") === loan);
    const fields = loan
      ? '<label><span>Interest rate (%)</span><input name="interestRate" type="number" min="0" step="0.01" required></label>'
      : '<label><span>Fund source</span><select name="productType"><option value="savings">Savings</option><option value="shares">Shares</option><option value="welfare">Welfare</option></select></label><label><span>Expected contribution amount (UGX)</span><input name="contributionAmount" type="number" min="0" step="0.01" required></label><label><span>Minimum balance (UGX)</span><input name="minimumBalance" type="number" min="0" step="0.01" required></label><p class="muted">The expected contribution is the normal payment for this product, not a maximum; members may contribute more. The minimum balance records the amount the SACCO intends members to retain in this product.</p>';
    panel.innerHTML = `<div class="detail-list" data-products></div><form class="form-stack">
      ${fields}<label><span>Product name</span><input name="name" required></label>
      <label><span>Product code</span><input name="code" required></label>
      <p class="message" role="status" hidden></p>
      <div class="action-row"><button class="button ghost" type="submit">Add ${loan ? "loan" : "fund"} product</button></div>
    </form>`;
    const draw = () => {
      panel.querySelector("[data-products]").innerHTML = records.map((row) => `<div class="detail-row"><span>${escapeHtml(row.name)} <small>${escapeHtml(row.code)}</small></span><strong>${escapeHtml(loan ? (row.interestRate ?? 0) + "%" : label(row.productType))} · ${escapeHtml(label(row.status))}</strong></div>`).join("");
      panel.querySelector("[data-continue]")?.remove();
      if (state.setupRequired && records.some((row) => row.status.toLowerCase() === "active")) {
        addSetupContinue(panel, advance);
        panel.lastElementChild.dataset.continue = "";
      }
    };
    draw();
    bindSettingsForm(panel, current, (form) => api("/financial-products", {
      method: "POST",
      body: { contributionAmount: 0, minimumBalance: 0, ...(loan ? { productType: "loan" } : {}), ...Object.fromEntries(new FormData(form)) }
    }), (created, form, message) => {
      records.push(created);
      form.reset();
      draw();
      showMessage(message, "Product added.", "success");
      void refreshStatus();
    });
  }

  async function renderMemberDuesRates(message = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const canEdit = cashRole("chairperson");
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "member-dues" && state.session === session;
    const endpoint = "/member-dues-policy";
    content.innerHTML = '<p class="loading">Loading dues rates…</p>';
    try {
      const rates = await api(endpoint);
      if (!isCurrent()) return;
      content.innerHTML = `<article class="content-card"><div class="card-heading"><h2>Rates by year</h2>
        ${canEdit ? '<button id="addDuesRate" class="button primary" type="button">Set yearly rates</button>' : ""}</div>
        <div id="duesRateFeedback" class="message" role="status" hidden></div>
        <p class="muted">These rates are for membership in this SACCO. Tereka access billing is managed under Subscriptions.</p>
        ${rates.length ? rates.map((rate, index) => `<div class="detail-list">
          <div class="detail-row"><strong>${escapeHtml(rate.year)}</strong><strong>${rate.frequency === "once" ? "One-time" : "Annual"}</strong></div>
          <div class="detail-row"><span>New member</span><strong>${money.format(number(rate.newMemberAmount))}</strong></div>
          <div class="detail-row"><span>Continuing member</span><strong>${money.format(number(rate.continuingMemberAmount))}</strong></div>
          ${canEdit ? `<button class="button ghost" type="button" data-edit-dues-rate="${index}">Edit ${escapeHtml(rate.year)} rates</button>` : ""}
        </div>`).join("") : empty("No member dues rates have been set.")}</article>`;
      if (message) showMessage(byId("duesRateFeedback"), message, "success");
      if (cashRole("secretary")) {
        content.insertAdjacentHTML("beforeend", `<article class="content-card"><h2>Yearly dues overview</h2>
          <form id="duesOverviewFilters" class="action-row">
          <label><span>Billing year</span><input name="year" type="number" min="2000" max="9999" required value="${saccoDuesYear()}"></label>
          <label><span>Dues status</span><select name="status" aria-label="Dues status"><option value="">All</option>
          <option value="paid">Paid</option><option value="pending">Pending</option><option value="none">No record</option></select></label>
          <button class="button ghost" type="submit">Apply dues filters</button></form><div id="duesOverviewRows" aria-live="polite"></div></article>`);
        const form = byId("duesOverviewFilters");
        let latest = 0;
        const load = async () => {
          const sequence = ++latest;
          const panel = byId("duesOverviewRows");
          const { year, status } = Object.fromEntries(new FormData(form));
          panel.textContent = "Loading dues overview…";
          try {
            const rows = await api(`/member-dues-overview?year=${encodeURIComponent(year)}`);
            if (!isCurrent() || sequence !== latest) return;
            panel.innerHTML = rows.filter((row) => !status || (row.status || "none") === status).map((row) =>
              `<div class="detail-row"><span>${escapeHtml(row.fullName)} · ${escapeHtml(row.membershipNo)}</span>
              <strong>${row.status ? escapeHtml(label(row.status)) : "No record"}${row.amount == null ? "" : ` · ${money.format(number(row.amount))}`}</strong></div>`).join("")
              || empty("No members match these filters.");
          } catch (error) {
            if (isCurrent() && sequence === latest) panel.innerHTML = empty(error.message);
          }
        };
        form.addEventListener("submit", (event) => { event.preventDefault(); void load(); });
        void load();
      }
      function editRate(rate) {
        const year = rate?.year ?? new Intl.DateTimeFormat("en-UG", { year: "numeric", timeZone: "Africa/Kampala" }).format();
        showAccountDialog("Set yearly dues rates", `
          <label><span>Year</span><input name="year" type="number" required min="2000" max="9999" value="${escapeHtml(year)}"${rate ? " readonly" : ""}></label>
          <label><span>Payment frequency</span><select name="frequency"><option value="annual">Annual</option><option value="once"${rate?.frequency === "once" ? " selected" : ""}>One-time</option></select></label>
          <label><span>New member fee (UGX)</span><input name="newMemberAmount" type="number" required min="0" step="0.01" value="${escapeHtml(rate?.newMemberAmount)}"></label>
          <label><span>Continuing member fee (UGX)</span><input name="continuingMemberAmount" type="number" required min="0" step="0.01" value="${escapeHtml(rate?.continuingMemberAmount)}"></label>`,
        "Save dues rates", async (data, dialogCurrent) => {
          const { year, ...body } = Object.fromEntries(data);
          await api(`${endpoint}/${encodeURIComponent(year)}`, { method: "PUT", body });
          if (!dialogCurrent() || !isCurrent()) return;
          byId("accountDialog").close();
          await renderMemberDuesRates("Member dues rates saved.");
        });
      }
      byId("addDuesRate")?.addEventListener("click", () => editRate());
      content.querySelectorAll("[data-edit-dues-rate]").forEach((button) =>
        button.addEventListener("click", () => editRate(rates[Number(button.dataset.editDuesRate)])));
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderStaffAccess(successMessage = "") {
    const content = byId("workspaceContent");
    const current = () => state.currentView === "staff-access";
    const permissions = new Set(state.session?.permissionIds ?? []);
    const chairperson = cashRole("chairperson");
    const canCreate = chairperson && permissions.has("users:create");
    const canAssignRoles = canCreate && permissions.has("roles:view");
    const canManageRoles = chairperson && permissions.has("roles:view") && permissions.has("roles:create");
    content.innerHTML = '<div class="loading">Loading staff access…</div>';
    try {
      const [users, roles, permissionCatalog] = await Promise.all([
        api("/users"),
        permissions.has("roles:view") ? api("/roles") : Promise.resolve([]),
        canManageRoles ? api("/permissions") : Promise.resolve([]),
      ]);
      if (!current()) return;
      content.innerHTML = `<div class="content-grid">
        ${canCreate ? `<article class="content-card"><h2>Invite staff member</h2>
          <p class="muted">The invitation is limited to this SACCO. A temporary password will be sent by email.</p>
          <form id="createStaffUserForm" class="form-stack">
            <label><span>Full name</span><input name="fullName" maxlength="160" required></label>
            <label><span>Email address</span><input name="email" type="email" maxlength="254" required></label>
            <label><span>Telephone (optional)</span><input name="phone" type="tel" maxlength="32" inputmode="tel"></label>
            <p class="message" role="status" hidden></p>
            <button class="button primary" type="submit">Invite staff member</button>
          </form></article>` : ""}
        ${permissions.has("roles:view") ? `<article class="content-card wide"><h2>SACCO roles</h2>
          <p class="muted">Roles and permissions apply only within this SACCO.</p>
          ${roles.length ? `<ul class="admin-result-list">${roles.map((role, index) => `<li>
            <div class="admin-result-body"><strong>${escapeHtml(role.name)}</strong>
              <small>${integer.format(role.permissionIds?.length ?? 0)} permission(s)${role.protectedRole ? " · Protected role" : ""}</small></div>
            ${canManageRoles && !role.protectedRole ? `<button class="button ghost compact" type="button" data-edit-sacco-role="${index}">Edit role</button>` : ""}
          </li>`).join("")}</ul>` : empty("No SACCO roles found.")}
          ${canManageRoles ? `<details class="admin-official"><summary>Create custom role</summary><div id="saccoRoleCreator"></div></details>
            <div id="saccoRoleEditor"></div>` : ""}
        </article>` : ""}
        <article class="content-card${canCreate ? "" : " wide"}"><h2>Staff accounts</h2>
          <p class="muted">Only accounts belonging to this SACCO are shown.</p>
          <p id="staffAccessFeedback" class="message${successMessage ? " success" : ""}" role="status" ${successMessage ? "" : "hidden"}>${escapeHtml(successMessage)}</p>
          ${users.length ? `<ul class="admin-result-list">${users.map((user, index) => `<li>
            <div class="admin-result-body"><strong id="staff-account-${index}-name">${escapeHtml(user.fullName)}</strong>
              <small>${escapeHtml(user.email || user.phone || "No contact recorded")}</small>
              <small>${escapeHtml(label(user.status))} · ${integer.format(number(user.activeSessionCount))} active session(s) · MFA ${user.mfaEnabled ? "enabled" : "not enabled"}</small></div>
            ${canCreate ? `<div class="action-row">
              <button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-edit="${index}">Edit profile</button>
              ${user.id !== state.session?.user?.id ? `<button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-status="${index}">${user.status === "suspended" ? "Reactivate" : "Suspend"}</button>
              ${number(user.activeSessionCount) > 0 ? `<button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-sessions="${index}">Inspect sessions</button>
              <button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-revoke="${index}">Revoke sessions</button>` : ""}` : ""}
              ${user.id !== state.session?.user?.id && user.mfaEnabled ? `<button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-mfa-reset="${index}">Reset MFA</button>` : ""}
              ${user.id !== state.session?.user?.id && user.email ? `<button class="button ghost compact" type="button" aria-describedby="staff-account-${index}-name" data-staff-password-reset="${index}">Send password reset</button>` : ""}
            </div>` : ""}
          </li>`).join("")}</ul>` : empty("No staff accounts found.")}
          <div id="staffSessionInspector" aria-live="polite"></div><div id="staffProfileEditor" aria-live="polite"></div>
          ${canAssignRoles && users.length && roles.length ? `<label class="admin-role-picker"><span>Manage account roles</span><select id="staffRoleAccount">
            <option value="">Select an account</option>${users.map((user, index) =>
              `<option value="${index}">${escapeHtml(user.fullName)} (${escapeHtml(user.email || user.phone || "no contact")})</option>`).join("")}
          </select></label><div id="staffRoleAssignment"></div>` : ""}
        </article></div>`;
      const createForm = byId("createStaffUserForm");
      if (createForm) bindSettingsForm(createForm, current, (form) => api("/users", { method: "POST", body: {
        fullName: form.elements.fullName.value.trim(),
        email: form.elements.email.value.trim(),
        phone: form.elements.phone.value.trim(),
        deliveryChannel: "email",
      } }), (created) => {
        void renderStaffAccess(`Invitation created for ${created.fullName}.`);
      });
      const roleForm = (panel, role = null) => {
        const assigned = new Set(role?.permissionIds ?? []);
        panel.innerHTML = `<form class="form-stack"><label><span>Role name</span><input name="name" maxlength="120" value="${escapeHtml(role?.name || "")}" required></label>
          <fieldset class="admin-checks"><legend>Permissions</legend>${permissionCatalog.map((permission) => `<label>
            <input type="checkbox" name="permissionIds" value="${escapeHtml(permission.id)}" ${assigned.has(permission.id) ? "checked" : ""}>
            <span>${escapeHtml(permission.id)}${permission.description ? ` — ${escapeHtml(permission.description)}` : ""}</span></label>`).join("")}</fieldset>
          <p class="message" role="status" hidden></p><div class="action-row">
            <button class="button primary" type="submit">${role ? "Save role" : "Create role"}</button>
            ${role ? '<button class="button ghost" type="button" data-cancel-role-edit>Cancel</button>' : ""}</div></form>`;
        panel.querySelector("[data-cancel-role-edit]")?.addEventListener("click", () => { panel.innerHTML = ""; });
        bindSettingsForm(panel, () => current() && panel.isConnected, (form) => {
          const permissionIds = new FormData(form).getAll("permissionIds");
          if (!permissionIds.length) throw new Error("Select at least one permission.");
          const body = { name: form.elements.name.value.trim(), permissionIds };
          if (role && !window.confirm(`Update the ${role.name} role?`)) return null;
          return api(role ? `/roles/${encodeURIComponent(role.id)}` : "/roles", {
            method: role ? "PATCH" : "POST", body,
          });
        }, (saved) => {
          if (saved) void renderStaffAccess(`${saved.name} role ${role ? "updated" : "created"}.`);
        });
      };
      const creator = byId("saccoRoleCreator");
      creator?.parentElement.addEventListener("toggle", () => {
        if (creator.parentElement.open && !creator.hasChildNodes()) roleForm(creator);
      });
      content.querySelectorAll("[data-edit-sacco-role]").forEach((button) => button.addEventListener("click", () => {
        const role = roles[Number(button.dataset.editSaccoRole)];
        const panel = byId("saccoRoleEditor");
        roleForm(panel, role);
        panel.querySelector("input").focus();
      }));
      content.querySelectorAll("[data-staff-edit]").forEach((button) => button.addEventListener("click", () => {
        const user = users[Number(button.dataset.staffEdit)];
        const panel = byId("staffProfileEditor");
        panel.innerHTML = `<form class="form-stack"><fieldset><legend>Edit ${escapeHtml(user.fullName)}</legend>
          <label><span>Staff full name</span><input name="fullName" maxlength="160" value="${escapeHtml(user.fullName)}" required></label>
          <label><span>Staff email address</span><input name="email" type="email" maxlength="254" value="${escapeHtml(user.email || "")}" required></label>
          <label><span>Staff telephone</span><input name="phone" type="tel" maxlength="32" inputmode="tel" value="${escapeHtml(user.phone || "")}"></label>
          </fieldset><p class="message" role="status" hidden></p><div class="action-row">
          <button class="button primary" type="submit">Save staff profile</button>
          <button class="button ghost" type="button" data-cancel-staff-edit>Cancel</button></div></form>`;
        panel.querySelector("[data-cancel-staff-edit]").addEventListener("click", () => { panel.innerHTML = ""; });
        bindSettingsForm(panel, () => current() && panel.isConnected, (form) => api(`/users/${encodeURIComponent(user.id)}`, {
          method: "PUT", body: {
            fullName: form.elements.fullName.value.trim(),
            email: form.elements.email.value.trim(),
            phone: form.elements.phone.value.trim(),
          },
        }), (saved) => { void renderStaffAccess(`Profile updated for ${saved.fullName}.`); });
        panel.querySelector("input").focus();
      }));
      content.querySelectorAll("[data-staff-status]").forEach((button) => button.addEventListener("click", async () => {
        const user = users[Number(button.dataset.staffStatus)];
        const nextStatus = user.status === "suspended" ? "active" : "suspended";
        if (!window.confirm(`${nextStatus === "active" ? "Reactivate" : "Suspend"} ${user.fullName}?`)) return;
        button.disabled = true;
        try {
          await api(`/users/${encodeURIComponent(user.id)}/status`, { method: "PATCH", body: { status: nextStatus } });
          if (current()) void renderStaffAccess(`${user.fullName} is now ${nextStatus}.`);
        } catch (error) {
          button.disabled = false;
          if (current()) showMessage(byId("staffAccessFeedback"), error.message, "error");
        }
      }));
      content.querySelectorAll("[data-staff-revoke]").forEach((button) => button.addEventListener("click", async () => {
        const user = users[Number(button.dataset.staffRevoke)];
        if (!window.confirm(`Sign ${user.fullName} out of all active sessions?`)) return;
        button.disabled = true;
        try {
          const result = await api(`/users/${encodeURIComponent(user.id)}/sessions/revoke`, { method: "POST" });
          if (current()) void renderStaffAccess(`${integer.format(number(result.revokedSessions))} session(s) revoked for ${user.fullName}.`);
        } catch (error) {
          button.disabled = false;
          if (current()) showMessage(byId("staffAccessFeedback"), error.message, "error");
        }
      }));
      content.querySelectorAll("[data-staff-sessions]").forEach((button) => button.addEventListener("click", async () => {
        const user = users[Number(button.dataset.staffSessions)];
        const panel = byId("staffSessionInspector");
        panel.innerHTML = '<div class="loading">Loading active sessions…</div>';
        try {
          const sessions = await api(`/users/${encodeURIComponent(user.id)}/sessions`);
          if (!current() || !panel.isConnected) return;
          const drawSessions = (feedback = "") => {
            panel.innerHTML = `<section class="admin-official"><h3>Active sessions for ${escapeHtml(user.fullName)}</h3>
              <p class="message success" role="status" ${feedback ? "" : "hidden"}>${escapeHtml(feedback)}</p>
              ${sessions.length ? `<ul class="admin-result-list">${sessions.map((session, index) => `<li>
                <div class="admin-result-body"><strong id="staff-session-${index}-name">${escapeHtml(session.userAgent || "Browser session")}</strong>
                <small>IP address: ${escapeHtml(session.ipAddress || "-")}</small>
                <small>Created ${formatDateTime(session.createdAt)} · Expires ${formatDateTime(session.expiresAt)}</small></div>
                <button class="button ghost compact" type="button" aria-describedby="staff-session-${index}-name" data-revoke-staff-session="${index}">Revoke session</button>
              </li>`).join("")}</ul>` : empty("No active sessions found.")}</section>`;
            panel.querySelectorAll("[data-revoke-staff-session]").forEach((control) => control.addEventListener("click", async () => {
              const session = sessions[Number(control.dataset.revokeStaffSession)];
              if (!window.confirm(`Revoke this session for ${user.fullName}?`)) return;
              control.disabled = true;
              try {
                await api(`/users/${encodeURIComponent(user.id)}/sessions/${encodeURIComponent(session.id)}/revoke`, { method: "POST" });
                sessions.splice(sessions.indexOf(session), 1);
                user.activeSessionCount = Math.max(0, number(user.activeSessionCount) - 1);
                drawSessions("Session revoked.");
              } catch (error) {
                control.disabled = false;
                showMessage(panel.querySelector('[role="status"]'), error.message, "error");
              }
            }));
          };
          drawSessions();
        } catch (error) {
          if (current() && panel.isConnected) panel.innerHTML = `<p class="message error">${escapeHtml(error.message)}</p>`;
        }
      }));
      content.querySelectorAll("[data-staff-mfa-reset]").forEach((button) => button.addEventListener("click", async () => {
        const user = users[Number(button.dataset.staffMfaReset)];
        if (!window.confirm(`Disable MFA for ${user.fullName}? They should enable it again after signing in.`)) return;
        button.disabled = true;
        try {
          await api(`/users/${encodeURIComponent(user.id)}/mfa`, { method: "PATCH", body: { enabled: false } });
          if (current()) void renderStaffAccess(`MFA reset for ${user.fullName}.`);
        } catch (error) {
          button.disabled = false;
          if (current()) showMessage(byId("staffAccessFeedback"), error.message, "error");
        }
      }));
      content.querySelectorAll("[data-staff-password-reset]").forEach((button) => button.addEventListener("click", async () => {
        const user = users[Number(button.dataset.staffPasswordReset)];
        if (!window.confirm(`Email a password-reset code to ${user.fullName}?`)) return;
        button.disabled = true;
        try {
          const result = await api(`/users/${encodeURIComponent(user.id)}/password-reset`, { method: "POST" });
          if (current()) void renderStaffAccess(`Password-reset code sent to ${result.destination || "the registered email address"}.`);
        } catch (error) {
          button.disabled = false;
          if (current()) showMessage(byId("staffAccessFeedback"), error.message, "error");
        }
      }));
      const account = byId("staffRoleAccount");
      account?.addEventListener("change", async () => {
        const panel = byId("staffRoleAssignment");
        const user = account.value === "" ? null : users[Number(account.value)];
        if (!user) {
          panel.innerHTML = "";
          return;
        }
        panel.innerHTML = '<div class="loading">Loading assigned roles…</div>';
        try {
          const assignment = await api(`/users/${encodeURIComponent(user.id)}/roles`);
          if (!current() || !panel.isConnected) return;
          const assigned = new Set(assignment.roleIds ?? []);
          panel.innerHTML = `<form class="form-stack"><fieldset class="admin-checks"><legend>Assigned roles</legend>
            ${roles.map((role) => `<label><input type="checkbox" name="roleIds" value="${escapeHtml(role.id)}"
              ${assigned.has(role.id) ? "checked" : ""}>${escapeHtml(role.name)}</label>`).join("")}
            </fieldset><p class="message" role="status" hidden></p>
            <button class="button primary" type="submit">Save staff roles</button></form>`;
          bindSettingsForm(panel, () => current() && panel.isConnected, (form) => {
            const roleIds = new FormData(form).getAll("roleIds");
            if (!roleIds.length) throw new Error("Assign at least one role.");
            if (!window.confirm(`Update SACCO roles for ${user.fullName}?`)) return null;
            return api(`/users/${encodeURIComponent(user.id)}/roles`, { method: "PUT", body: { roleIds } });
          }, (saved, _form, message) => {
            if (saved) showMessage(message, "Staff roles saved.", "success");
          });
        } catch (error) {
          if (current() && panel.isConnected) panel.innerHTML = `<p class="message error">${escapeHtml(error.message)}</p>`;
        }
      });
    } catch (error) {
      if (current()) content.innerHTML = `<article class="content-card"><h2>Staff access unavailable</h2>
        <p class="message error">${escapeHtml(error.message)}</p><button id="retryStaffAccess" class="button ghost" type="button">Retry</button></article>`;
      byId("retryStaffAccess")?.addEventListener("click", () => void renderStaffAccess());
    }
  }

  function memberGenderOptions(selected = "") {
    return [
      ["", "Not specified"],
      ["male", "Male"],
      ["female", "Female"],
      ["other", "Other"],
      ["prefer_not_to_say", "Prefer not to say"],
    ].map(([value, title]) => `<option value="${value}"${selected === value ? " selected" : ""}>${title}</option>`).join("");
  }

  async function renderStaffMembers(page = 0, search = "", message = "", view = {}) {
    const request = ++operationsRequest;
    const session = state.session;
    const isCurrent = () => request === operationsRequest && state.currentView === "members" && state.session === session;
    const content = byId("workspaceContent");
    const requestedPage = Math.max(0, Math.trunc(number(page)));
    const allowedPageSizes = [20, 50, 100];
    const allowedSorts = ["membershipNo", "fullName", "status", "joiningDate"];
    const size = allowedPageSizes.includes(number(view.size)) ? number(view.size) : 20;
    const sort = allowedSorts.includes(view.sort) ? view.sort : "membershipNo";
    const direction = view.direction === "desc" ? "desc" : "asc";
    const viewState = { size, sort, direction };
    const params = new URLSearchParams({ page: requestedPage, size, search, sort, direction });
    const canRegisterMembers = cashRole("secretary") && session.permissionIds?.includes("members:create");
    const showAccountSummary = financialOfficialRole();
    const canViewTransactions = session.permissionIds?.includes("transactions:view");
    const canViewLoans = session.permissionIds?.includes("loans:view");
    const accountSummary = (member) => {
      if (!showAccountSummary) return "";
      const metric = (key, title, fund) => {
        const amount = member[key] == null ? "Unavailable" : money.format(number(member[key]));
        const permitted = canViewTransactions && (fund !== "loan" || canViewLoans);
        return `<div role="listitem">${permitted ? `<button class="staff-member-fund-card" type="button"
          data-member-account="${escapeHtml(member.id)}" data-member-account-fund="${fund}"
          aria-label="View ${escapeHtml(title)} transactions for ${escapeHtml(member.fullName)}">
          <span>${escapeHtml(title)}</span><strong>${escapeHtml(amount)}</strong><small>View transactions</small></button>`
          : `<span class="staff-member-fund-label">${escapeHtml(title)}</span><strong>${escapeHtml(amount)}</strong>`}</div>`;
      };
      const guarantees = Array.isArray(member.guarantees) ? member.guarantees : [];
      const guaranteePanel = guarantees.length ? `<section class="staff-member-guarantees"
          aria-label="${escapeHtml(member.fullName)} loan guarantees">
        <div class="staff-member-guarantee-heading"><h4>Loan guarantees</h4>
          <span class="pill">${integer.format(number(member.guaranteeCount) || guarantees.length)}</span></div>
        <dl class="staff-member-guarantee-totals">
          <div><dt>Remaining exposure</dt><dd>${escapeHtml(money.format(number(member.guaranteeExposureAmount)))}</dd></div>
          <div><dt>Demanded from guarantor</dt><dd>${escapeHtml(money.format(number(member.guaranteeDemandedAmount)))}</dd></div>
        </dl>
        <div class="staff-member-guarantee-list">${guarantees.map((guarantee) => {
          const borrowerReference = [guarantee.borrowerMembershipNo, guarantee.product].filter(Boolean).join(" · ");
          return `<article class="staff-member-guarantee">
            <div><strong>${escapeHtml(guarantee.borrowerName || "Member unavailable")}</strong>
              <small>${escapeHtml(borrowerReference || guarantee.product || "Loan details unavailable")}</small></div>
            <dl><div><dt>Guaranteed</dt><dd>${escapeHtml(money.format(number(guarantee.guaranteedAmount)))}</dd></div>
              <div><dt>Demanded</dt><dd>${escapeHtml(money.format(number(guarantee.demandedAmount)))}</dd></div>
              <div><dt>Remaining</dt><dd>${escapeHtml(money.format(number(guarantee.remainingExposure)))}</dd></div></dl>
            <small>${escapeHtml(`${label(guarantee.loanStatus)} loan · ${label(guarantee.guaranteeStatus)} guarantee`)}</small>
          </article>`;
        }).join("")}</div>
      </section>` : "";
      return `<section class="staff-member-account" aria-label="${escapeHtml(member.fullName)} account summary">
        <h3>Summary account</h3><div class="staff-member-account-grid" role="list" aria-label="Fund balances">
          ${metric("savingsBalance", "Savings", "savings")}${metric("sharesBalance", "Shares", "shares")}
          ${metric("welfareBalance", "Welfare", "welfare")}${metric("loanBalance", "Loan balance", "loan")}
        </div>${guaranteePanel}</section>`;
    };
    content.innerHTML = '<p class="loading">Loading members…</p>';
    try {
      const result = await api(`/members?${params}`, { keepEnvelope: true });
      if (!isCurrent()) return;
      const members = result.data ?? [];
      const pageMeta = result.page ?? {};
      const totalPages = Math.max(0, Math.trunc(number(pageMeta.totalPages)));
      const currentPage = totalPages
        ? Math.min(totalPages - 1, Math.max(0, Math.trunc(pageMeta.number == null ? requestedPage : number(pageMeta.number))))
        : 0;
      if (totalPages && requestedPage >= totalPages) {
        return renderStaffMembers(totalPages - 1, search, message, viewState);
      }
      const effectiveSize = Math.max(1, Math.trunc(number(pageMeta.size) || size));
      const hasTotal = pageMeta.totalElements != null && Number.isFinite(Number(pageMeta.totalElements));
      const totalElements = hasTotal ? Math.max(0, Math.trunc(number(pageMeta.totalElements))) : members.length;
      const firstMember = members.length ? currentPage * effectiveSize + 1 : 0;
      const lastMember = members.length ? firstMember + members.length - 1 : 0;
      const resultSummary = hasTotal
        ? (members.length
            ? `${integer.format(firstMember)}–${integer.format(lastMember)} of ${integer.format(totalElements)} members`
            : "0 members")
        : `${integer.format(members.length)} member${members.length === 1 ? "" : "s"} on this page`;
      const pageSummary = totalPages
        ? `Page ${integer.format(currentPage + 1)} of ${integer.format(totalPages)}`
        : "No pages";
      const selected = (value, current) => value === current ? " selected" : "";
      content.innerHTML = `<article class="content-card">
        <div class="card-heading"><h2>Member register</h2>${canRegisterMembers ? '<button class="button primary" id="registerStaffMember" type="button">Register member</button>' : ""}</div>
        ${canRegisterMembers ? "" : '<p class="muted">Only the currently assigned Secretary can register a new member.</p>'}
        <div id="staffMemberFeedback" class="message" role="status" hidden></div>
        <form id="staffMemberSearch" class="member-register-controls">
          <label><span>Find a member</span><input name="search" type="search" value="${escapeHtml(search)}" placeholder="Name or membership number"></label>
          <label><span>Sort by</span><select name="sort">
            <option value="membershipNo"${selected("membershipNo", sort)}>Membership number</option>
            <option value="fullName"${selected("fullName", sort)}>Member name</option>
            <option value="status"${selected("status", sort)}>Membership status</option>
            <option value="joiningDate"${selected("joiningDate", sort)}>Joining date</option>
          </select></label>
          <label><span>Order</span><select name="direction">
            <option value="asc"${selected("asc", direction)}>Ascending</option>
            <option value="desc"${selected("desc", direction)}>Descending</option>
          </select></label>
          <label><span>Members per page</span><select name="size">
            ${allowedPageSizes.map((value) => `<option value="${value}"${value === size ? " selected" : ""}>${value}</option>`).join("")}
          </select></label>
          <button class="button ghost" type="submit">Search</button>
        </form>
        <div class="member-register-summary" role="status" aria-live="polite">
          <strong>${resultSummary}</strong><span>${pageSummary}</span>
        </div>
        ${members.length ? `<div class="detail-list">${members.map((member) =>
          `<div class="detail-row staff-member-row"><span class="staff-member-identity"><strong>${escapeHtml(member.fullName)}</strong><br>${escapeHtml(member.membershipNo)}</span>
            ${accountSummary(member)}<div class="staff-member-actions"><strong>${escapeHtml(label(member.status))}</strong>
            ${cashRole("secretary") ? `<button class="button ghost" type="button" data-member-record="${escapeHtml(member.id)}">Open member record</button>` : ""}
            ${cashRole("secretary") && ["active", "pending_approval"].includes(member.status)
              ? `<button class="button ghost" type="button" data-member-dues="${escapeHtml(member.id)}">Record dues</button>` : ""}
            </div></div>`).join("")}</div>` : empty("No members found.")}
        ${totalPages > 1 ? `<nav class="member-register-pager" aria-label="Member register pages">
          <div class="member-register-page-buttons">
            <button id="firstStaffMembers" class="button ghost compact" type="button"${currentPage === 0 ? " disabled" : ""}>First</button>
            <button id="previousStaffMembers" class="button ghost compact" type="button"${currentPage === 0 ? " disabled" : ""}>Previous</button>
            <button id="nextStaffMembers" class="button ghost compact" type="button"${currentPage + 1 >= totalPages ? " disabled" : ""}>Next</button>
            <button id="lastStaffMembers" class="button ghost compact" type="button"${currentPage + 1 >= totalPages ? " disabled" : ""}>Last</button>
          </div>
          <form id="staffMemberPageJump" class="member-page-jump">
            <label><span>Go to page</span><input name="page" type="number" min="1" max="${totalPages}" value="${currentPage + 1}" inputmode="numeric" required></label>
            <button class="button ghost compact" type="submit">Go</button>
          </form>
        </nav>` : ""}</article>`;
      if (message) showMessage(byId("staffMemberFeedback"), message, "success");
      byId("staffMemberSearch").addEventListener("submit", (event) => {
        event.preventDefault();
        const data = new FormData(event.target);
        void renderStaffMembers(0, String(data.get("search") ?? "").trim(), "", {
          size: number(data.get("size")),
          sort: String(data.get("sort") ?? ""),
          direction: String(data.get("direction") ?? ""),
        });
      });
      byId("firstStaffMembers")?.addEventListener("click", () => void renderStaffMembers(0, search, "", viewState));
      byId("previousStaffMembers")?.addEventListener("click", () => void renderStaffMembers(currentPage - 1, search, "", viewState));
      byId("nextStaffMembers")?.addEventListener("click", () => void renderStaffMembers(currentPage + 1, search, "", viewState));
      byId("lastStaffMembers")?.addEventListener("click", () => void renderStaffMembers(totalPages - 1, search, "", viewState));
      byId("staffMemberPageJump")?.addEventListener("submit", (event) => {
        event.preventDefault();
        const target = Math.min(totalPages, Math.max(1, Math.trunc(number(new FormData(event.target).get("page"))))) - 1;
        void renderStaffMembers(target, search, "", viewState);
      });
      content.querySelectorAll("[data-member-record]").forEach((button) => button.addEventListener("click", () => {
        state.staffMemberSelection = { id: button.dataset.memberRecord, page: currentPage, search, ...viewState };
        void renderStaffMemberRecord();
      }));
      content.querySelectorAll("[data-member-account-fund]").forEach((button) => button.addEventListener("click", () => {
        state.auditMemberId = button.dataset.memberAccount;
        state.auditFund = button.dataset.memberAccountFund;
        state.auditReturn = { page: currentPage, search, ...viewState };
        setView("member-audit");
      }));
      content.querySelectorAll("[data-member-dues]").forEach((button) => button.addEventListener("click", () => {
        const member = members.find(({ id }) => id === button.dataset.memberDues);
        openStaffDues(member, isCurrent, (savedMessage) => renderStaffMembers(currentPage, search, savedMessage, viewState));
      }));
      byId("registerStaffMember")?.addEventListener("click", async () => {
        let branches;
        try {
          branches = await api("/branches");
        } catch (error) {
          if (isCurrent()) showMessage(byId("staffMemberFeedback"), error.message, "error");
          return;
        }
        if (!isCurrent()) return;
        const managed = branches.filter((branch) => branch.managerUserId === session.user?.id);
        if (managed.length && !session.permissionIds?.includes("tenants:manage")) branches = managed;
        if (!branches.length) {
          showMessage(byId("staffMemberFeedback"), "Create a branch before registering a member.", "error");
          return;
        }
        showAccountDialog("Register member", `
          <label><span>Full name</span><input name="fullName" required autocomplete="name"></label>
          <label><span>Gender (optional)</span><select name="gender">${memberGenderOptions()}</select></label>
          <label><span>Telephone</span><input name="phone" type="tel" required autocomplete="tel"></label>
          <label><span>Email (optional)</span><input name="email" type="email" autocomplete="email"></label>
          <label><span>Branch</span><select name="branchId" required>${branches.length > 1 ? '<option value="">Select a branch</option>' : ""}
            ${branches.map(({ id, name }) => `<option value="${escapeHtml(id)}">${escapeHtml(name)}</option>`).join("")}</select></label>
          <label><span>Member type</span><select name="memberType">${["individual", "group", "institutional", "corporate"].map((type) =>
            `<option value="${type}">${label(type)}</option>`).join("")}</select></label>
          <label><span>National ID (optional)</span><input name="nationalId"></label>
          <label><span>Address (optional)</span><input name="address" autocomplete="street-address"></label>
          <p class="muted">The member enters the existing SACCO approval and verification process after registration.</p>`,
        "Save registration", async (data, dialogCurrent) => {
          const body = Object.fromEntries([...data].map(([key, value]) => [key, value.trim()]));
          if (!body.fullName) throw new Error("Enter the member’s full name.");
          const phone = body.phone.replace(/[() -]/g, "");
          if (!/^(?:0|\+?256)7\d{8}$/.test(phone)) throw new Error("Enter a valid Ugandan mobile number.");
          body.phone = `+256${phone.slice(-9)}`;
          const member = await api("/members", { method: "POST", body });
          if (!dialogCurrent() || !isCurrent()) return;
          byId("accountDialog").close();
          await renderStaffMembers(0, member.membershipNo, `Registered ${member.membershipNo}. Approval is pending.`, viewState);
        });
      });
    } catch (error) {
      if (isCurrent()) {
        content.innerHTML = `<article class="content-card"><h2>Member register unavailable</h2>
          <p class="message error">${escapeHtml(error.message)}</p>
          <button id="retryStaffMembers" class="button ghost" type="button">Retry</button></article>`;
        byId("retryStaffMembers")?.addEventListener("click", () => void renderStaffMembers(requestedPage, search, message, viewState));
      }
    }
  }

  async function renderStaffMemberRecord(message = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const token = state.token;
    const selection = state.staffMemberSelection;
    const current = () => request === operationsRequest && state.currentView === "members"
      && state.session === session && state.staffMemberSelection === selection;
    const content = byId("workspaceContent");
    const path = `/members/${encodeURIComponent(selection.id)}`;
    content.innerHTML = '<div class="action-row"><button id="backToStaffRegister" type="button" class="button ghost">Back to member register</button></div><div id="staffRecordContent"><p class="loading">Loading member record…</p></div>';
    byId("backToStaffRegister").addEventListener("click", () => {
      state.staffMemberSelection = null;
      void renderStaffMembers(selection.page, selection.search, "", selection);
    });
    const panel = byId("staffRecordContent");
    const [profile, documents, dues] = await Promise.allSettled([api(path), api(`${path}/documents`), api(`${path}/sacco-dues`)]);
    if (!current()) return;
    if (profile.status === "rejected") {
      panel.innerHTML = empty(profile.reason.message);
      return;
    }
    const member = profile.value;
    const canReview = session.permissionIds?.includes("members:approve");
    const dateTime = (value) => {
      const parsed = new Date(value || "");
      return Number.isNaN(parsed.getTime()) ? "" : new Intl.DateTimeFormat("en-UG",
        { dateStyle: "medium", timeZone: "Africa/Kampala" }).format(parsed);
    };
    const field = (name, title, type = "text", required = false) => `<label><span>${title}</span>
      <input name="${name}" type="${type}" value="${escapeHtml(member[name] ?? "")}"${required ? " required" : ""}></label>`;
    const cardUnavailable = (result, fallback) => empty(result.reason?.message || fallback);
    const docRows = documents.status === "fulfilled" ? documents.value : [];
    panel.innerHTML = `<h2 id="staffMemberRecordHeading" tabindex="-1">${escapeHtml(member.fullName)} · ${escapeHtml(member.membershipNo)}</h2>
      <p class="muted">Membership status · ${escapeHtml(label(member.status))}</p>
      <p id="staffMemberRecordFeedback" class="message" role="status" hidden></p>
      <div class="content-grid">
        <article class="content-card"><h3>Member details</h3><form id="staffMemberDetailForm" class="form-stack">
          ${field("fullName", "Full name", "text", true)}
          <label><span>Gender (optional)</span><select name="gender">${memberGenderOptions(member.gender || "")}</select></label>
          ${field("phone", "Telephone number", "tel", true)}
          ${field("email", "Email address", "email")}
          ${field("address", "Address")}
          ${field("nationalId", "National ID or other identity number")}
          <p class="muted">Changing a verified name or identity number requires a new KYC review.</p>
          <button class="button primary" type="submit">Save member details</button></form></article>
        <article class="content-card"><h3>KYC review</h3>
          <div class="detail-row"><span>Status</span><strong>${escapeHtml(label(member.kycStatus))}</strong></div>
          ${member.kycReviewedAt ? `<div class="detail-row"><span>Last reviewed</span><strong>${escapeHtml(dateTime(member.kycReviewedAt))}</strong></div>` : ""}
          ${member.kycReviewDueAt ? `<div class="detail-row"><span>Review due</span><strong>${escapeHtml(date(member.kycReviewDueAt))}</strong></div>` : ""}
          ${member.kycDecisionReason ? `<p>${escapeHtml(member.kycDecisionReason)}</p>` : ""}
          <h4>Identity evidence</h4>
          ${documents.status === "rejected" ? cardUnavailable(documents, "Could not load identity evidence.")
            : docRows.map((doc) => `<div class="detail-row"><span><strong>${escapeHtml(label(doc.documentType))}</strong><br>
              ${escapeHtml(label(doc.verificationStatus))}${doc.verificationReason ? ` · ${escapeHtml(doc.verificationReason)}` : ""}</span>
              <div class="action-row"><button class="button ghost" type="button" data-kyc-download="${escapeHtml(doc.id)}">Download evidence</button>
              ${canReview && doc.uploadedByUserId !== session.user?.id ? `<button class="button ghost" type="button" data-kyc-review="${escapeHtml(doc.id)}">Review evidence</button>` : ""}</div></div>`).join("")
              || empty("No identity evidence is on file.")}
          ${canReview ? '<button id="staffKycDecision" class="button primary" type="button">Record KYC decision</button>'
            : '<p class="muted">A staff member with member approval permission can record a decision.</p>'}
        </article>
        <article class="content-card wide"><h3>SACCO dues payment history</h3>
          ${dues.status === "rejected" ? cardUnavailable(dues, "Could not load dues history.")
            : dues.value.map((item) => `<div class="detail-row"><span><strong>${escapeHtml(item.year)} · ${item.frequency === "once" ? "One-time dues" : "Annual dues"}</strong><br>
                ${escapeHtml([label(item.paymentMethod), item.receipt && `Receipt ${item.receipt}`, dateTime(item.paidAt)].filter(Boolean).join(" · "))}</span>
                <span><strong>${money.format(number(item.amount))}</strong><br>${escapeHtml(label(item.status))}</span></div>`).join("")
              || empty("No SACCO dues records yet.")}
          ${["active", "pending_approval"].includes(member.status) ? '<button id="staffRecordDues" type="button" class="button ghost">Record dues</button>' : ""}
        </article></div>`;
    const feedback = byId("staffMemberRecordFeedback");
    showMessage(feedback, message, "success");
    byId("staffMemberRecordHeading").focus();
    byId("staffMemberDetailForm").addEventListener("submit", async (event) => {
      event.preventDefault();
      const button = event.submitter;
      if (button.disabled) return;
      const values = Object.fromEntries([...new FormData(event.currentTarget)].map(([key, value]) => [key, value.trim()]));
      if (!values.fullName || !values.phone) return showMessage(feedback, "Enter the member's name and telephone number.", "error");
      showMessage(feedback, "");
      setBusy(button, true, "Saving…");
      try {
        await api(path, { method: "PATCH", body: { ...values, branchId: member.branchId, memberType: member.memberType } });
        if (current()) await renderStaffMemberRecord("Member details saved.");
      } catch (error) {
        if (current()) showMessage(feedback, error.message, "error");
      } finally {
        if (current()) setBusy(button, false, "Save member details");
      }
    });
    byId("staffRecordDues")?.addEventListener("click", () => openStaffDues(member, current, renderStaffMemberRecord));
    byId("staffKycDecision")?.addEventListener("click", () => openStaffKycReview(`${path}/kyc-status`, current));
    panel.querySelectorAll("[data-kyc-review]").forEach((button) => button.addEventListener("click", () => {
      openStaffKycReview(`${path}/documents/${encodeURIComponent(button.dataset.kycReview)}/verification`, current, true);
    }));
    panel.querySelectorAll("[data-kyc-download]").forEach((button) => button.addEventListener("click", async () => {
      button.disabled = true;
      showMessage(feedback, "");
      try {
        const response = await fetch(`${API}${path}/documents/${encodeURIComponent(button.dataset.kycDownload)}/content`, {
          headers: { Authorization: `Bearer ${token}` }, cache: "no-store",
        });
        if (!response.ok) throw new Error("Could not download the identity evidence.");
        const blob = await response.blob();
        if (!current()) return;
        const extension = { "application/pdf": "pdf", "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp" }[blob.type];
        if (!extension) throw new Error("This evidence format is unavailable for download.");
        const link = document.createElement("a");
        link.href = URL.createObjectURL(blob);
        link.download = `member-evidence.${extension}`;
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 10000);
      } catch (error) {
        if (current()) showMessage(feedback, error.message, "error");
      } finally {
        if (current()) button.disabled = false;
      }
    }));
  }

  function openStaffKycReview(path, current, evidence = false) {
    const checks = [
      ["consentConfirmed", "Member consent confirmed"],
      ["originalDocumentSeen", "Original document inspected"],
      ["identityDetailsMatch", "Identity details match"],
      ["photoMatch", "Photo matches the member"],
    ];
    if (!evidence) checks.push(["independentReviewConfirmed", "Independent final review confirmed"]);
    showAccountDialog(evidence ? "Review identity evidence" : "Record KYC decision", `
      <label><span>Decision</span><select name="status" aria-label="Decision" required>
        <option value="">Select a decision</option><option value="pending_verification">Pending verification</option>
        <option value="verified">Verified</option><option value="rejected">Rejected</option><option value="expired">Expired</option>
      </select></label>
      <div class="form-stack" id="staffKycAttestation" hidden>
        <label><span>How the member was present</span><select name="presenceMethod" aria-label="How the member was present"><option value="">Select method</option>
          <option value="in_person">In person</option><option value="video">Video</option></select></label>
        ${checks.map(([name, text]) => `<label><input name="${name}" type="checkbox"> ${text}</label>`).join("")}
        ${evidence ? "" : '<label><span>Next review date (optional)</span><input name="reviewDueAt" type="date"></label>'}
      </div>
      <label><span>Reason</span><textarea name="reason" maxlength="500" rows="3"></textarea></label>`,
    evidence ? "Save evidence review" : "Save KYC decision", async (data, dialogCurrent) => {
      const status = data.get("status");
      const reason = data.get("reason").trim();
      if (!reason && ["rejected", "expired"].includes(status)) throw new Error("Enter the reason for this decision.");
      const body = { status, reason };
      if (status === "verified") {
        body.verificationMethod = "manual";
        body.presenceMethod = data.get("presenceMethod");
        for (const [name] of checks) body[name] = data.has(name);
        if (data.get("reviewDueAt")) body.reviewDueAt = data.get("reviewDueAt");
      }
      await api(path, { method: "PATCH", body });
      if (!dialogCurrent() || !current()) return;
      byId("accountDialog").close();
      await renderStaffMemberRecord(evidence ? "Evidence review saved." : "KYC decision saved.");
    });
    const dialog = byId("accountDialog");
    const decision = dialog.querySelector('[name="status"]');
    const attestation = byId("staffKycAttestation");
    const update = () => {
      const verified = decision.value === "verified";
      attestation.hidden = !verified;
      attestation.querySelectorAll("input, select").forEach((field) => {
        field.disabled = !verified;
        field.required = verified && field.type !== "date";
      });
      dialog.querySelector('[name="reason"]').required = ["rejected", "expired"].includes(decision.value);
    };
    decision.addEventListener("change", update);
    update();
  }

  function saccoDuesYear() {
    return Number(new Intl.DateTimeFormat("en-UG", { year: "numeric", timeZone: "Africa/Kampala" }).format());
  }

  async function openStaffDues(member, isCurrent, onRecorded = (message) => renderStaffMembers(0, member.membershipNo, message)) {
    const feedback = byId("staffMemberRecordFeedback") || byId("staffMemberFeedback");
    const path = `/members/${encodeURIComponent(member.id)}/sacco-dues`;
    const year = saccoDuesYear();
    let amount;
    try {
      const [rates, history] = await Promise.all([api("/member-dues-policy"), api(path)]);
      if (!isCurrent()) return;
      if (history.some((row) => row.status === "paid" && (row.year === year || row.frequency === "once"))) {
        return showMessage(feedback, "This member’s SACCO dues are already paid.", "success");
      }
      const existing = history.find((row) => row.year === year);
      if (!existing && history.some((row) => row.status === "pending" && row.frequency === "once")) {
        return showMessage(feedback, "Resolve the existing one-time dues request first.", "error");
      }
      const rate = rates.find((row) => row.year === year);
      if (!existing && !rate) return showMessage(feedback, `The Chairperson needs to set the ${year} SACCO dues rates first.`, "error");
      amount = existing?.amount ?? (String(member.joiningDate || "").startsWith(`${year}-`) ? rate.newMemberAmount : rate.continuingMemberAmount);
      if (number(amount) === 0) return showMessage(feedback, "The configured dues are zero. No payment is required.", "success");
    } catch (error) {
      if (isCurrent()) showMessage(feedback, error.message, "error");
      return;
    }
    showMessage(feedback, "");
    showAccountDialog("Record SACCO member dues", `
      <p>${escapeHtml(member.fullName)} · ${escapeHtml(member.membershipNo)}</p>
      <p>Amount due · ${money.format(number(amount))}</p>
      <label><span>Payment method</span><select name="method"><option value="mobile_money">Request in Member portal</option><option value="cash">Cash received</option></select></label>
      <div id="duesReceiptField" class="form-stack" hidden>
        <label><span>Cash received (UGX)</span><input name="cashAmount" type="number" min="0.01" step="0.01"></label>
        <p class="muted">The receipt number is generated automatically after saving.</p>
      </div>
      <p class="muted">The amount comes from the Chairperson’s rates. A mobile-money request appears when the member can sign in. Record cash only once it has been received.</p>`,
    "Save dues choice", async (data, dialogCurrent) => {
      if (!isCurrent()) return;
      const method = data.get("method");
      const cashAmount = method === "cash" ? data.get("cashAmount") : null;
      const dues = await api(`/members/${encodeURIComponent(member.id)}/sacco-dues`, { method: "POST", body: { method, cashAmount } });
      if (!dialogCurrent() || !isCurrent()) return;
      byId("accountDialog").close();
      await onRecorded(method === "cash"
        ? `Cash receipt ${dues.receipt} recorded for ${money.format(number(dues.amount))}.`
        : `Mobile-money request prepared for ${money.format(number(dues.amount))}.`);
    });
    byId("accountDialog").querySelector('select[name="method"]').addEventListener("change", (event) => {
      const cash = event.target.value === "cash";
      const receipt = byId("duesReceiptField");
      receipt.hidden = !cash;
      for (const field of receipt.querySelectorAll("input")) field.required = cash;
    });
  }

  async function loadOwnSaccoDues() {
    const card = byId("ownSaccoDues");
    try {
      const dues = await api("/member-auth/sacco-dues");
      if (!card.isConnected) return;
      card.innerHTML = `<h2>SACCO membership dues</h2><div class="message" role="status" hidden></div>
        ${dues.length ? dues.map((item) => `<div class="detail-row">
          <span>${escapeHtml(item.year)} · ${item.frequency === "once" ? "One-time" : "Annual"}</span>
          <strong>${money.format(number(item.amount))} · ${escapeHtml(label(item.status))}</strong>
          ${item.status === "pending" && item.paymentMethod === "mobile_money"
            ? `<button class="button primary" type="button" data-pay-sacco-dues="${escapeHtml(item.id)}">Pay SACCO dues</button>` : ""}
        </div>`).join("") : '<p class="muted">No SACCO membership dues have been requested.</p>'}`;
      card.querySelectorAll("[data-pay-sacco-dues]").forEach((button) => button.addEventListener("click", () => {
        showAccountDialog("Pay SACCO membership dues", `
          <label><span>Network</span><select name="network"><option value="mtn">MTN</option><option value="airtel">Airtel</option></select></label>
          <label><span>Mobile-money phone</span><input name="phone" type="tel" required value="${escapeHtml(state.session?.member?.phone)}"></label>`,
        "Request mobile-money payment", async (data, dialogCurrent) => {
          const result = await api(`/integrations/mobile-money/sacco-dues/${encodeURIComponent(button.dataset.paySaccoDues)}/payment-requests`,
            { method: "POST", body: Object.fromEntries(data) });
          if (!dialogCurrent() || !card.isConnected) return;
          byId("accountDialog").close();
          showMessage(card.querySelector('[role="status"]'), result.checkoutPrompt || result.statusMessage
            || "Check your phone to authorize the request.", "success");
        });
      }));
    } catch (error) {
      if (card.isConnected) card.textContent = error.message;
    }
  }

  async function renderMemberGuarantees() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const endpoint = "/member-auth/guarantor-requests";
    const isCurrent = () => request === operationsRequest && state.currentView === "guarantees" && state.session === session;
    content.innerHTML = '<p class="loading">Loading guarantor requests…</p>';
    try {
      const rows = await api(endpoint);
      if (!isCurrent()) return;
      if (!rows.length) {
        content.innerHTML = '<p class="empty-state">No guarantor requests yet.</p>';
        return;
      }
      const field = (name, amount) => amount == null ? "" :
        `<div class="detail-row"><dt>${name}</dt><dd>${money.format(amount)}</dd></div>`;
      content.innerHTML = `<p class="muted">Guarantees are recorded from the signed loan form.</p><div class="content-grid loan-grid">${rows.map((row) => `<article class="content-card">
        <div class="card-heading"><h2>${escapeHtml(row.loan?.product || "Loan guarantee")}</h2><span class="pill">${escapeHtml(label(row.status))}</span></div>
        <dl class="detail-list loan-details">
          ${field("Loan amount", row.loan?.amount)}
          ${field("Amount guaranteed", row.guaranteedAmount)}
          ${field("Available guarantee capacity", row.capacity)}
          ${field("Other guarantees committed", row.committedGuarantees)}
        </dl>
        </article>`).join("")}</div>`;
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderMemberProfile() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "profile" && state.session === session;
    content.innerHTML = '<p class="loading">Loading profile…</p>';
    try {
      const profile = await api("/member-auth/me");
      if (!isCurrent()) return;
      const member = profile.member;
      content.innerHTML = `<div class="content-grid loan-grid">
        <article class="content-card"><h2>${escapeHtml(member.fullName)}</h2><dl class="detail-list loan-details">
          <div class="detail-row"><dt>Membership number</dt><dd>${escapeHtml(member.membershipNo)}</dd></div>
          <div class="detail-row"><dt>SACCO</dt><dd>${escapeHtml(profile.tenant?.name || identityDetails().context)}</dd></div>
          <div class="detail-row"><dt>Status</dt><dd>${escapeHtml(label(member.status))}</dd></div>
        </dl>
        <img id="memberPhoto" class="member-photo" alt="Member profile photo" hidden>
        <form id="memberPhotoForm" class="form-stack member-photo-form">
          <label><span>Profile photo</span><input name="file" type="file" accept="image/jpeg,image/png,image/webp,image/gif" required></label>
          <button type="submit" class="button ghost">Upload photo</button>
          <p id="memberPhotoStatus" class="message" role="status" hidden></p>
        </form></article>
        <article class="content-card"><h2>Contact details</h2><form id="memberContactForm" class="form-stack">
          <label><span>Telephone</span><input name="phone" type="tel" autocomplete="tel" required value="${escapeHtml(member.phone)}"></label>
          <label><span>WhatsApp</span><input name="whatsapp" type="tel" value="${escapeHtml(member.whatsapp)}"></label>
          <label><span>Email</span><input name="email" type="email" autocomplete="email" value="${escapeHtml(member.email)}"></label>
          <button class="button primary" type="submit">Save contact details</button>
          <p id="memberContactStatus" class="message" role="status" hidden></p>
        </form></article></div>
        <article id="memberNotificationSettings" class="content-card notification-settings" aria-live="polite"></article>`;
      void renderNotificationSettings(isCurrent);
      bindMemberPhoto(isCurrent);
      byId("memberContactForm").addEventListener("submit", async (event) => {
        event.preventDefault();
        const form = event.currentTarget;
        const edited = Object.fromEntries([...new FormData(form)].map(([key, value]) => [key, value.trim()]));
        const body = Object.fromEntries(Object.entries(edited).filter(([key, value]) => value !== String(member[key] ?? "")));
        const status = byId("memberContactStatus");
        if (!edited.phone) {
          showMessage(status, "Enter your telephone number.", "error");
          return;
        }
        if (!Object.keys(body).length) {
          showMessage(status, "Your contact details are already up to date.");
          return;
        }
        event.submitter.disabled = true;
        showMessage(status, "");
        try {
          const saved = await api("/member-auth/profile", { method: "PATCH", body });
          if (isCurrent()) {
            for (const key of Object.keys(edited)) {
              member[key] = saved[key] ?? "";
              form.elements.namedItem(key).value = member[key];
            }
            Object.assign(session.member, member);
            showMessage(status, "Contact details saved.", "success");
            void renderNotificationSettings(isCurrent);
          }
        } catch (error) {
          if (isCurrent()) showMessage(status, error.message, "error");
        } finally {
          if (isCurrent()) event.submitter.disabled = false;
        }
      });
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderSessions() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "sessions" && state.session === session;
    const base = state.kind === "member" ? "/member-auth" : "/auth";
    content.innerHTML = '<p class="loading">Loading active sessions…</p>';
    try {
      const response = await api(state.kind === "member" ? `${base}/sessions` : `${base}/security-summary`);
      if (!isCurrent()) return;
      const sessions = state.kind === "member" ? response : response.activeSessions;
      const others = sessions.filter((item) => !item.current);
      content.innerHTML = `<article class="content-card wide"><div class="card-heading"><div><h2>Signed-in devices</h2>
        <p class="muted">Review where your account is active and revoke devices you no longer use.</p></div>
        ${others.length ? '<button class="button ghost" type="button" data-revoke-other-sessions>Sign out other devices</button>' : ""}</div>
        <p id="sessionFeedback" class="message" role="status" hidden></p>
        <div class="session-list">${sessions.length ? sessions.map((item) => `<section class="session-record">
          <div><strong>${escapeHtml(item.deviceLabel || label(item.platform) || "Unknown device")}</strong>
            <span>${escapeHtml(label(item.platform || "unknown platform"))}${item.current ? " · Current session" : ""}</span>
            <small>Signed in ${formatDateTime(item.createdAt)} · Expires ${formatDateTime(item.expiresAt)}</small></div>
          ${item.current ? '<span class="pill active">Current</span>' : `<button class="button compact ghost" type="button" data-revoke-session="${escapeHtml(item.id)}">Sign out</button>`}
        </section>`).join("") : empty("No active sessions were found.")}</div></article>`;
      const feedback = byId("sessionFeedback");
      content.querySelectorAll("[data-revoke-session]").forEach((button) => button.addEventListener("click", async () => {
        if (!confirm("Sign out this device?")) return;
        button.disabled = true;
        try {
          await api(`${base}/sessions/${encodeURIComponent(button.dataset.revokeSession)}`, { method: "DELETE" });
          if (isCurrent()) await renderSessions();
        } catch (error) {
          if (isCurrent()) showMessage(feedback, error.message, "error");
          button.disabled = false;
        }
      }));
      content.querySelector("[data-revoke-other-sessions]")?.addEventListener("click", async (event) => {
        if (!confirm("Sign out all other devices?")) return;
        event.currentTarget.disabled = true;
        try {
          const result = await api(`${base}/sessions/revoke-others`, { method: "POST" });
          if (isCurrent()) {
            await renderSessions();
            const refreshed = byId("sessionFeedback");
            showMessage(refreshed, `${result.revokedCount || 0} other session${result.revokedCount === 1 ? "" : "s"} signed out.`, "success");
          }
        } catch (error) {
          if (isCurrent()) showMessage(feedback, error.message, "error");
          event.currentTarget.disabled = false;
        }
      });
    } catch (error) {
      if (isCurrent()) {
        content.innerHTML = `<article class="content-card wide session-error" role="alert"><h2>Could not load active sessions</h2>
          <p>${escapeHtml(error.message)}</p><button class="button ghost" type="button" data-retry-sessions>Retry</button></article>`;
        content.querySelector("[data-retry-sessions]").addEventListener("click", renderSessions);
      }
    }
  }

  function bindMemberPhoto(isCurrent) {
    const path = "/member-auth/profile-photo";
    const form = byId("memberPhotoForm");
    const image = byId("memberPhoto");
    const status = byId("memberPhotoStatus");
    const token = state.token;
    const imageTypes = new Set(["image/jpeg", "image/png", "image/webp", "image/gif"]);
    async function loadPhoto() {
      const response = await fetch(`${API}${path}`, { headers: { Authorization: `Bearer ${token}` }, cache: "no-store" });
      if (!isCurrent() || response.status === 404) return;
      if (!response.ok) throw new Error("Could not load the profile photo.");
      const photo = await response.blob();
      if (!isCurrent() || !imageTypes.has(photo.type) || photo.size > 1048576) return;
      const reader = new FileReader();
      reader.addEventListener("load", () => {
        if (!isCurrent()) return;
        image.src = reader.result;
        image.hidden = false;
      });
      reader.readAsDataURL(photo);
    }
    void loadPhoto().catch((error) => {
      if (isCurrent()) showMessage(status, error.message, "error");
    });
    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const body = new FormData(form);
      const photo = body.get("file");
      if (!photo?.size || !imageTypes.has(photo.type) || photo.size > 1048576) {
        showMessage(status, "Choose a JPEG, PNG, WebP, or GIF image no larger than 1 MB.", "error");
        return;
      }
      event.submitter.disabled = true;
      try {
        await api(path, { method: "POST", body }, token);
        if (isCurrent()) {
          form.reset();
          showMessage(status, "Profile photo uploaded.", "success");
          await loadPhoto();
        }
      } catch (error) {
        if (isCurrent()) showMessage(status, error.message, "error");
      } finally {
        if (isCurrent()) event.submitter.disabled = false;
      }
    });
  }

  async function renderNotificationSettings(isCurrent) {
    const container = byId("memberNotificationSettings");
    const channelPath = "/member-auth/notification-preferences";
    const routePath = "/member-auth/deposit-notification-route";
    const loading = document.createElement("p");
    loading.textContent = "Loading alert settings…";
    container.replaceChildren(loading);
    const settingsCurrent = () => isCurrent() && container.contains(loading);
    const [channels, route] = await Promise.allSettled([api(channelPath), api(routePath)]);
    if (!settingsCurrent()) return;
    const channelLabels = { email: "Email", sms: "SMS", whatsapp: "WhatsApp", push: "Push notifications" };
    const modes = { email: "Email", sms: "SMS", both: "Email and SMS" };
    const preferences = channels.status === "fulfilled" ? channels.value.channels ?? channels.value : null;
    container.innerHTML = `<h2>Notification settings</h2>
      ${preferences ? `<div class="notification-channels">${Object.entries(channelLabels).filter(([key]) => typeof preferences[key] === "boolean").map(([key, title]) =>
        `<label><input type="checkbox" data-notice-channel="${key}"${preferences[key] ? " checked" : ""}> <span>${title}</span></label>`).join("")}</div>
        <p id="noticePreferencesStatus" class="message" role="status" hidden></p>`
        : '<p>Notification preferences could not be loaded.</p>'}
      <div id="depositAlertSettings"></div>`;
    const currentControls = () => isCurrent() && container.contains(deposit);
    const deposit = byId("depositAlertSettings");
    for (const control of container.querySelectorAll("[data-notice-channel]")) {
      control.addEventListener("change", async () => {
        control.disabled = true;
        const status = byId("noticePreferencesStatus");
        try {
          await api(channelPath, { method: "PUT", body: { channel: control.dataset.noticeChannel, enabled: control.checked } });
          if (currentControls()) showMessage(status, "Notification preference saved.", "success");
        } catch (error) {
          if (currentControls()) {
            control.checked = !control.checked;
            showMessage(status, error.message, "error");
          }
        } finally {
          if (currentControls()) control.disabled = false;
        }
      });
    }
    if (route.status !== "fulfilled") {
      deposit.textContent = "Deposit alert settings could not be loaded.";
      return;
    }
    function renderDeposit(settings, saved = false) {
      const smsReady = settings.smsAvailable && settings.smsCreditBalance > 0;
      const allowed = { email: settings.emailAvailable, sms: smsReady, both: settings.emailAvailable && smsReady };
      deposit.innerHTML = `<form id="depositAlertForm" class="form-stack">
        <h3>Deposit alerts</h3><p>Personal SMS credits: ${integer.format(settings.smsCreditBalance)}</p>
        ${!settings.emailAvailable ? "<p>Add an email address to use email alerts.</p>" : ""}
        ${!settings.smsAvailable ? "<p>Add a valid telephone number to use SMS alerts.</p>" : !smsReady ? "<p>Buy personal SMS credits to use SMS alerts.</p>" : ""}
        <label><span>Send deposit alerts by</span><select name="mode" required>${Object.entries(modes).map(([mode, title]) =>
          `<option value="${mode}"${settings.mode === mode ? " selected" : ""}${allowed[mode] ? "" : " disabled"}>${title}</option>`).join("")}</select></label>
        <button type="submit" class="button primary"${Object.values(allowed).some(Boolean) ? "" : " disabled"}>Save deposit alerts</button>
        <p class="message" id="depositAlertStatus" role="status" hidden></p></form>`;
      const status = byId("depositAlertStatus");
      if (saved) showMessage(status, "Deposit alert settings saved.", "success");
      byId("depositAlertForm").addEventListener("submit", async (event) => {
        event.preventDefault();
        const mode = new FormData(event.currentTarget).get("mode");
        if (!allowed[mode]) {
          showMessage(status, "Choose an available delivery method.", "error");
          return;
        }
        event.submitter.disabled = true;
        try {
          const result = await api(routePath, { method: "PUT", body: { mode } });
          if (currentControls()) renderDeposit(result, true);
        } catch (error) {
          if (currentControls()) {
            showMessage(status, error.message, "error");
            event.submitter.disabled = false;
          }
        }
      });
    }
    renderDeposit(route.value);
  }

  async function renderMemberSupport() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "support" && state.session === session;
    const options = (names, selected) => names.map((name) =>
      `<option value="${name}"${name === selected ? " selected" : ""}>${label(name)}</option>`).join("");
    content.innerHTML = `<div class="content-grid loan-grid">
      <article class="content-card"><h2>New complaint</h2><form id="complaintForm" class="form-stack">
        <label><span>Category</span><select name="category">${options(["service", "statement", "loan", "savings", "shares", "other"], "service")}</select></label>
        <label><span>Subject</span><input name="subject" required maxlength="160"></label>
        <label><span>Details</span><textarea class="support-details" name="description" rows="4" maxlength="2000"></textarea></label>
        <label><span>Priority</span><select name="priority">${options(["low", "medium", "high", "urgent"], "medium")}</select></label>
        <button class="button primary" type="submit">Submit complaint</button>
        <p class="message" id="complaintStatus" role="status" hidden></p></form></article>
      <article class="content-card"><h2>My complaints</h2><div id="complaintList" aria-live="polite"><p class="loading">Loading complaints…</p></div></article>
    </div>`;
    const list = byId("complaintList");
    async function loadComplaints() {
      try {
        const rows = await api("/member-auth/complaints");
        if (!isCurrent()) return;
        list.innerHTML = rows.length ? rows.map((row) => {
          const updates = (row.messages ?? []).filter((message) => message.visibility === "member_visible" && message.message);
          return `<details class="meeting-card complaint-card"><summary><strong>${escapeHtml(row.subject)}</strong>
            <span class="muted">${escapeHtml(label(row.status))} · ${escapeHtml(label(row.category))}</span></summary>
            <p class="meeting-minutes">${escapeHtml(row.description ?? "")}</p>
            ${updates.length ? `<h3>Updates</h3>${updates.map((message) => `<p class="meeting-minutes">${escapeHtml(message.message)}</p>`).join("")}` : ""}</details>`;
        }).join("") : "<p>No complaints yet.</p>";
      } catch (error) {
        if (isCurrent()) list.textContent = error.message;
      }
    }
    byId("complaintForm").addEventListener("submit", async (event) => {
      event.preventDefault();
      const form = event.currentTarget;
      const body = Object.fromEntries([...new FormData(form)].map(([name, value]) => [name, value.trim()]));
      const status = byId("complaintStatus");
      if (!body.subject) {
        showMessage(status, "Enter a subject.", "error");
        return;
      }
      event.submitter.disabled = true;
      showMessage(status, "");
      try {
        await api("/member-auth/mobile-complaints", { method: "POST", body });
        if (isCurrent()) {
          form.reset();
          showMessage(status, "Complaint submitted to your SACCO.", "success");
          await loadComplaints();
        }
      } catch (error) {
        if (isCurrent()) showMessage(status, error.message, "error");
      } finally {
        if (isCurrent()) event.submitter.disabled = false;
      }
    });
    await loadComplaints();
  }

  function renderMeetings() {
    return state.kind === "member" ? renderMemberMeetings() : renderStaffMeetings();
  }

  function meetingMinutes(notes, emptyMessage) {
    const lines = String(notes ?? "").split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
    if (!lines.length) return `<p class="muted">${escapeHtml(emptyMessage)}</p>`;
    const attendance = [];
    const items = [];
    for (const line of lines) {
      const text = line.replace(/^(?:\d+[.)]\s+|[-•]\s+)/, "");
      if (/^(?:attendance|apologies)\s*:/i.test(text)) {
        attendance.push(text);
      } else {
        const item = text.replace(/^minutes\s*:\s*/i, "");
        if (item) items.push(item);
      }
    }
    return `${attendance.map((line) => `<p class="meeting-attendance">${escapeHtml(line)}</p>`).join("")}
      ${items.length ? `<ol class="meeting-minute-items">${items.map((item) => `<li>${escapeHtml(item)}</li>`).join("")}</ol>`
        : '<p class="muted">No minute items recorded.</p>'}`;
  }

  const smsBasicAlphabet = new Set("@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà");
  const smsExtensionAlphabet = new Set("\f^{}\\[~]|€");

  function smsReminderLength(message) {
    let used = 0;
    for (const character of message) {
      if (smsBasicAlphabet.has(character)) used++;
      else if (smsExtensionAlphabet.has(character)) used += 2;
      else return { used: message.length, limit: 70 };
    }
    return { used, limit: 160 };
  }

  async function renderStaffMeetings() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const endpoint = "/governance-meetings";
    const canManage = session.permissionIds?.includes("governance:manage");
    const canScheduleReminders = cashRole("secretary") && session.permissionIds?.includes("notifications:sms-manage");
    const canConfirm = ["chairperson", "vice chairperson", "vice-chairperson", "secretary", "treasurer"].some(cashRole);
    const isCurrent = () => request === operationsRequest && state.currentView === "meetings" && state.session === session;
    const timezone = "Africa/Kampala";
    const displayDate = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short", timeZone: timezone });
    const inputDate = new Intl.DateTimeFormat("sv-SE", { dateStyle: "short", timeStyle: "short", timeZone: timezone });
    const meetingTypes = ["general", "agm", "board", "credit_committee", "audit_committee", "management"];
    const statuses = ["scheduled", "completed", "cancelled"];
    const meetingTypeName = (type) => type === "agm" ? "AGM" : label(type);
    const options = (values, selected, name = label) => values.map((value) =>
      `<option value="${escapeHtml(value)}"${value === selected ? " selected" : ""}>${escapeHtml(name(value))}</option>`).join("");
    content.innerHTML = '<p class="loading">Loading meetings…</p>';
    try {
      const meetings = await api(endpoint);
      if (!isCurrent()) return;
      content.innerHTML = `<div id="meetingFeedback" class="message" role="status" hidden></div>
        <div class="action-row">
          ${canManage ? '<button id="newMeeting" class="button primary" type="button">New meeting</button>' : ""}
          ${canScheduleReminders ? '<button id="scheduledMeetingMessages" class="button ghost" type="button">Scheduled messages</button>' : ""}
        </div>
        <div class="content-grid loan-grid staff-meeting-list">${meetings.map((meeting, index) => {
          const scheduledAt = new Date(meeting.scheduledAt);
          const minutesState = meeting.minutesState || "draft";
          const editable = canManage && minutesState !== "submitted" && minutesState !== "published";
          const canReview = minutesState === "submitted" && cashRole("chairperson") && session.user?.id !== meeting.minutesSubmittedBy;
          const attendance = Object.values(meeting.attendance ?? {});
          const attendanceSummary = ["present", "absent", "excused"].map((status) =>
            `${attendance.filter((entry) => entry === status).length} ${status}`).join(" · ");
          const minutesLabel = { draft: "Draft minutes", legacy: "Previously shared minutes",
            submitted: "Minutes awaiting review", published: "Published minutes" }[minutesState];
          return `<article class="content-card"><div class="card-heading"><h2>${escapeHtml(meeting.title)}</h2><span class="pill">${escapeHtml(label(meeting.status))}</span></div>
            <p class="muted">${escapeHtml(meetingTypeName(meeting.meetingType))}${meeting.scheduledAt && !Number.isNaN(scheduledAt.getTime()) ? ` · ${displayDate.format(scheduledAt)}` : ""}</p>
            <section class="meeting-resolutions" aria-label="Resolutions">
              <h3>Resolutions</h3>
              ${(meeting.resolutions ?? []).map((resolution, resolutionIndex) => {
                const confirmations = resolution.confirmations ?? [];
                const otherOfficial = session.user?.id !== resolution.createdByUserId;
                const alreadyConfirmed = confirmations.some(({ userId }) => userId === session.user?.id);
                const mayConfirm = canConfirm && otherOfficial && !alreadyConfirmed && resolution.decision?.trim() && resolution.updatedAt;
                return `<article class="meeting-resolution">
                  <h4>${escapeHtml(resolution.title)}</h4>
                  <p class="meeting-minutes">${escapeHtml(resolution.decision)}</p>
                  ${resolution.ownerName ? `<p class="muted">Responsible person · ${escapeHtml(resolution.ownerName)}${resolution.dueDate ? ` · Due ${date(resolution.dueDate)}` : ""}</p>` : ""}
                  ${confirmations.length ? `<ul aria-label="Committee confirmations">${confirmations.map(({ name, confirmedAt }) =>
                    `<li>${escapeHtml(name)} · ${escapeHtml(displayDate.format(new Date(confirmedAt)))}</li>`).join("")}</ul>` : '<p class="muted">Awaiting committee confirmation</p>'}
                  ${mayConfirm ? `<button class="button ghost" type="button" data-confirm-meeting="${index}" data-confirm-resolution="${resolutionIndex}">Confirm resolution</button>` : ""}
                </article>`;
              }).join("") || '<p class="muted">No resolutions recorded.</p>'}
            </section>
            <details class="meeting-card meeting-notes">
              <summary>Attendance and minutes</summary>
              <p class="muted">${escapeHtml(minutesLabel)} · ${attendanceSummary}</p>
              ${meetingMinutes(meeting.minutes, "No attendance or minutes recorded yet.")}
              ${minutesState === "draft" && meeting.minutesReviewNote ? `<p class="meeting-minutes"><strong>Changes requested</strong><br>${escapeHtml(meeting.minutesReviewNote)}</p>` : ""}
            </details>
            <div class="action-row">
              ${editable ? `<button class="button ghost" type="button" data-edit-meeting="${index}">Edit meeting</button>` : ""}
              ${editable || attendance.length ? `<button class="button ghost" type="button" data-attendance="${index}">${editable ? "Record attendance" : "View attendance"}</button>` : ""}
              ${editable && meeting.status === "completed" && scheduledAt.getTime() <= Date.now() && meeting.minutes?.trim() ? `<button class="button primary" type="button" data-submit-minutes="${index}">Submit minutes for review</button>` : ""}
              ${canReview ? `<button class="button primary" type="button" data-review-minutes="${index}">Review minutes</button>` : ""}
              ${canManage && minutesState !== "published" ? `<button class="button ghost" type="button" data-add-resolution="${index}">Add resolution</button>` : ""}
              ${canScheduleReminders && meeting.status === "scheduled" && scheduledAt.getTime() > Date.now() ? `<button class="button ghost" type="button" data-meeting-reminder="${index}">Schedule reminder</button>` : ""}
            </div></article>`;
        }).join("")}</div>${meetings.length ? "" : '<p class="empty-state">No meetings have been recorded.</p>'}`;
      async function editMeeting(meeting = null) {
        const feedback = byId("meetingFeedback");
        showMessage(feedback, "");
        let members;
        try {
          members = await api("/members/names");
        } catch (error) {
          if (isCurrent()) showMessage(feedback, error.message, "error");
          return;
        }
        if (!isCurrent()) return;
        const names = new Map(members.map((member) => [member.id, member.name]));
        if (meeting?.chairMemberId && !names.has(meeting.chairMemberId)) names.set(meeting.chairMemberId, "Current chairperson");
        const time = meeting?.scheduledAt ? inputDate.format(new Date(meeting.scheduledAt)).replace(" ", "T") : "";
        showAccountDialog(meeting ? "Edit meeting" : "New meeting", `
          <label><span>Meeting title</span><input name="title" required maxlength="160" value="${escapeHtml(meeting?.title)}"></label>
          <label><span>Meeting type</span><select name="meetingType">${options(meetingTypes, meeting?.meetingType || "general", meetingTypeName)}</select></label>
          <label><span>Scheduled time (Kampala)</span><input name="scheduledAt" type="datetime-local" required value="${escapeHtml(time)}"></label>
          <label><span>Meeting chairperson</span><select name="chairMemberId" required><option value="">Select a member</option>${options([...names.keys()], meeting?.chairMemberId, (id) => names.get(id))}</select></label>
          <label><span>Status</span><select name="status" aria-describedby="meetingStatusHint">${options(statuses, meeting?.status || "scheduled")}</select></label>
          <p id="meetingStatusHint" class="muted">You can mark a meeting completed once its scheduled time has arrived.</p>
          <label><span>Attendance and minutes</span><textarea class="support-details" name="minutes" rows="7" aria-describedby="meetingMinutesHint">${escapeHtml(meeting?.minutes)}</textarea></label>
          <p id="meetingMinutesHint" class="muted">Enter one minute item per line. The portal numbers them automatically. Start attendance or apology lines with “Attendance:” or “Apologies:”.</p>
          <p class="muted">Approved minutes for general meetings and AGMs are visible to members. The attendance register is available to staff.</p>`,
        "Save meeting", async (data, dialogCurrent) => {
          if (!isCurrent()) return;
          const body = Object.fromEntries(data);
          body.title = body.title.trim();
          if (!body.title) throw new Error("Enter a meeting title.");
          body.scheduledAt = new Date(`${body.scheduledAt}+03:00`).toISOString();
          if (body.status === "completed" && Date.parse(body.scheduledAt) > Date.now()) {
            throw new Error("A meeting can be completed once its scheduled time has arrived.");
          }
          await api(meeting ? `${endpoint}/${encodeURIComponent(meeting.id)}` : endpoint, {
            method: meeting ? "PATCH" : "POST", body
          });
          if (!dialogCurrent() || !isCurrent()) return;
          byId("accountDialog").close();
          await renderStaffMeetings();
          if (state.session === session && state.currentView === "meetings" && byId("meetingFeedback")) {
            showMessage(byId("meetingFeedback"), "Meeting saved.", "success");
          }
        });
      }
      byId("newMeeting")?.addEventListener("click", () => void editMeeting());
      content.querySelectorAll("[data-edit-meeting]").forEach((button) => button.addEventListener("click", () =>
        void editMeeting(meetings[Number(button.dataset.editMeeting)])));
      async function saveMeetingRecord(path, body, dialogCurrent, message, method = "POST") {
        if (!isCurrent()) return;
        await api(path, { method, body });
        if (!dialogCurrent() || !isCurrent()) return;
        byId("accountDialog").close();
        await renderStaffMeetings();
        if (state.session === session && state.currentView === "meetings" && byId("meetingFeedback")) {
          showMessage(byId("meetingFeedback"), message, "success");
        }
      }
      content.querySelectorAll("[data-meeting-reminder]").forEach((button) => button.addEventListener("click", async () => {
        const meeting = meetings[Number(button.dataset.meetingReminder)];
        let members;
        try {
          members = await api("/members/names?activeOnly=true");
        } catch (error) {
          if (isCurrent()) showMessage(byId("meetingFeedback"), error.message, "error");
          return;
        }
        if (!isCurrent()) return;
        if (!members.length) {
          showMessage(byId("meetingFeedback"), "There are no active members to remind.", "error");
          return;
        }
        const townTime = displayDate.format(new Date(meeting.scheduledAt)).replace(/\s+/g, " ");
        const memberNames = new Map(members.map(({ id, name }) => [id, name]));
        const timeField = `<label><span>Send at (Kampala)</span><input name="sendAt" type="datetime-local" required></label>`;
        showAccountDialog("Schedule meeting reminder", `
          <label><span>Subject</span><input name="title" maxlength="160" required value="${escapeHtml(`Meeting reminder: ${meeting.title}`.slice(0, 160))}"></label>
          <label><span>Message</span><textarea class="support-details" name="body" rows="4" required aria-describedby="reminderSmsCount">${escapeHtml(`Reminder: ${meeting.title} is scheduled for ${townTime} Kampala time.`)}</textarea></label>
          <p id="reminderSmsCount" class="muted" role="status"></p>
          <label><span>Delivery</span><select name="delivery"><option value="both">SMS and email</option><option value="sms">SMS only</option></select></label>
          <label><span>Recipients</span><select name="memberId" size="5" multiple required aria-describedby="reminderAudienceHint">${options(members.map(({ id }) => id), "", (id) => memberNames.get(id))}</select></label>
          <p id="reminderAudienceHint" class="muted">Select the active members to notify. Email is sent where an address is available. SMS uses the SACCO wallet.</p>
          <div class="form-stack" id="reminderTimes">${timeField}</div>
          <button class="button ghost" id="addReminderTime" type="button">Add another time</button>
          <p class="muted">Choose a time at least one minute from now and before the meeting. If the meeting changes, cancel or replace its scheduled messages.</p>`,
        "Schedule reminder", async (data, dialogCurrent) => {
          const title = String(data.get("title") ?? "").trim();
          const body = String(data.get("body") ?? "").trim();
          const { used, limit } = smsReminderLength(body);
          if (used > limit) throw new Error("Shorten the message to fit in one SMS.");
          const memberIds = data.getAll("memberId");
          const times = data.getAll("sendAt").map((value) => Date.parse(`${value}+03:00`));
          if (!title || !body || !memberIds.length) throw new Error("Enter a subject, message, and recipients.");
          const now = Date.now();
          const meetingTime = Date.parse(meeting.scheduledAt);
          if (!times.length || times.some((time) => !Number.isFinite(time) || time < now + 60000 || time >= meetingTime)) {
            throw new Error("Choose sending times at least one minute from now and before the meeting.");
          }
          const scheduledAtList = [...new Set(times)].map((time) => new Date(time).toISOString());
          await saveMeetingRecord("/notifications/messages/sms", {
            title, body, memberIds, scheduledAtList, mode: "custom", sendEmail: data.get("delivery") === "both"
          }, dialogCurrent, "Meeting reminder scheduled.");
        });
        const messageField = byId("accountDialog").querySelector('textarea[name="body"]');
        const counter = byId("reminderSmsCount");
        const updateCounter = () => {
          const { used, limit } = smsReminderLength(messageField.value.trim());
          const error = used > limit ? "Shorten the message to fit in one SMS." : "";
          messageField.setCustomValidity(error);
          counter.textContent = `${used} / ${limit} SMS units${error ? ` · ${error}` : " · one SMS"}`;
        };
        messageField.addEventListener("input", updateCounter);
        updateCounter();
        const addTime = byId("addReminderTime");
        addTime.addEventListener("click", () => {
          const times = byId("reminderTimes");
          times.insertAdjacentHTML("beforeend", timeField);
          times.lastElementChild.querySelector("input").focus();
          addTime.disabled = times.childElementCount >= 50;
        });
      }));
      byId("scheduledMeetingMessages")?.addEventListener("click", async () => {
        let schedules;
        try {
          schedules = await api("/notifications/sms-schedules");
        } catch (error) {
          if (isCurrent()) showMessage(byId("meetingFeedback"), error.message, "error");
          return;
        }
        if (!isCurrent()) return;
        const pending = schedules.filter(({ status }) => status === "scheduled");
        const description = (schedule) => `${schedule.title} · ${displayDate.format(new Date(schedule.scheduledAt))}`;
        showAccountDialog("Scheduled messages", `
          ${schedules.length ? `<div class="form-stack">${schedules.map((schedule) => `
            <details class="meeting-card"><summary><strong>${escapeHtml(description(schedule))}</strong>
              <span class="muted">${escapeHtml(label(schedule.status))} · ${schedule.emailEnabled ? "SMS and email" : "SMS"} · ${integer.format(schedule.estimatedCredits)} estimated SMS credits</span>
            </summary><p class="meeting-minutes">${escapeHtml(schedule.body)}</p>
            ${schedule.failureReason ? `<p>${escapeHtml(schedule.failureReason)}</p>` : ""}</details>`).join("")}</div>`
            : '<p>No messages have been scheduled.</p>'}
          ${pending.length ? `<label><span>Cancel a pending message</span><select name="scheduleId" required>
            <option value="">Select a message</option>${pending.map((schedule) =>
              `<option value="${escapeHtml(schedule.id)}">${escapeHtml(description(schedule))}</option>`).join("")}</select></label>` : ""}`,
        pending.length ? "Cancel selected message" : "Done", async (data, dialogCurrent) => {
          if (!pending.length) {
            byId("accountDialog").close();
            return;
          }
          await saveMeetingRecord(`/notifications/sms-schedules/${encodeURIComponent(data.get("scheduleId"))}/cancel`,
            {}, dialogCurrent, "Scheduled message cancelled.", "PATCH");
        });
      });
      content.querySelectorAll("[data-attendance]").forEach((button) => button.addEventListener("click", async () => {
        const meeting = meetings[Number(button.dataset.attendance)];
        const entries = meeting.attendance ?? {};
        const editable = canManage && !["submitted", "published"].includes(meeting.minutesState);
        let roster;
        try {
          roster = new Map((await api("/members/names")).map(({ id, name }) => [id, name]));
        } catch (error) {
          if (isCurrent()) showMessage(byId("meetingFeedback"), error.message, "error");
          return;
        }
        if (!isCurrent()) return;
        for (const id of Object.keys(entries)) if (!roster.has(id)) roster.set(id, id);
        const rows = [...roster].filter(([id]) => editable || Object.hasOwn(entries, id));
        showAccountDialog("Meeting attendance", rows.length ? rows.map(([id, name]) => editable
          ? `<label><span>${escapeHtml(name)}</span><select name="${escapeHtml(id)}"><option value="">Unmarked</option>${options(["present", "absent", "excused"], entries[id])}</select></label>`
          : `<p>${escapeHtml(name)} · ${escapeHtml(label(entries[id]))}</p>`).join("") : "<p>No attendance entries.</p>",
        editable ? "Save attendance" : "Done", async (data, dialogCurrent) => {
          if (!editable) {
            byId("accountDialog").close();
            return;
          }
          await saveMeetingRecord(`${endpoint}/${encodeURIComponent(meeting.id)}/attendance`,
            { entries: Object.fromEntries([...data].filter(([, status]) => status)) }, dialogCurrent, "Attendance saved.", "PATCH");
        });
      }));
      content.querySelectorAll("[data-submit-minutes]").forEach((button) => button.addEventListener("click", () => {
        const meeting = meetings[Number(button.dataset.submitMinutes)];
        showAccountDialog("Submit minutes for review", "<p>The Chairperson will review the minutes and attendance before publication.</p>",
          "Submit minutes", (_, dialogCurrent) => saveMeetingRecord(
            `${endpoint}/${encodeURIComponent(meeting.id)}/minutes/submit`, {}, dialogCurrent, "Minutes sent for review."));
      }));
      content.querySelectorAll("[data-review-minutes]").forEach((button) => button.addEventListener("click", () => {
        const meeting = meetings[Number(button.dataset.reviewMinutes)];
        showAccountDialog("Review minutes", `
          ${meetingMinutes(meeting.minutes, "No minutes recorded.")}
          <label><span>Decision</span><select name="decision" required><option value="">Select a decision</option><option value="publish">Approve and publish</option><option value="return">Return for changes</option></select></label>
          <label><span>Review note</span><textarea class="support-details" name="note" maxlength="2000" aria-describedby="minutesReviewHint"></textarea></label>
          <p id="minutesReviewHint" class="muted">Explain the changes needed when returning minutes. Published AGM and general meeting minutes are visible to members.</p>`,
        "Save review", async (data, dialogCurrent) => {
          const publish = data.get("decision") === "publish";
          const note = String(data.get("note") ?? "").trim();
          if (!publish && !note) throw new Error("Enter the changes required.");
          await saveMeetingRecord(`${endpoint}/${encodeURIComponent(meeting.id)}/minutes/review`, { publish, note }, dialogCurrent,
            publish ? "Minutes published." : "Minutes returned for changes.");
        });
      }));
      content.querySelectorAll("[data-add-resolution]").forEach((button) => button.addEventListener("click", () => {
        const meeting = meetings[Number(button.dataset.addResolution)];
        showAccountDialog("Add resolution", `
          <label><span>Resolution title</span><input name="title" maxlength="180" required></label>
          <label><span>Decision</span><textarea class="support-details" name="decision" rows="5" required></textarea></label>
          <label><span>Responsible person</span><input name="ownerName" maxlength="180" required></label>
          <label><span>Due date (optional)</span><input name="dueDate" type="date"></label>`,
        "Save resolution", async (data, dialogCurrent) => {
          const body = Object.fromEntries(data);
          for (const field of ["title", "decision", "ownerName"]) body[field] = body[field].trim();
          if (!body.title || !body.decision || !body.ownerName) throw new Error("Enter a title, decision, and responsible person.");
          await saveMeetingRecord(`${endpoint}/${encodeURIComponent(meeting.id)}/resolutions`,
            { ...body, dueDate: body.dueDate || null }, dialogCurrent, "Resolution saved. Committee confirmation is pending.");
        });
      }));
      content.querySelectorAll("[data-confirm-resolution]").forEach((button) => button.addEventListener("click", () => {
        const meeting = meetings[Number(button.dataset.confirmMeeting)];
        const resolution = meeting.resolutions[Number(button.dataset.confirmResolution)];
        showAccountDialog("Confirm resolution", `
          <p><strong>${escapeHtml(resolution.title)}</strong></p>
          <p class="meeting-minutes">${escapeHtml(resolution.decision)}</p>
          <p class="muted">Your name and the time will be recorded with this decision.</p>`,
        "Confirm resolution", (_, dialogCurrent) => saveMeetingRecord(
          `${endpoint}/${encodeURIComponent(meeting.id)}/resolutions/${encodeURIComponent(resolution.id)}/confirm`,
          { reviewedAt: resolution.updatedAt }, dialogCurrent, "Your confirmation was recorded."));
      }));
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderMemberMeetings() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "meetings" && state.session === session;
    const formatter = new Intl.DateTimeFormat("en-UG", { dateStyle: "full", timeZone: "Africa/Kampala" });
    content.innerHTML = '<p class="loading">Loading meetings…</p>';
    try {
      const meetings = await api("/member-auth/governance-meetings");
      if (!isCurrent()) return;
      content.innerHTML = meetings.length ? `<div class="content-grid loan-grid">${meetings.map((meeting) => {
        const scheduled = new Date(meeting.scheduledAt);
        const type = meeting.meetingType === "agm" ? "AGM" : label(meeting.meetingType);
        const date = meeting.scheduledAt && !Number.isNaN(scheduled.getTime()) ? formatter.format(scheduled) : "";
        return `<details class="content-card meeting-card">
          <summary><strong>${escapeHtml(meeting.title || "Meeting")}</strong><span class="muted">${escapeHtml([type, date].filter(Boolean).join(" · "))}</span></summary>
          <h2>Minutes</h2>${meetingMinutes(meeting.minutes, "Minutes have not been published yet.")}
        </details>`;
      }).join("")}</div>` : '<p class="empty-state">No general meetings have been shared yet.</p>';
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderMemberInbox() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const endpoint = "/member-auth/notifications";
    const isCurrent = () => request === operationsRequest && state.currentView === "inbox" && state.session === session;
    const formatter = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short", timeZone: "Africa/Kampala" });
    content.innerHTML = '<p class="loading">Loading notices…</p>';
    try {
      const notices = await api(endpoint);
      if (!isCurrent()) return;
      let selected = null;
      let unreadOnly = false;
      let page = 0;
      const marking = new Set();
      const unread = (notice) => !notice.acknowledgedAt && !notice.readAt && !notice.acknowledged && !notice.read;
      const bodyText = (notice) => notice.body ?? notice.message ?? "";
      const when = (notice) => {
        const created = new Date(notice.createdAt);
        return notice.createdAt && !Number.isNaN(created.getTime()) ? formatter.format(created) : "";
      };
      content.innerHTML = `<section class="content-card inbox-shell" aria-label="Member notices">
        <div class="inbox-list-pane">
          <div class="inbox-toolbar">
            <label><span>Search inbox</span><input id="noticeSearch" type="search" placeholder="Search subjects and messages"></label>
            <div class="inbox-filters" role="group" aria-label="Filter notices">
              <button class="button ghost" id="noticeAll" type="button" aria-pressed="true">All</button>
              <button class="button ghost" id="noticeUnread" type="button" aria-pressed="false">Unread</button>
              <span id="inboxUnread" role="status"></span>
            </div>
          </div>
          <div id="noticeList" class="inbox-list"></div>
          <div class="inbox-pages" hidden><button class="button ghost" id="noticePrevious" type="button">Previous</button>
            <span id="noticePage" role="status"></span><button class="button ghost" id="noticeNext" type="button">Next</button></div>
        </div>
        <div id="noticeReader" class="inbox-reader"><p class="muted">Select a notice to read it.</p></div>
      </section>`;
      const shell = content.querySelector(".inbox-shell");
      const reader = byId("noticeReader");
      const search = byId("noticeSearch");
      const list = byId("noticeList");
      function renderList() {
        const query = search.value.trim().toLowerCase();
        const items = notices.map((notice, index) => ({ notice, index })).filter(({ notice }) =>
          (!unreadOnly || unread(notice)) && `${notice.title ?? ""} ${bodyText(notice)}`.toLowerCase().includes(query));
        const size = 20;
        const pages = Math.max(1, Math.ceil(items.length / size));
        page = Math.min(page, pages - 1);
        byId("inboxUnread").textContent = `${notices.filter(unread).length} unread`;
        byId("noticePrevious").disabled = page === 0;
        byId("noticeNext").disabled = page + 1 === pages;
        byId("noticePage").textContent = `Page ${page + 1} of ${pages}`;
        byId("noticePage").parentElement.hidden = pages === 1;
        list.innerHTML = items.length ? items.slice(page * size, (page + 1) * size).map(({ notice, index }) =>
          `<button type="button" class="inbox-row${unread(notice) ? " is-unread" : ""}" data-notice-index="${index}"${selected === index ? ' aria-current="true"' : ""}>
            <span class="inbox-row-subject">${unread(notice) ? '<span class="inbox-unread-dot" aria-label="Unread"></span>' : ""}${escapeHtml(notice.title || "Notice")}</span>
            <small>${escapeHtml(when(notice))}</small>
            <span class="inbox-preview">${escapeHtml(bodyText(notice))}</span>
          </button>`).join("") : `<p class="empty-state">${notices.length ? "No matching notices." : "No notices yet."}</p>`;
      }
      function openNotice(index) {
        selected = index;
        const notice = notices[index];
        shell.classList.add("reading");
        reader.innerHTML = `<button class="button ghost inbox-back" id="noticeBack" type="button">Back to inbox</button>
          <h2 tabindex="-1" id="noticeSubject">${escapeHtml(notice.title || "Notice")}</h2>
          <p class="muted">${escapeHtml(when(notice))}</p>
          <p class="inbox-message">${escapeHtml(bodyText(notice))}</p>
          <p id="noticeReadError" class="message error" role="status" hidden></p>`;
        byId("noticeBack").addEventListener("click", () => {
          selected = null;
          shell.classList.remove("reading");
          reader.innerHTML = '<p class="muted">Select a notice to read it.</p>';
          renderList();
          (list.querySelector(`[data-notice-index="${index}"]`) || search).focus();
        });
        byId("noticeSubject").focus();
        renderList();
        void acknowledge(notice, index);
      }
      async function acknowledge(notice, index) {
        if (!notice.id || !unread(notice) || marking.has(index)) return;
        marking.add(index);
        try {
          await api(`${endpoint}/${encodeURIComponent(notice.id)}/acknowledge`, { method: "PATCH", body: {} });
          if (isCurrent()) {
            notice.read = true;
            renderList();
          }
        } catch (error) {
          if (isCurrent() && selected === index) showMessage(byId("noticeReadError"), error.message, "error");
        } finally {
          marking.delete(index);
        }
      }
      list.addEventListener("click", (event) => {
        const row = event.target.closest("[data-notice-index]");
        if (row) openNotice(Number(row.dataset.noticeIndex));
      });
      search.addEventListener("input", () => { page = 0; renderList(); });
      for (const button of [byId("noticeAll"), byId("noticeUnread")]) {
        button.addEventListener("click", () => {
          unreadOnly = button.id === "noticeUnread";
          byId("noticeAll").setAttribute("aria-pressed", String(!unreadOnly));
          byId("noticeUnread").setAttribute("aria-pressed", String(unreadOnly));
          page = 0;
          renderList();
        });
      }
      byId("noticePrevious").addEventListener("click", () => { page--; renderList(); });
      byId("noticeNext").addEventListener("click", () => { page++; renderList(); });
      renderList();
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  async function renderMemberStatement(page = 0, full = false, from = "", to = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "statement" && state.session === session;
    content.innerHTML = '<p class="loading">Loading your statement…</p>';
    try {
      const range = `${from ? `&from=${encodeURIComponent(from)}` : ""}${to ? `&to=${encodeURIComponent(to)}` : ""}`;
      const result = await api(full ? `/member-auth/statement?${range.slice(1)}` : `/member-auth/statement?page=${page}&size=20${range}`, { keepEnvelope: !full });
      if (!isCurrent()) return false;
      const rows = full ? result : result.data;
      const layouts = { list: "Compact list", ledger: "Ledger table", monthly: "Monthly groups" };
      const preference = `tereka-statement-layout:${session.tenant?.id ?? ""}:${session.member?.id ?? session.member?.membershipNo ?? ""}`;
      let stored;
      try { stored = localStorage.getItem(preference); } catch { /* default when storage is unavailable */ }
      const selected = Object.hasOwn(layouts, stored) ? stored : "list";
      content.innerHTML = `<article class="content-card cash-report">
        <h2>${escapeHtml(identityDetails().context)} · Member statement</h2>
        <p>${escapeHtml(session.member?.fullName)} · ${escapeHtml(session.member?.membershipNo)}</p>
        ${!full ? `<form id="statementRange" class="admin-search cash-controls"><label><span>From</span><input type="date" name="from" value="${escapeHtml(from)}"></label><label><span>To</span><input type="date" name="to" value="${escapeHtml(to)}"></label><button class="button ghost" type="submit">Apply dates</button>
          <label><span>Statement layout</span><select id="statementLayout">${Object.entries(layouts).map(([key, title]) =>
            `<option value="${key}"${key === selected ? " selected" : ""}>${title}</option>`).join("")}</select></label></form>` : ""}
        <div id="statementRows">${renderStatementRows(rows, full ? "ledger" : selected)}</div>
        <div class="action-row cash-controls" id="statementActions"></div></article>`;
      byId("statementRange")?.addEventListener("submit", (event) => {
        event.preventDefault(); const values = new FormData(event.currentTarget);
        void renderMemberStatement(0, false, String(values.get("from") || ""), String(values.get("to") || ""));
      });
      byId("statementLayout")?.addEventListener("change", (event) => {
        const layout = event.currentTarget.value;
        try { localStorage.setItem(preference, layout); } catch { /* layout still applies for this view */ }
        byId("statementRows").innerHTML = renderStatementRows(rows, layout);
      });
      const actions = byId("statementActions");
      const button = (label, action) => {
        const control = document.createElement("button");
        control.type = "button";
        control.className = "button ghost";
        control.textContent = label;
        control.addEventListener("click", action);
        actions.append(control);
      };
      if (!full && page > 0) button("Previous page", () => renderMemberStatement(page - 1, false, from, to));
      if (!full && page + 1 < (result.page?.totalPages ?? 0)) button("Next page", () => renderMemberStatement(page + 1, false, from, to));
      if (!full && rows.length) button("Print or save full statement", async () => {
        if (await renderMemberStatement(page, true, from, to)) window.print();
      });
      if (!full && rows.length) button("Download Excel", async () => {
        try {
          const all = await api(`/member-auth/statement?${range.slice(1)}`);
          financeReport("xlsx", "Member statement", [["Member", session.member?.fullName || ""], ["Membership number", session.member?.membershipNo || ""], ["From", from || "All dates"], ["To", to || "All dates"]],
            ["Date", "Description", "Reference", "Channel", "Status", "Debit (UGX)", "Credit (UGX)", "Running balance (UGX)"],
            all.map((line) => [line.postedAt ? statementDate.format(new Date(line.postedAt)) : "", line.narration || label(line.type), line.reference || "", label(line.channel), label(line.status || "posted"), Number(line.debit || 0), Number(line.credit || 0), Number(line.runningBalance || 0)]),
            { filename: "member-statement", sheetName: "Statement" });
        } catch (error) { showMessage(byId("statusMessage"), error.message, "error"); }
      });
      if (full) button("Back to paged statement", () => renderMemberStatement(page, false, from, to));
      return true;
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
      return false;
    }
  }

  const statementDate = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeZone: "Africa/Kampala" });
  const statementMonth = new Intl.DateTimeFormat("en-UG", { month: "long", year: "numeric", timeZone: "Africa/Kampala" });

  function renderStatementRows(rows, layout) {
    if (!rows.length) return "<p>No transactions to display.</p>";
    const entries = rows.map((line) => {
      const status = line.status || "posted";
      const pending = ["pending_approval", "pending", "submitted"].includes(status);
      const reversal = Boolean(line.originalTransactionId);
      const reversed = !reversal && Boolean(line.reversalReference);
      const posted = line.postedAt ? new Date(line.postedAt) : null;
      const validDate = posted && !Number.isNaN(posted.getTime());
      const amount = Number(line.credit) ? `+${money.format(line.credit)}` : Number(line.debit) ? `−${money.format(line.debit)}` : money.format(number(line.amount));
      return {
        ...line, status, pending, reversal, reversed, amount,
        displayStatus: reversal ? "Reversal posted" : reversed ? "Reversed" : pending ? `Reserved ${money.format(number(line.amount))}` : label(status),
        title: (line.fundSource
          ? [label(line.fundSource), line.productName || (line.type === "withdrawal" ? "Withdrawal" : "")].filter(Boolean).join(" · ")
          : line.productName || label(line.type)) + (reversal ? " · Reversal" : ""),
        day: validDate ? statementDate.format(posted) : "—",
        month: validDate ? statementMonth.format(posted) : "Undated transactions",
        balance: status === "posted" ? money.format(line.runningBalance) : "—"
      };
    });
    if (layout === "ledger") {
      const cell = (value) => `<td>${escapeHtml(value)}</td>`;
      return `<div class="table-wrap statement-ledger" role="region" aria-label="Statement ledger" tabindex="0"><table>
        <thead><tr>${["Date", "Description", "Reference", "Channel", "Status", "Debit", "Credit", "Fee", "Running balance"].map((title) => `<th scope="col">${title}</th>`).join("")}</tr></thead>
        <tbody>${entries.map((row) => `<tr>${cell(row.day)}${cell(row.title)}${cell(displayReference(row.reference) || "—")}${cell(label(row.channel))}
          ${cell(row.displayStatus)}
          ${cell(!row.pending && Number(row.debit) ? money.format(row.debit) : "—")}
          ${cell(!row.pending && Number(row.credit) ? money.format(row.credit) : "—")}
          ${cell(Number(row.withdrawalFee) ? money.format(row.withdrawalFee) : "—")}${cell(row.balance)}</tr>`).join("")}</tbody></table></div>`;
    }
    const list = (items) => `<div class="statement-list">${items.map((row) => {
      const detail = (title, value) => `<div class="detail-row"><dt>${title}</dt><dd>${escapeHtml(value)}</dd></div>`;
      return `<details class="statement-entry"><summary><span><strong>${escapeHtml(row.title)}</strong><small>${escapeHtml(row.day)}</small></span>
        <span class="statement-amount"><strong>${escapeHtml(row.pending ? money.format(number(row.amount)) : row.amount)}</strong>
          <small>${row.reversal || row.reversed ? escapeHtml(row.displayStatus) : row.pending ? "Reserved payout" : row.status === "posted" ? `Balance ${escapeHtml(row.balance)}` : escapeHtml(label(row.status))}</small></span></summary>
        <dl class="detail-list loan-details">${detail("Reference", displayReference(row.reference) || "—")}${detail("Channel", label(row.channel))}
          ${detail("Status", row.displayStatus)}
          ${row.reversalReference ? detail("Reversed by", displayReference(row.reversalReference)) : ""}
          ${row.originalTransactionId ? detail("Original transaction", row.originalTransactionId) : ""}
          ${row.reversalReason ? detail("Reversal reason", row.reversalReason) : ""}
          ${row.description ? detail("Description", row.description) : ""}
          ${Number(row.withdrawalFee) ? detail("Withdrawal fee", money.format(row.withdrawalFee)) : ""}
          ${row.status === "posted" ? detail("Running balance", row.balance) : ""}</dl></details>`;
    }).join("")}</div>`;
    if (layout === "list") return list(entries);
    const months = new Map();
    for (const row of entries) {
      if (!months.has(row.month)) months.set(row.month, []);
      months.get(row.month).push(row);
    }
    return `<p class="muted">Transactions are grouped by month on this page.</p>${[...months].map(([month, items], index) =>
      `<details class="statement-month"${index === 0 ? " open" : ""}><summary>${escapeHtml(month)} · ${items.length} on this page</summary>${list(items)}</details>`).join("")}`;
  }

  async function renderLoanFollowUp() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "loan-follow-up" && state.session === session;
    const when = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short", timeZone: "Africa/Kampala" });
    const field = (name, value) => `<div class="detail-row"><dt>${name}</dt><dd>${escapeHtml(value)}</dd></div>`;
    content.innerHTML = `<article class="content-card">
      <form id="receiptLookup" class="form-stack">
        <label><span>Repayment receipt reference</span><input name="reference" required maxlength="96"></label>
        <button type="submit" class="button primary">Search receipt</button>
      </form><div id="receiptMatches" aria-live="polite"></div></article>
      <label class="cash-date follow-up-filter"><span>Filter outstanding loans</span><select id="followUpFilter">
        <option value="">All outstanding</option><option value="overdue">Overdue</option>
        <option value="dueSoon">Due in 7 days</option><option value="partiallyPaid">Partially paid</option>
      </select></label><div id="followUpRows" aria-live="polite"><p class="loading">Loading loans…</p></div>`;
    const names = optionalApi("/members/names", []).then((rows) =>
      new Map((Array.isArray(rows) ? rows : []).map((row) => [row.id, row.name]))).catch(() => new Map());
    let receiptRequest = 0;
    byId("receiptLookup").addEventListener("submit", async (event) => {
      event.preventDefault();
      const reference = String(new FormData(event.currentTarget).get("reference")).trim();
      const lookup = ++receiptRequest;
      const result = byId("receiptMatches");
      const isLatest = () => isCurrent() && lookup === receiptRequest;
      result.textContent = reference ? "Searching receipts…" : "Enter a receipt reference.";
      if (!reference) return;
      try {
        const [matches, memberNames] = await Promise.all([api(`/loans/repayment-receipts?reference=${encodeURIComponent(reference)}`), names]);
        if (!isLatest()) return;
        const canReverse = cashRole("treasurer") && session.permissionIds?.includes("transactions:create")
          && session.permissionIds?.includes("transactions:approve");
        result.innerHTML = matches.length ? matches.map((receipt, index) => {
          const received = new Date(receipt.receivedAt);
          return `<article class="content-card"><dl class="detail-list loan-details">${field("Receipt", displayReference(receipt.reference))}
          ${field("Member", memberNames.get(receipt.memberId) || receipt.memberId)}
          ${field("Amount", money.format(receipt.amount))}${field("Channel", label(receipt.channel))}
          ${field("Status", receipt.originalRepaymentId ? "Reversal posted" : receipt.reversalReference ? "Reversed" : label(receipt.status))}
          ${receipt.reversalReference ? field("Reversed by", receipt.reversalReference) : ""}
          ${receipt.reversalReason ? field("Reversal reason", receipt.reversalReason) : ""}
          ${field("Received", receipt.receivedAt && !Number.isNaN(received.getTime()) ? when.format(received) : "—")}</dl>
          ${canReverse && receipt.status === "posted" && !receipt.originalRepaymentId && !receipt.reversalReference
            && ["cash", "bank", "mobile_money"].includes(receipt.channel)
            ? `<button class="button ghost" type="button" data-reverse-found-repayment="${index}">Reverse repayment</button>` : ""}</article>`;
        }).join("") : "<p>No matching receipt in your scope.</p>";
        result.querySelectorAll("[data-reverse-found-repayment]").forEach((button) => button.addEventListener("click", () => {
          const receipt = matches[Number(button.dataset.reverseFoundRepayment)];
          openLoanRepaymentReversal(receipt, memberNames.get(receipt.memberId) || receipt.memberId, isLatest,
            async (message) => { if (isLatest()) showMessage(result, message, "success"); });
        }));
      } catch (error) {
        if (isLatest()) result.textContent = error.message;
      }
    });
    try {
      const [rows, memberNames] = await Promise.all([api("/loans/follow-up"), names]);
      if (!isCurrent()) return;
      const filter = byId("followUpFilter");
      const output = byId("followUpRows");
      const update = () => {
        const matches = rows.filter((row) => !filter.value || row[filter.value]);
        output.innerHTML = matches.length ? `<div class="content-grid loan-grid">${matches.map(({ loan, overdue, dueSoon, partiallyPaid }) =>
          `<article class="content-card"><h2>${escapeHtml(memberNames.get(loan.memberId) || loan.memberId)}</h2><p>${escapeHtml(loan.product)}</p>
            <dl class="detail-list loan-details">${field("Outstanding balance", money.format(loan.balance))}
            ${field("Next due", date(loan.nextDueDate))}${overdue ? field("Arrears", money.format(loan.arrearsAmount)) : ""}
            ${dueSoon ? field("Status", "Due in 7 days") : ""}${partiallyPaid ? field("Paid to date", money.format(loan.repaymentTotal)) : ""}</dl></article>`
        ).join("")}</div>` : '<p class="empty-state">No loans match this filter.</p>';
      };
      filter.addEventListener("change", update);
      update();
    } catch (error) {
      if (isCurrent()) byId("followUpRows").textContent = error.message;
    }
  }

  async function renderBulkWithdrawals() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "bulk-withdrawals" && state.session === session;
    const endpoint = "/financial-transactions/withdrawals";
    content.innerHTML = '<p class="loading">Loading withdrawal balances…</p>';
    try {
      const rows = await api(`${endpoint}/preview`);
      if (!isCurrent()) return;
      const eligible = rows.filter((row) => Number(row.maximumWithdrawal) > 0);
      const reportGeneratedAt = new Date();
      const reportGeneratedLabel = new Intl.DateTimeFormat("en-UG", {
        dateStyle: "medium", timeStyle: "short", timeZone: "Africa/Kampala"
      }).format(reportGeneratedAt);
      const reportDate = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Kampala" }).format(reportGeneratedAt);
      const context = identityDetails().context;
      const reportTitle = `${context} withdrawal balance report`;
      const rounded = (value) => Math.round(number(value) * 100) / 100;
      const sum = (field) => rows.reduce((total, row) => total + Math.round(number(row[field]) * 100), 0) / 100;
      const totals = ["maximumWithdrawal", "fee", "totalDebit"].map((field) =>
        eligible.reduce((sum, row) => sum + Math.round(Number(row[field]) * 100), 0) / 100);
      const fundTotals = {
        savings: sum("savingsBalance"), shares: sum("sharesBalance"), welfare: sum("welfareBalance")
      };
      fundTotals.combined = fundTotals.savings + fundTotals.shares + fundTotals.welfare;
      const products = new Map();
      for (const row of rows) {
        for (const product of row.products ?? []) {
          if (!products.has(product.code)) products.set(product.code, { code: product.code, name: product.name });
        }
      }
      const productList = [...products.values()];
      content.innerHTML = `<article class="content-card withdrawal-report-card cash-report">
        <header class="withdrawal-report-heading">
          <div><span class="eyebrow">Treasury report</span><h2>${escapeHtml(reportTitle)}</h2>
            <p id="withdrawalReportTimestamp" class="muted">Balances as at ${escapeHtml(reportGeneratedLabel)}</p></div>
          <div class="withdrawal-report-actions cash-controls">
            ${eligible.length ? '<button id="singleWithdrawal" class="button ghost" type="button">Single withdrawal</button>' : ""}
            <button id="bulkPdf" class="button ghost" type="button">Save PDF</button>
            <button id="bulkExcel" class="button ghost" type="button">Download Excel</button>
          </div>
        </header>
        <section class="withdrawal-summary-grid" aria-label="Withdrawal report summary">
          <article><span>Members</span><strong>${integer.format(rows.length)}</strong><small>${integer.format(eligible.length)} eligible for payout</small></article>
          <article><span>Total savings</span><strong>${escapeHtml(money.format(fundTotals.savings))}</strong><small>Before pending payouts and fees</small></article>
          <article><span>Maximum payout</span><strong>${escapeHtml(money.format(totals[0]))}</strong><small>Across eligible members</small></article>
          <article class="withdrawal-summary-emphasis"><span>Total debit</span><strong>${escapeHtml(money.format(totals[2]))}</strong><small>${escapeHtml(money.format(totals[1]))} in withdrawal fees</small></article>
        </section>
        <section class="withdrawal-report-controls cash-controls" aria-label="Withdrawal report options">
          <label><span>Report detail</span><select id="bulkReportDetail">
            <option value="totals">Fund totals</option><option value="products">By product</option>
            <option value="selected">Selected products</option><option value="preview">Withdrawal preview</option>
          </select></label>
          <label id="bulkProductField" hidden><span>Products to include</span><select id="bulkProducts" multiple size="${Math.min(Math.max(productList.length, 2), 6)}"></select>
            <small>Use Ctrl or Command to select more than one product.</small></label>
          <p>Report choices change only the PDF, Excel and table detail. Bulk submission always uses every eligible member shown in the current preview.</p>
        </section>
        <p id="bulkExportResult" role="status" class="message" hidden></p>
        <div id="bulkReport"></div>
        ${eligible.length ? `<section class="withdrawal-submission cash-controls"><h3>Submit bulk withdrawals</h3>
          <form id="bulkWithdrawalForm" class="form-stack">
            <p>Confirm that the signed register covers every eligible member and the reviewed payout amount.</p>
            <label><span>Signed authorization register reference</span><input name="authorizationReference" maxlength="128" required></label>
            <label><span>Payment channel</span><select name="channel"><option value="cash">Cash</option><option value="bank">Bank</option></select></label>
            <button class="button primary" type="submit">Submit ${eligible.length} withdrawals</button>
          </form></section>` : '<p class="empty-state">No members have a positive available payout.</p>'}
        <p id="bulkResult" role="status" class="message" hidden></p></article>`;
      const productSelect = byId("bulkProducts");
      for (const product of productList) productSelect.add(new Option(product.name, product.code));
      const productBalances = new Map(rows.map((row) => [row.memberId,
        new Map((row.products ?? []).map((product) => [product.code, rounded(product.amount)]))]));

      function reportModel() {
        const mode = byId("bulkReportDetail").value;
        const chosen = new Set([...productSelect.selectedOptions].map((option) => option.value));
        let valueColumns;
        if (mode === "totals") {
          valueColumns = [
            { label: "Savings", value: (row) => rounded(row.savingsBalance) },
            { label: "Shares", value: (row) => rounded(row.sharesBalance) },
            { label: "Welfare", value: (row) => rounded(row.welfareBalance) },
            { label: "Total funds", value: (row) => rounded(row.savingsBalance) + rounded(row.sharesBalance) + rounded(row.welfareBalance) },
          ];
        } else if (mode === "preview") {
          valueColumns = [{ label: "Savings", value: (row) => rounded(row.savingsBalance) }];
        } else {
          const included = productList.filter((product) => mode === "products" || chosen.has(product.code));
          valueColumns = included.map((product) => ({
            label: product.name, value: (row) => productBalances.get(row.memberId)?.get(product.code) ?? 0
          }));
          valueColumns.push({
            label: mode === "selected" ? "Selected product total" : "Product total",
            value: (row) => included.reduce((total, product) => total + (productBalances.get(row.memberId)?.get(product.code) ?? 0), 0)
          });
        }
        valueColumns.push(
          { label: "Maximum payout", value: (row) => rounded(row.maximumWithdrawal) },
          { label: "Fee", value: (row) => rounded(row.fee) },
          { label: "Total debit", value: (row) => rounded(row.totalDebit) },
        );
        const reportRows = rows.map((row) => ({
          row, values: valueColumns.map((column) => column.value(row)), eligible: rounded(row.maximumWithdrawal) > 0
        }));
        return {
          mode, chosen, valueColumns, reportRows,
          totals: valueColumns.map((_, index) => reportRows.reduce((total, row) => total + Math.round(row.values[index] * 100), 0) / 100),
          detailLabel: { totals: "Fund totals", products: "By product", selected: "Selected products", preview: "Withdrawal preview" }[mode]
        };
      }

      function updateReport() {
        const model = reportModel();
        byId("bulkProductField").hidden = model.mode !== "selected";
        const selectedProductsMissing = model.mode === "selected" && model.chosen.size === 0;
        byId("bulkPdf").disabled = !rows.length || selectedProductsMissing;
        byId("bulkExcel").disabled = !rows.length || selectedProductsMissing;
        if (selectedProductsMissing) {
          byId("bulkReport").innerHTML = '<p class="empty-state">Select at least one product to build this report.</p>';
          return;
        }
        const headings = model.valueColumns.map((column) => `<th scope="col" class="withdrawal-money">${escapeHtml(column.label)}</th>`).join("");
        const body = model.reportRows.map(({ row, values, eligible: canWithdraw }) => `<tr>
          <th scope="row" class="withdrawal-member"><strong>${escapeHtml(row.memberName)}</strong><small>${escapeHtml(row.membershipNo)}</small></th>
          ${values.map((value, index) => `<td class="withdrawal-money" data-label="${escapeHtml(model.valueColumns[index].label)}">${escapeHtml(money.format(value))}</td>`).join("")}
          <td data-label="Eligibility"><span class="pill ${canWithdraw ? "active" : ""}">${canWithdraw ? "Eligible" : "Not eligible"}</span></td></tr>`).join("");
        const foot = `<tr><th scope="row">Report total</th>${model.totals.map((value) => `<td class="withdrawal-money">${escapeHtml(money.format(value))}</td>`).join("")}<td></td></tr>`;
        byId("bulkReport").innerHTML = `<div class="withdrawal-report-meta">
          <p><strong>${integer.format(rows.length)}</strong> members shown. <strong>${integer.format(eligible.length)}</strong> eligible for payout.</p>
          <span>${escapeHtml(model.detailLabel)}. Balances as at ${escapeHtml(reportGeneratedLabel)}.</span></div>
          <div class="table-wrap withdrawal-report-table-wrap" role="region" aria-label="${escapeHtml(model.detailLabel)} withdrawal balances" tabindex="0">
            <table class="withdrawal-report-table" style="min-width:${Math.max(840, 330 + (model.valueColumns.length * 145))}px">
              <thead><tr><th scope="col">Member</th>${headings}<th scope="col">Eligibility</th></tr></thead>
              <tbody>${body}</tbody><tfoot>${foot}</tfoot></table></div>`;
      }

      function exportReport(format) {
        const model = reportModel();
        const result = byId("bulkExportResult");
        if (model.mode === "selected" && model.chosen.size === 0) {
          showMessage(result, "Select at least one product before exporting this report.", "error");
          return;
        }
        const buttons = [byId("bulkPdf"), byId("bulkExcel")];
        buttons.forEach((button) => { button.disabled = true; });
        try {
          const columns = ["Membership number", "Member name",
            ...model.valueColumns.map((column) => `${column.label} (UGX)`), "Eligibility"];
          const exportRows = model.reportRows.map(({ row, values, eligible: canWithdraw }) =>
            [row.membershipNo, row.memberName, ...values, canWithdraw ? "Eligible" : "Not eligible"]);
          financeReport(format, reportTitle, [
            ["SACCO", context], ["Balances as at", reportGeneratedLabel], ["Report detail", model.detailLabel],
            ["Members", rows.length], ["Eligible members", eligible.length],
            ["Total savings (UGX)", fundTotals.savings], ["Total shares (UGX)", fundTotals.shares],
            ["Total welfare (UGX)", fundTotals.welfare], ["Combined member funds (UGX)", fundTotals.combined],
            ["Maximum payout (UGX)", totals[0]], ["Withdrawal fees (UGX)", totals[1]], ["Total debit (UGX)", totals[2]],
          ], columns, exportRows, {
            filename: `withdrawal-balance-report-${reportDate}`,
            sheetName: "Withdrawal balances",
            moneyColumns: model.valueColumns.map((_, index) => index + 2),
            wide: columns.length > 8,
            summaryPairsPerRow: 4,
            subtitle: `${model.detailLabel}. ${rows.length} members, ${eligible.length} eligible.`,
          });
          showMessage(result, format === "pdf"
            ? "The PDF print view is ready. Choose Save as PDF in the print dialog."
            : "Withdrawal balance Excel download started.", "success");
        } catch (error) {
          showMessage(result, error.message || "The report could not be exported.", "error");
        } finally {
          buttons.forEach((button) => { button.disabled = false; });
          updateReport();
        }
      }

      updateReport();
      byId("bulkReportDetail").addEventListener("change", updateReport);
      productSelect.addEventListener("change", updateReport);
      byId("bulkPdf").addEventListener("click", () => exportReport("pdf"));
      byId("bulkExcel").addEventListener("click", () => exportReport("xlsx"));
      byId("singleWithdrawal")?.addEventListener("click", () => {
        showAccountDialog("Single withdrawal", `
          <label><span>Member and maximum payout</span><select name="memberId" required><option value="">Select a member</option>
            ${eligible.map((row) => `<option value="${escapeHtml(row.memberId)}">${escapeHtml(row.memberName)} · ${money.format(row.maximumWithdrawal)}</option>`).join("")}</select></label>
          <label><span>Amount (UGX)</span><input name="amount" type="number" min="0.01" step="0.01" required></label>
          <label><span>Signed authorization reference</span><input name="authorizationReference" maxlength="120" required></label>
          <label><span>Payment channel</span><select name="channel"><option value="cash">Cash</option><option value="bank">Bank</option></select></label>`,
        "Review withdrawal", async (data, dialogCurrent) => {
          const body = Object.fromEntries(data);
          const selected = eligible.find(({ memberId }) => memberId === body.memberId);
          if (!selected || Number(body.amount) > Number(selected.maximumWithdrawal)) throw new Error("The amount exceeds the available payout.");
          body.authorizationReference = body.authorizationReference.trim();
          if (!body.authorizationReference) throw new Error("Enter the signed authorization reference.");
          const quote = await api(`${endpoint}/quote?amount=${encodeURIComponent(body.amount)}`);
          if (!dialogCurrent() || !isCurrent()) return;
          showAccountDialog("Confirm withdrawal submission", `
            <p>${escapeHtml(selected.memberName)} · Payout ${money.format(number(body.amount))} · Fee ${money.format(number(quote.fee))}</p>
            <p>The payout and fee will be deducted immediately.</p>`, "Post withdrawal", async (_, current) => {
            await api("/financial-transactions", { method: "POST", body: { ...body, type: "withdrawal", expectedFee: quote.fee } });
            if (!current() || !isCurrent()) return;
            byId("accountDialog").close();
            showMessage(byId("bulkResult"), "Withdrawal posted.", "success");
          });
        });
      });
      byId("bulkWithdrawalForm")?.addEventListener("submit", async (event) => {
        event.preventDefault();
        const form = event.currentTarget;
        const fields = new FormData(form);
        const authorizationReference = String(fields.get("authorizationReference")).trim();
        const result = byId("bulkResult");
        if (!authorizationReference) {
          showMessage(result, "Enter the signed authorization register reference.", "error");
          return;
        }
        if (!window.confirm(`Confirm all ${eligible.length} members signed. Payout: ${money.format(totals[0])}. Fees: ${money.format(totals[1])}. Total debit: ${money.format(totals[2])}. Post withdrawals now?`)) return;
        event.submitter.disabled = true;
        try {
          await api(`${endpoint}/bulk`, { method: "POST", body: {
            authorizationReference, channel: fields.get("channel"),
            expectedAmounts: Object.fromEntries(eligible.map((row) => [row.memberId, row.maximumWithdrawal])),
            expectedFees: Object.fromEntries(eligible.map((row) => [row.memberId, row.fee]))
          } });
          if (isCurrent()) {
            form.remove();
            showMessage(result, "Withdrawals posted. Refresh to load updated balances.", "success");
          }
        } catch (error) {
          if (isCurrent()) {
            showMessage(result, error.message, "error");
            event.submitter.disabled = false;
          }
        }
      });
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  function cashRole(role) {
    return (state.session?.roleNames ?? []).some((name) => {
      const normalized = String(name).trim().toLowerCase();
      return normalized === role || normalized === `sacco ${role}`;
    });
  }

  function financialOfficialRole() {
    return ["chairperson", "secretary", "treasurer"].some(cashRole);
  }

  function openLoanRepaymentReversal(repayment, memberLabel, isCurrent, onComplete) {
    const external = ["bank", "mobile_money"].includes(repayment.channel);
    showAccountDialog("Reverse loan repayment", `
      <p><strong>${escapeHtml(displayReference(repayment.receiptNo || repayment.reference))}</strong> · ${money.format(number(repayment.amount))} · ${escapeHtml(memberLabel || "Member")}</p>
      <p>This restores the loan balance and posts a linked correcting entry. The original repayment remains in the audit trail.</p>
      ${external ? '<p class="message error">This corrects the SACCO ledger only. It does not refund money through the bank or mobile-money provider. Complete any actual refund separately and reconcile it.</p>' : ""}
      <label><span>Reason for reversal</span><textarea name="reason" required minlength="8" maxlength="240" rows="3"></textarea></label>
      <label><input type="checkbox" required> I confirm that this repayment should be reversed.</label>`,
    "Post repayment reversal", async (data, dialogCurrent) => {
      const reason = data.get("reason").trim();
      if (reason.length < 8) throw new Error("Enter a reversal reason of at least eight characters.");
      const result = await api(`/loans/${encodeURIComponent(repayment.loanId)}/repayments/${encodeURIComponent(repayment.id)}/reversal`, {
        method: "POST", body: { reason },
      });
      if (!dialogCurrent() || !isCurrent()) return;
      byId("accountDialog").close();
      await onComplete(`Loan repayment reversed · ${result.reference}`);
    });
  }

  async function renderTreasurerRegister(message = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const current = () => request === operationsRequest && state.currentView === "registers" && state.session === session;
    const cashAllowed = session.permissionIds?.includes("accounting:view");
    const transactionsAllowed = session.permissionIds?.includes("transactions:view");
    const model = state.register ??= { mode: cashAllowed ? "cash" : "transactions", page: 0, filters: {} };
    const cash = model.mode === "cash";
    const splitReceiptReference = (row) => row.entryKind !== "loan_repayment" && row.channel === "cash"
      ? row.reference?.match(/^(SPL-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{10}|SPLIT-[A-F0-9]{16,32})-(?:A|S)?\d+$/)?.[1] ?? null
      : null;
    const canReverse = (row) => !cash && cashRole("treasurer") && session.permissionIds?.includes("transactions:create")
      && session.permissionIds?.includes("transactions:approve") && row.status === "posted"
      && ["cash", "bank", "mobile_money"].includes(row.channel) && !row.originalTransactionId && !row.reversalReference;
    const { filters, page } = model;
    const go = (mode, nextFilters = {}, nextPage = 0) => {
      state.register = { mode, filters: nextFilters, page: nextPage };
      void renderTreasurerRegister();
    };
    const pick = (value, labelText, selected) =>
      `<option value="${escapeHtml(value)}"${value === selected ? " selected" : ""}>${escapeHtml(labelText)}</option>`;
    const params = new URLSearchParams({ ...filters, page, size: 20 });
    const route = cash ? "/treasury/cash-register" : "/treasury/transaction-register";
    content.innerHTML = `<div class="action-row">
      ${cashAllowed ? `<button id="registerCash" class="button ghost" type="button" aria-pressed="${cash}">Cash book</button>` : ""}
      ${transactionsAllowed ? `<button id="registerTransactions" class="button ghost" type="button" aria-pressed="${!cash}">Transactions</button>` : ""}
    </div><article class="content-card" id="registerContent"><p class="loading">Loading register…</p></article>`;
    byId("registerCash")?.addEventListener("click", () => go("cash"));
    byId("registerTransactions")?.addEventListener("click", () => go("transactions"));
    const panel = byId("registerContent");
    let result;
    let products;
    try {
      [result, products] = await Promise.all([
        api(`${route}?${params}`, { keepEnvelope: !cash }),
        cash ? [] : optionalApi("/financial-products", [])
      ]);
      if (!current()) return;
    } catch (error) {
      if (current()) panel.textContent = error.message;
      return;
    }
    const types = cash
      ? new Map(["collection", "bank_withdrawal", "bank_deposit", "loan_disbursement", "expense", "member_payout", "transaction_reversal", "other"]
          .map((code) => [code, label(code)]))
      : new Map([["savings_deposit", "Savings"], ["share_purchase", "Shares"], ["welfare_contribution", "Welfare"],
          ["withdrawal", "Withdrawal"], ["loan_repayment", "Loan repayment"]]);
    for (const product of products) {
      const code = product.ledgerCode?.toLowerCase();
      if (code) types.set(({ savings: "savings_deposit", shares: "share_purchase" })[code] ?? `${code}_contribution`, product.name);
    }
    const register = cash ? result.register : result;
    const totals = result.totals;
    const displayAmount = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 2 });
    const renderTotal = (title, value) => `<div class="detail-row"><span>${title}</span><strong>${displayAmount.format(number(value))}</strong></div>`;
    const channels = ["cash", "bank", "mobile_money", "payroll_deduction"];
    const rows = register.data ?? [];
    const formatDay = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeZone: "Africa/Kampala" });
    const pageMeta = register.page ?? {};
    panel.innerHTML = `<h2>${cash ? "Cash book" : "Transaction register"}</h2>
      <div class="action-row"><button id="registerPdf" class="button ghost" type="button">Print or save PDF</button>
      <button id="registerExcel" class="button ghost" type="button">Download Excel</button></div>
      <form id="registerFilters" class="form-stack">
        <div class="content-grid loan-grid">
          <label><span>From date</span><input type="date" name="from" value="${escapeHtml(filters.from)}"></label>
          <label><span>To date</span><input type="date" name="to" value="${escapeHtml(filters.to)}"></label>
          <label><span>Member name or number</span><input name="member" maxlength="120" value="${escapeHtml(filters.member)}"></label>
          <label><span>Reference</span><input name="search" maxlength="120" value="${escapeHtml(filters.search)}"></label>
          <label><span>${cash ? "Cash purpose" : "Product or transaction type"}</span><select name="type">
            ${pick("", "All", filters.type || "")}${[...types].map(([code, name]) => pick(code, name, filters.type)).join("")}</select></label>
          ${cash ? `<label><span>Direction</span><select name="direction">
            ${pick("", "All", filters.direction || "")}${pick("in", "Cash received", filters.direction)}${pick("out", "Cash paid out", filters.direction)}</select></label>`
            : `<label><span>Channel</span><select name="channel">${pick("", "All", filters.channel || "")}
              ${channels.map((code) => pick(code, label(code), filters.channel)).join("")}</select></label>`}
        </div><div class="action-row"><button class="button primary" type="submit">Apply filters</button>
          <button id="resetRegister" class="button ghost" type="button">Clear filters</button></div>
        <p id="registerFilterFeedback" role="status" class="message" hidden></p>
      </form>
      ${cash && totals ? `<section aria-label="Cash totals for the period"><h3>Cash totals for the period</h3>
        ${renderTotal("Opening cash", totals.opening)}${renderTotal("Cash received", totals.received)}
        ${renderTotal("Cash paid out", totals.paidOut)}${renderTotal("Closing cash", totals.closing)}
        <p class="muted">Totals cover the selected dates. The entry filters only change the list below.</p></section>` : ""}
      <section aria-label="Register entries"><h3>Entries</h3>
      <p id="registerActionFeedback" class="message" role="status" hidden></p>
      ${rows.length ? rows.map((row) => `<div class="detail-row">
        <span><strong>${escapeHtml(types.get(row.type) || label(row.type))}</strong><br>
          ${cash ? date(row.date) : row.date ? formatDay.format(new Date(row.date)) : "—"}
          ${row.reference ? ` · ${escapeHtml(displayReference(row.reference))}` : ""}
          ${row.memberName ? `<br>${escapeHtml(row.memberName)} · ${escapeHtml(row.membershipNo)}` : ""}
          ${row.memberId && !document.querySelector('[data-view="member-audit"]').hidden
            ? `<br><button class="button ghost" type="button" data-audit-member="${escapeHtml(row.memberId)}">View member audit</button>` : ""}
          ${row.description ? `<br>${escapeHtml(row.description)}` : ""}
          ${row.reversalReference ? `<br>Reversed by ${escapeHtml(displayReference(row.reversalReference))}` : ""}
          ${row.reversalReason ? `<br>Reason: ${escapeHtml(row.reversalReason)}` : ""}
          ${canReverse(row) ? splitReceiptReference(row)
            ? `<br><button class="button ghost" type="button" data-reverse-split-entry="${escapeHtml(row.id)}">Reverse full split receipt</button>`
            : row.entryKind === "loan_repayment"
              ? `<br><button class="button ghost" type="button" data-reverse-loan-repayment="${escapeHtml(row.id)}">Reverse loan repayment</button>`
              : `<br><button class="button ghost" type="button" data-reverse-entry="${escapeHtml(row.id)}">Reverse transaction</button>` : ""}
        </span><span><strong>${cash ? (row.direction === "out" ? "−" : "+") : ""}${displayAmount.format(number(row.amount))}</strong>
          ${cash ? "" : `<br>${escapeHtml(label(row.channel))} · ${escapeHtml(label(row.status))}${row.originalTransactionId ? " · Reversal" : ""}`}</span>
      </div>`).join("") : empty("No entries match these filters.")}
      </section>
      <div class="action-row">
        ${page > 0 ? '<button id="registerPrev" type="button" class="button ghost">Previous entries</button>' : ""}
        ${page + 1 < (pageMeta.totalPages ?? 0) ? '<button id="registerNext" type="button" class="button ghost">Next entries</button>' : ""}
        <span class="muted">${integer.format(pageMeta.totalElements ?? rows.length)} matching entries</span>
      </div>`;
    byId("registerFilters").addEventListener("submit", (event) => {
      event.preventDefault();
      const inputs = Object.fromEntries([...new FormData(event.currentTarget)].filter(([, value]) => String(value).trim()));
      if (inputs.from && inputs.to && inputs.from > inputs.to) {
        showMessage(byId("registerFilterFeedback"), "The start date must be on or before the end date.", "error");
        return;
      }
      go(model.mode, inputs);
    });
    byId("resetRegister").addEventListener("click", () => go(model.mode));
    byId("registerPrev")?.addEventListener("click", () => go(model.mode, filters, page - 1));
    byId("registerNext")?.addEventListener("click", () => go(model.mode, filters, page + 1));
    showMessage(byId("registerActionFeedback"), message, "success");
    const exportRegister = async (format) => {
      const buttons = [byId("registerPdf"), byId("registerExcel")];
      buttons.forEach((button) => { button.disabled = true; });
      try {
        const all = [];
        for (let index = 0; current(); index++) {
          const filtersForPage = new URLSearchParams({ ...filters, page: index, size: 20 });
          const response = await api(`${route}?${filtersForPage}`, { keepEnvelope: !cash });
          if (!current()) return;
          const next = cash ? response.register : response;
          all.push(...(next.data ?? []));
          if (index + 1 >= (next.page?.totalPages ?? 1)) break;
        }
        if (!current()) return;
        const title = cash ? "Cash book" : "Transaction register";
        const summary = [
          ["SACCO", identityDetails().context],
          ["From", filters.from || "All dates"], ["To", filters.to || "All dates"],
          ...Object.entries(filters).filter(([key]) => !["from", "to"].includes(key)).map(([key, value]) => [label(key), value]),
          ["Matching entries", all.length],
        ];
        if (cash && totals) summary.push(["Cash totals cover the date range, regardless of entry filters."],
          ["Opening cash (UGX)", number(totals.opening)], ["Cash received (UGX)", number(totals.received)],
          ["Cash paid out (UGX)", number(totals.paidOut)], ["Closing cash (UGX)", number(totals.closing)]);
        financeReport(format, title, summary,
          ["Date", "Reference", "Type", "Member", "Direction or channel", "Status", "Amount (UGX)", "Description"],
          all.map((row) => [row.date ? (cash ? row.date : formatDay.format(new Date(row.date))) : "",
            displayReference(row.reference), types.get(row.type) || label(row.type), [row.membershipNo, row.memberName].filter(Boolean).join(" · "),
            label(row.direction || row.channel), row.status ? label(row.status) : "", number(row.amount), row.description]));
      } catch (error) {
        if (current()) showMessage(byId("registerActionFeedback"), error.message, "error");
      } finally {
        buttons.forEach((button) => { button.disabled = false; });
      }
    };
    byId("registerPdf").addEventListener("click", () => void exportRegister("pdf"));
    byId("registerExcel").addEventListener("click", () => void exportRegister("xlsx"));
    const entriesById = new Map(rows.map((row) => [row.id, row]));
    panel.querySelectorAll("[data-reverse-split-entry]").forEach((button) => button.addEventListener("click", () => {
      const row = entriesById.get(button.dataset.reverseSplitEntry);
      openSplitCashReversal({
        reference: splitReceiptReference(row),
      }, row.memberName || row.membershipNo || "Member", current,
      (message) => renderTreasurerRegister(message));
    }));
    panel.querySelectorAll("[data-reverse-entry]").forEach((button) => button.addEventListener("click", () => {
      const row = entriesById.get(button.dataset.reverseEntry);
      const external = ["bank", "mobile_money"].includes(row.channel);
      showAccountDialog("Reverse transaction", `
        <p><strong>${escapeHtml(displayReference(row.reference))}</strong> · ${displayAmount.format(number(row.amount))} · ${escapeHtml(row.memberName || row.membershipNo || "")}</p>
        <p>This posts a linked correcting entry and updates the member balance. The original stays in the register.</p>
        ${external ? '<p class="message error">This corrects the SACCO ledger only. It does not refund money through the bank or mobile-money provider. Complete any actual refund separately and reconcile it.</p>' : ""}
        <label><span>Reason for reversal</span><textarea name="reason" required minlength="8" maxlength="240" rows="3"></textarea></label>
        <label><input type="checkbox" required> I confirm that this entry should be reversed.</label>`,
      "Post reversal", async (data, dialogCurrent) => {
        const reason = data.get("reason").trim();
        if (reason.length < 8) throw new Error("Enter a reversal reason of at least eight characters.");
        const result = await api(`/financial-transactions/${encodeURIComponent(row.id)}/reversal`, {
          method: "POST", body: { reason },
        });
        if (!dialogCurrent() || !current()) return;
        byId("accountDialog").close();
        await renderTreasurerRegister(result.reference ? `Reversal posted · ${result.reference}` : "Reversal posted.");
      });
    }));
    panel.querySelectorAll("[data-reverse-loan-repayment]").forEach((button) => button.addEventListener("click", () => {
      const row = entriesById.get(button.dataset.reverseLoanRepayment);
      openLoanRepaymentReversal(row, row.memberName || row.membershipNo || "Member", current,
        (resultMessage) => renderTreasurerRegister(resultMessage));
    }));
    panel.querySelectorAll("[data-audit-member]").forEach((button) => {
      button.addEventListener("click", () => {
        state.auditMemberId = button.dataset.auditMember;
        state.auditFund = "";
        state.auditReturn = null;
        setView("member-audit");
      });
    });
  }

  async function renderMemberPayments() {
    const request = ++operationsRequest;
    const session = state.session;
    const current = () => request === operationsRequest && state.currentView === "payments" && state.session === session;
    const content = byId("workspaceContent");
    const path = "/integrations/mobile-money";
    const networkNames = { mtn: "MTN", airtel: "Airtel" };
    const amountFormat = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 2 });
    const statusDate = new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short", timeZone: "Africa/Kampala" });
    const awaitingProvider = (payment) => ["pending", "initiated", "pending_provider_callback"].includes(payment.status);
    const canCheck = (payment) => awaitingProvider(payment) || ["paid_pending_callback", "pending_approval"].includes(payment.status);
    const descriptions = {
      pending_provider_callback: "Waiting for phone confirmation",
      paid_pending_callback: "Provider confirmed · awaiting posting",
      pending_approval: "Payment received · awaiting approval",
      posted: "Posted to your account",
      reversed: "Reversed in the SACCO ledger · any provider refund is separate",
    };
    content.innerHTML = '<p class="loading">Loading mobile-money payments…</p>';
    try {
      const [options, payments] = await Promise.all([api(`${path}/payment-options`), api(`${path}/payment-requests`)]);
      if (!current()) return;
      const funds = options.funds ?? [];
      const networks = (options.networks ?? []).filter((network) => Object.hasOwn(networkNames, network));
      const loanData = networks.length ? await api("/member-auth/mobile-dashboard").catch(() => null) : null;
      if (!current()) return;
      const loans = (loanData?.loans ?? []).filter((loan) => loan.status === "active" && number(loan.balance) > 0);
      const fundSources = [...new Set(funds.map(({ category }) => category).filter(Boolean))];
      const choices = (items, name, selected = "") => items.map((value) =>
        `<option value="${escapeHtml(value)}"${value === selected ? " selected" : ""}>${escapeHtml(name(value))}</option>`).join("");
      const canPay = networks.length && (fundSources.length || loans.length);
      content.innerHTML = `<div class="content-grid">
        <article class="content-card"><h2>Make a payment</h2>
          ${canPay ? `<form id="memberPaymentForm" class="form-stack">
            <label><span>Mobile network</span><select name="provider" required><option value="">Select network</option>
              ${choices(networks, (value) => networkNames[value])}</select></label>
            <label><span>Mobile-money phone</span><input name="payerPhone" type="tel" autocomplete="tel" maxlength="28" required
              value="${escapeHtml(session.member?.phone ?? "")}"></label>
            <label><span>Pay toward</span><select name="category" required><option value="">Select fund source or loan repayment</option>
              ${choices(fundSources, label)}${loans.length ? '<option value="loan_repayment">Loan repayment</option>' : ""}</select></label>
            <label id="memberPaymentTarget" hidden><span id="memberPaymentTargetLabel">Fund product</span><select name="target" disabled></select></label>
            <p id="memberPaymentLoanBalance" class="muted" hidden></p>
            <label><span>Amount (UGX)</span><input name="amount" type="number" inputmode="decimal" min="0.01" step="0.01" required></label>
            <p class="muted">Approve the payment prompt on your phone. Your mobile-money PIN stays on your phone.</p>
            <button type="submit" class="button primary">Make payment</button>
          </form>` : `<p class="muted">${networks.length ? "No fund products or active loans are available for payment." : "Mobile-money collections are unavailable for your account or SACCO."}</p>
            <button type="button" class="button primary" disabled>Make payment</button>`}
          ${networks.length && !loanData ? '<p class="muted">Loan balances are unavailable. Use Refresh to try again.</p>' : ""}
          <p id="memberPaymentFeedback" class="message" role="status" hidden></p>
        </article>
        <article class="content-card" aria-label="Payment history"><h2>Payment history</h2><div id="memberPaymentHistory"></div></article>
      </div>`;
      const history = new Map(payments.map((payment) => [payment.id, payment]));
      const feedback = byId("memberPaymentFeedback");
      const historyPanel = byId("memberPaymentHistory");
      const busy = new Set();
      function showHistory(page = 0) {
        const size = 15;
        const rows = [...history.values()].sort((a, b) =>
          String(b.requestedAt || b.createdAt || "").localeCompare(String(a.requestedAt || a.createdAt || "")));
        historyPanel.innerHTML = rows.slice(page * size, (page + 1) * size).map((payment) => {
          const date = new Date(payment.requestedAt || payment.createdAt || "");
          const time = Number.isNaN(date.getTime()) ? "" : statusDate.format(date);
          return `<div class="detail-row"><span><strong>${escapeHtml(funds.find((fund) => fund.purpose === payment.purpose)?.name || label(payment.purpose))}</strong>
            <br>${escapeHtml([networkNames[payment.provider] || label(payment.provider), time, payment.externalReference].filter(Boolean).join(" · "))}</span>
            <span><strong>${amountFormat.format(number(payment.amount))}</strong><br>
            ${escapeHtml(descriptions[payment.status] || label(payment.status))}</span>
            ${canCheck(payment) ? `<button class="button ghost" type="button" data-check-member-payment="${escapeHtml(payment.id)}"${busy.has(payment.id) ? " disabled" : ""}>Check status</button>` : ""}
            </div>`;
        }).join("") || empty("No mobile-money payments yet.");
        const controls = document.createElement("div");
        controls.className = "action-row";
        for (const [caption, target, available] of [["Previous payments", page - 1, page > 0],
          ["Next payments", page + 1, (page + 1) * size < rows.length]]) {
          if (!available) continue;
          const button = document.createElement("button");
          button.type = "button";
          button.className = "button ghost";
          button.textContent = caption;
          button.addEventListener("click", () => showHistory(target));
          controls.append(button);
        }
        historyPanel.append(controls);
        historyPanel.querySelectorAll("[data-check-member-payment]").forEach((button) => button.addEventListener("click", async () => {
          const id = button.dataset.checkMemberPayment;
          if (busy.has(id)) return;
          button.disabled = true;
          showMessage(feedback, "");
          try {
            await checkStatus(id);
          } catch (error) {
            if (current()) showMessage(feedback, error.message, "error");
          } finally {
            if (current()) showHistory(page);
          }
        }));
      }
      async function checkStatus(id) {
        if (busy.has(id)) return history.get(id);
        busy.add(id);
        try {
          const payment = await api(`${path}/payment-requests/${encodeURIComponent(id)}/provider-status`);
          if (current()) history.set(id, payment);
          return payment;
        } finally {
          busy.delete(id);
        }
      }
      async function poll(id, remaining = 40) {
        if (!current() || !remaining || !awaitingProvider(history.get(id))) return;
        const previous = history.get(id).status;
        try { await checkStatus(id); } catch { /* A temporary provider error leaves the request pending. */ }
        if (!current()) return;
        if (history.get(id).status !== previous) showHistory();
        if (awaitingProvider(history.get(id))) setTimeout(() => void poll(id, remaining - 1), 3000);
      }
      showHistory();
      const form = byId("memberPaymentForm");
      if (!form) return;
      const fields = form.elements;
      let attempt = null;
      function updateTarget() {
        const isLoan = fields.category.value === "loan_repayment";
        const products = funds.filter(({ category }) => category === fields.category.value);
        fields.target.innerHTML = '<option value="">Select an option</option>' + (isLoan
          ? choices(loans.map(({ id }) => id), (id) => loans.find((loan) => loan.id === id).product || "Loan")
          : choices(products.map(({ purpose }) => purpose), (purpose) => products.find((fund) => fund.purpose === purpose).name));
        byId("memberPaymentTargetLabel").textContent = isLoan ? "Active loan" : "Fund product";
        const selectedCategory = Boolean(fields.category.value);
        byId("memberPaymentTarget").hidden = fields.target.disabled = !selectedCategory;
        fields.target.required = selectedCategory;
        updateLimit();
      }
      function updateLimit() {
        const loan = fields.category.value === "loan_repayment" ? loans.find(({ id }) => id === fields.target.value) : null;
        const share = fields.category.value === "shares" && !!fields.target.value;
        const balance = byId("memberPaymentLoanBalance");
        balance.hidden = !loan && !share;
        balance.textContent = loan ? `Outstanding balance ${amountFormat.format(loan.balance)} · Payment range ${amountFormat.format(Math.min(500, number(loan.balance)))} to ${amountFormat.format(loan.balance)}` : share
          ? (options.shareUnitPrice == null ? "The Chairperson must set the share price."
            : `Enter an exact multiple of ${amountFormat.format(options.shareUnitPrice)}. One share settles per day.`)
          : "";
        if (share || fields.amount.readOnly) fields.amount.value = share ? options.shareUnitPrice ?? "" : "";
        fields.amount.readOnly = false;
        fields.amount.min = share && options.shareUnitPrice != null ? String(options.shareUnitPrice)
          : loan ? String(Math.min(500, number(loan.balance))) : "0.01";
        fields.amount.step = "0.01";
        if (loan) fields.amount.max = loan.balance;
        else fields.amount.removeAttribute("max");
      }
      fields.category.addEventListener("change", updateTarget);
      fields.target.addEventListener("change", updateLimit);
      form.addEventListener("submit", async (event) => {
        event.preventDefault();
        const button = event.submitter;
        if (button.disabled) return;
        showMessage(feedback, "");
        let phone = fields.payerPhone.value.replace(/[\s()-]/g, "");
        if (/^0\d{9}$/.test(phone)) phone = `+256${phone.slice(1)}`;
        if (/^256\d{9}$/.test(phone)) phone = `+${phone}`;
        const provider = fields.provider.value;
        const prefix = phone.slice(4, 6);
        const isLoan = fields.category.value === "loan_repayment";
        const loan = isLoan && loans.find(({ id }) => id === fields.target.value);
        const product = !isLoan && funds.find(({ category, purpose }) => category === fields.category.value && purpose === fields.target.value);
        const amount = fields.amount.value;
        if (product?.category === "shares" && options.shareUnitPrice == null) {
          return showMessage(feedback, "The Chairperson must set the share price.", "error");
        }
        if (product?.category === "shares") {
          const depositMinor = moneyMinorUnits(amount);
          const priceMinor = moneyMinorUnits(options.shareUnitPrice);
          if (depositMinor == null || priceMinor == null || priceMinor <= 0n || depositMinor % priceMinor !== 0n) {
            return showMessage(feedback,
              `A share deposit must be an exact multiple of ${amountFormat.format(options.shareUnitPrice)}. No remainder is allowed.`,
              "error");
          }
        }
        if (loan) {
          const repaymentError = loanRepaymentAmountError(amount, loan.balance);
          if (repaymentError) return showMessage(feedback, repaymentError, "error");
        }
        if (!/^\+256\d{9}$/.test(phone)) return showMessage(feedback, "Enter a valid Ugandan mobile number.", "error");
        if ((provider === "mtn" && ["70", "74", "75"].includes(prefix))
            || (provider === "airtel" && ["76", "77", "78"].includes(prefix))) {
          return showMessage(feedback, "This number appears to use a different network. Check the number and network.", "error");
        }
        if (!networks.includes(provider) || (!loan && !product) || !/^\d{1,16}(?:\.\d{1,2})?$/.test(amount) || number(amount) <= 0) {
          return showMessage(feedback, "Check the network, payment destination, and amount.", "error");
        }
        const body = { provider, payerPhone: phone, amount, purpose: loan ? "loan_repayment" : product.purpose };
        if (loan) body.loanId = loan.id;
        const key = JSON.stringify(body);
        setBusy(button, true, "Sending…");
        try {
          if (!attempt || attempt.key !== key) attempt = { key, reference: crypto.randomUUID() };
          const payment = await api(`${path}/payment-requests`, {
            method: "POST", body: { ...body, externalReference: attempt.reference },
          });
          if (!current()) return;
          history.set(payment.id, payment);
          showHistory();
          fields.amount.value = "";
          attempt = null;
          const status = descriptions[payment.status] || label(payment.status);
          showMessage(feedback, awaitingProvider(payment) ? "Payment request sent. Check your phone." : status,
            awaitingProvider(payment) || payment.status === "posted" ? "success" : "");
          if (awaitingProvider(payment)) setTimeout(() => void poll(payment.id), 3000);
        } catch (error) {
          if (current()) showMessage(feedback, error.code === "PAYMENT_REFERENCE_EXISTS"
            ? "This request already exists. Refresh and check payment history before paying again." : error.message, "error");
        } finally {
          if (current()) setBusy(button, false, "Make payment");
        }
      });
    } catch (error) {
      if (current()) content.innerHTML = empty(error.message);
    }
  }

  async function renderMemberAudit(search = "", searchPage = 0) {
    const request = ++operationsRequest;
    const session = state.session;
    const current = () => request === operationsRequest && state.currentView === "member-audit" && state.session === session;
    const memberId = state.auditMemberId;
    const selectedFund = ["savings", "shares", "welfare", "loan"].includes(state.auditFund) ? state.auditFund : "";
    const content = byId("workspaceContent");
    content.innerHTML = `<article class="content-card">
      ${state.auditReturn ? '<button id="backToMemberRegister" class="button ghost compact" type="button">Back to member register</button>' : ""}
      <form id="auditSearch" class="action-row">
      <label><span>Member name or number</span><input name="search" type="search" required maxlength="100" value="${escapeHtml(search)}"></label>
      <button class="button primary" type="submit">Find member</button>
      </form><div id="auditResults" aria-live="polite"></div></article>`;
    byId("backToMemberRegister")?.addEventListener("click", () => {
      const register = state.auditReturn;
      state.auditMemberId = null;
      state.auditFund = "";
      state.auditReturn = null;
      setView("members");
      if (register) void renderStaffMembers(register.page, register.search, "", register);
    });
    byId("auditSearch").addEventListener("submit", (event) => {
      event.preventDefault();
      const query = new FormData(event.currentTarget).get("search").trim();
      if (!query) return;
      state.auditMemberId = null;
      state.auditFund = "";
      state.auditReturn = null;
      void renderMemberAudit(query);
    });
    const panel = byId("auditResults");
    if (!memberId && !search) return;
    panel.textContent = "Loading…";
    try {
      if (!memberId) {
        const params = new URLSearchParams({ search, page: searchPage, size: 20 });
        const result = await api(`/members?${params}`, { keepEnvelope: true });
        if (!current()) return;
        panel.innerHTML = (result.data ?? []).map((member) => `<div class="detail-row">
          <span>${escapeHtml(member.fullName)} · ${escapeHtml(member.membershipNo)}</span>
          <button class="button ghost" type="button" data-select-member="${escapeHtml(member.id)}">Open audit</button></div>`).join("")
          || empty("No matching members.");
        for (const [caption, page, available] of [["Previous members", searchPage - 1, searchPage > 0],
          ["Next members", searchPage + 1, searchPage + 1 < (result.page?.totalPages ?? 0)]]) {
          if (!available) continue;
          const button = document.createElement("button");
          button.className = "button ghost";
          button.textContent = caption;
          button.addEventListener("click", () => void renderMemberAudit(search, page));
          panel.append(button);
        }
        panel.querySelectorAll("[data-select-member]").forEach((button) => button.addEventListener("click", () => {
          state.auditMemberId = button.dataset.selectMember;
          state.auditFund = "";
          state.auditReturn = null;
          void renderMemberAudit(search);
        }));
        return;
      }
      const path = `/members/${encodeURIComponent(memberId)}`;
      const [statement, balances, loanActivity] = await Promise.all([
        api(`${path}/statement`),
        api(`${path}/fund-balances`),
        selectedFund === "loan" ? loadMemberLoanActivity(memberId) : Promise.resolve(null),
      ]);
      if (current()) showMemberAudit(panel, statement, balances, `${path}/share-register`, selectedFund, loanActivity);
    } catch (error) {
      if (current()) panel.innerHTML = empty(error.message);
    }
  }

  async function loadMemberLoanActivity(memberId) {
    const loans = [];
    let page = 0;
    let totalPages = 1;
    do {
      const params = new URLSearchParams({
        search: memberId, page, size: 100, sort: "createdAt", direction: "desc",
      });
      const result = await api(`/loans?${params}`, { keepEnvelope: true });
      loans.push(...(result.data ?? []).filter((loan) => loan.memberId === memberId));
      totalPages = Math.max(1, Math.trunc(number(result.page?.totalPages) || 1));
      page += 1;
    } while (page < totalPages);

    const repayments = [];
    for (let start = 0; start < loans.length; start += 8) {
      const batch = loans.slice(start, start + 8);
      const rows = await Promise.all(batch.map(async (loan) => ({
        loan,
        rows: await api(`/loans/${encodeURIComponent(loan.id)}/repayments`),
      })));
      for (const group of rows) {
        repayments.push(...group.rows.map((repayment) => ({ loan: group.loan, repayment })));
      }
    }
    return { loans, repayments };
  }

  function showMemberAudit(panel, statement, balances, shareRegisterPath, selectedFund = "", loanActivity = null) {
    const sources = ["savings", "shares", "welfare"];
    const lines = [...(statement.lines ?? [])].reverse();
    const movement = (line, source) => number(line[`${source}Movement`]);
    const auditMoney = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 2 });
    const auditDate = new Intl.DateTimeFormat("en-UG", { day: "numeric", month: "short", year: "numeric", timeZone: "Africa/Kampala" });
    const scale = 100;
    const sum = (entries, source) => entries.reduce((total, line) => total + Math.round(movement(line, source) * scale), 0) / scale;
    const amount = (value) => auditMoney.format(number(value));
    const displayDate = (value) => {
      if (!value) return "—";
      const parsed = new Date(value);
      return Number.isNaN(parsed.getTime()) ? "—" : auditDate.format(parsed);
    };
    const cell = (name, value) => `<div class="detail-row"><span>${escapeHtml(name)}</span><strong>${escapeHtml(value)}</strong></div>`;
    const products = new Map(balances.map((fund) => [fund.fundCode, fund]));
    for (const line of lines) {
      if (line.fundCode && !products.has(line.fundCode)) products.set(line.fundCode, line);
    }
    const entriesFor = (source, code) => lines.filter((line) => movement(line, source) && (line.fundCode || "") === code);
    const uncategorized = balances.filter((fund) => !sources.includes(fund.fundSource));
    const focusedSource = sources.includes(selectedFund) ? selectedFund : "";
    const loanFocused = selectedFund === "loan";
    const visibleSources = focusedSource ? [focusedSource] : (loanFocused ? [] : sources);
    const loans = loanActivity?.loans ?? [];
    const loanRows = [
      ...loans.filter((loan) => loan.disbursedAt).map((loan) => ({
        kind: "disbursement", loan, occurredAt: loan.disbursedAt,
      })),
      ...(loanActivity?.repayments ?? []).map(({ loan, repayment }) => ({
        kind: "repayment", loan, repayment, occurredAt: repayment.receivedAt || repayment.createdAt,
      })),
    ].sort((left, right) => new Date(right.occurredAt || 0) - new Date(left.occurredAt || 0));
    const description = loanFocused
      ? "Loan disbursements and repayment entries for this member. Only posted repayments change the outstanding balance."
      : focusedSource
        ? `${label(focusedSource)} transactions for this member. Reversals remain visible and posted balances are not deleted.`
        : "All posted history. Statement opening balances and product differences are calculated from recorded balances and posted movements. Confirm them against opening records before treating them as verified.";
    panel.innerHTML = `<h2>${escapeHtml(statement.memberName)} · ${escapeHtml(statement.membershipNo)}</h2>
      <p class="muted">${escapeHtml(description)}</p>
      <div class="content-grid">${visibleSources.map((source) => {
        const sourceProducts = [...products.values()].filter((fund) => fund.fundSource === source);
        const other = lines.filter((line) => movement(line, source) && !sourceProducts.some((fund) => fund.fundCode === line.fundCode));
        return `<section class="content-card${selectedFund ? " wide" : ""}"><h3>${label(source)}</h3>
          ${cell("Statement opening balance", amount(statement.openingBalances?.[source]))}
          ${cell("Net posted movement", amount(sum(lines, source)))}
          ${cell("Closing balance", amount(statement.closingBalances?.[source]))}
          ${source === "shares" ? '<button id="openAuditShareRegister" class="button ghost" type="button" aria-controls="auditShareRegister" aria-expanded="false">Open share register</button>' : ""}
          ${sourceProducts.map((fund) => {
            const posted = sum(entriesFor(source, fund.fundCode), source);
            return `<details><summary>${escapeHtml(fund.fundName || fund.fundCode)} · ${fund.balance == null ? "Balance unavailable" : amount(fund.balance)}</summary>
              ${cell("Net posted movement", amount(posted))}
              ${fund.balance == null ? "" : cell("Balance less posted movement", amount(number(fund.balance) - posted))}
              <button class="button ghost" type="button" data-audit-source="${source}" data-audit-product="${escapeHtml(fund.fundCode)}">Show posted entries</button></details>`;
          }).join("")}
          ${other.length ? `<p>Movements without a product in this fund source · ${amount(sum(other, source))}</p>
            <button class="button ghost" type="button" data-audit-source="${source}">Show other movements</button>` : ""}</section>`;
      }).join("")}
      ${loanFocused ? `<section class="content-card wide"><h3>Loan accounts</h3>
        ${cell("Total outstanding balance", amount(loans.reduce((total, loan) => total + number(loan.balance), 0)))}
        <div class="member-audit-loan-list">${loans.map((loan) => `<article class="member-audit-loan">
          <div class="member-audit-loan-heading"><strong>${escapeHtml(loan.product || "Loan")}</strong>
            <span class="pill">${escapeHtml(label(loan.status))}</span></div>
          <div class="detail-list">
            ${cell("Original principal", amount(loan.amount))}
            ${cell("Total payable", amount(loan.totalPayable == null ? loan.amount : loan.totalPayable))}
            ${cell("Paid to date", amount(loan.repaymentTotal))}
            ${cell("Current balance", amount(loan.balance))}
          </div></article>`).join("") || empty("No loan accounts found for this member.")}</div></section>` : ""}
      ${!selectedFund && uncategorized.length ? `<section class="content-card"><h3>Unclassified product balances</h3>
        ${uncategorized.map((fund) => cell(fund.fundName || fund.fundCode, amount(fund.balance))).join("")}</section>` : ""}
      </div>
      <section class="content-card" id="auditShareRegister" aria-label="Member share register" hidden></section>
      <section><div class="action-row"><h3 id="auditEntriesHeading">${loanFocused ? "Loan transactions" : focusedSource ? `${label(focusedSource)} transactions` : "Posted entries"}</h3>
      ${selectedFund ? "" : '<button id="auditAllEntries" class="button ghost" type="button">Show all entries</button>'}</div>
      <div id="auditEntries"></div></section>`;
    function showEntries(rows, heading = "Posted entries", page = 0) {
      byId("auditEntriesHeading").textContent = heading;
      const list = byId("auditEntries");
      list.innerHTML = rows.slice(page * 20, (page + 1) * 20).map((line) => `<div class="detail-row">
        <span><strong>${escapeHtml(line.fundName || label(line.type))}</strong><br>${escapeHtml(line.reference)} ·
        ${displayDate(line.postedAt)}${line.originalTransactionId ? " · Reversal" : ""}</span>
        <span>${sources.filter((source) => movement(line, source)).map((source) => `${label(source)} · ${amount(movement(line, source))}`).join("<br>")
          || amount(line.amount)}</span></div>`).join("") || empty("No posted entries in this selection.");
      for (const [caption, target, available] of [["Previous entries", page - 1, page > 0],
        ["Next entries", page + 1, (page + 1) * 20 < rows.length]]) {
        if (!available) continue;
        const button = document.createElement("button");
        button.className = "button ghost";
        button.textContent = caption;
        button.addEventListener("click", () => showEntries(rows, heading, target));
        list.append(button);
      }
    }
    function showLoanEntries(rows, page = 0) {
      byId("auditEntriesHeading").textContent = "Loan transactions";
      const list = byId("auditEntries");
      list.innerHTML = rows.slice(page * 20, (page + 1) * 20).map((row) => {
        if (row.kind === "disbursement") {
          const reference = row.loan.signedFormReference || loanCode(row.loan);
          return `<div class="detail-row"><span><strong>${escapeHtml(row.loan.product || "Loan")} · Loan disbursed</strong><br>
            ${escapeHtml(reference)} · ${displayDate(row.occurredAt)}</span>
            <span><strong>${escapeHtml(amount(row.loan.amount))}</strong><br>Principal</span></div>`;
        }
        const reversal = Boolean(row.repayment.originalRepaymentId);
        const posted = row.repayment.status === "posted";
        const signedAmount = posted ? `${reversal ? "+" : "−"}${amount(row.repayment.amount)}` : amount(row.repayment.amount);
        return `<div class="detail-row"><span><strong>${escapeHtml(row.loan.product || "Loan")} · ${reversal ? "Repayment reversal" : "Loan repayment"}</strong><br>
          ${escapeHtml(displayReference(row.repayment.receiptNo || row.repayment.reference || row.repayment.id))} · ${displayDate(row.occurredAt)}
          ${row.repayment.reversalReference ? ` · Reversed by ${escapeHtml(displayReference(row.repayment.reversalReference))}` : ""}</span>
          <span><strong>${escapeHtml(signedAmount)}</strong><br>${escapeHtml(label(row.repayment.status))}</span></div>`;
      }).join("") || empty("No loan transactions found for this member.");
      for (const [caption, target, available] of [["Previous transactions", page - 1, page > 0],
        ["Next transactions", page + 1, (page + 1) * 20 < rows.length]]) {
        if (!available) continue;
        const button = document.createElement("button");
        button.className = "button ghost";
        button.textContent = caption;
        button.addEventListener("click", () => showLoanEntries(rows, target));
        list.append(button);
      }
    }
    byId("auditAllEntries")?.addEventListener("click", () => showEntries(lines));
    const shareButton = byId("openAuditShareRegister");
    const sharePanel = byId("auditShareRegister");
    shareButton?.addEventListener("click", () => {
      const opening = sharePanel.hidden;
      sharePanel.hidden = !opening;
      shareButton.textContent = opening ? "Hide share register" : "Open share register";
      shareButton.setAttribute("aria-expanded", String(opening));
      if (opening && !sharePanel.hasChildNodes()) {
        void renderShareRegister(sharePanel, { path: shareRegisterPath });
      }
      if (opening) sharePanel.scrollIntoView({ block: "nearest" });
    });
    panel.querySelectorAll("[data-audit-source]").forEach((button) => button.addEventListener("click", () => {
      const { auditProduct: code, auditSource: source } = button.dataset;
      const rows = code ? entriesFor(source, code) : lines.filter((line) =>
        movement(line, source) && products.get(line.fundCode)?.fundSource !== source);
      showEntries(rows, code ? `Posted entries · ${products.get(code).fundName || code}` : `Other ${source} movements`);
    }));
    if (loanFocused) showLoanEntries(loanRows);
    else if (focusedSource) showEntries(lines.filter((line) => movement(line, focusedSource)), `${label(focusedSource)} transactions`);
    else showEntries(lines);
  }

  async function renderTreasurerAccounting(message = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const current = () => request === operationsRequest && state.currentView === "accounting" && state.session === session;
    const canPost = cashRole("treasurer") && session.permissionIds?.includes("accounting:post");
    content.innerHTML = '<p class="loading">Loading accounting…</p>';
    const [expenses, reconciliation] = await Promise.all([
      optionalApi("/expenses", null), optionalApi("/reconciliation", null)
    ]);
    if (!current()) return;
    const entries = (rows, reference, detail) => rows.slice(0, 25).map((row) => `<div class="detail-row">
      <span>${escapeHtml(reference(row))}<br>${escapeHtml(detail(row))}</span>
      <strong>${money.format(number(row.amount))}</strong></div>`).join("") || empty("No entries.");
    content.innerHTML = `
      <div id="treasurerAccountingFeedback" class="message" role="status" hidden></div>
      ${canPost ? '<div class="action-row"><button id="recordExpense" class="button primary" type="button">Record expense</button><button id="recordBankCash" class="button ghost" type="button">Record cash transfer with bank</button><button id="recordStatementLine" class="button ghost" type="button">Add statement entry</button></div>' : ""}
      <div class="content-grid">
        <article class="content-card"><h2>Recent expenses</h2>${expenses ? entries(expenses, (row) => row.reference, (row) =>
          `${row.description ?? ""} · ${date(row.expenseDate)} · ${label(row.status)}`) : empty("Expenses unavailable.")}</article>
        <article class="content-card wide" id="reconciliationPanel" aria-label="Reconciliation"></article>
      </div>`;
    renderReconciliation(byId("reconciliationPanel"), reconciliation);
    const feedback = byId("treasurerAccountingFeedback");
    showMessage(feedback, message, "success");
    const today = new Date().toLocaleDateString("sv-SE", { timeZone: "Africa/Kampala" });
    const amountField = '<label><span>Amount (UGX)</span><input name="amount" type="number" min="0.01" step="0.01" required></label>';
    const description = '<label><span>Description (optional)</span><input name="description" maxlength="500"></label>';
    const dateInput = (name) => `<label><span>Date on the receipt or statement</span><input name="${name}" type="date" value="${today}" max="${today}" required></label>`;
    const bookChannels = '<option value="bank">Bank</option><option value="mobile_money">Mobile money</option><option value="payroll_deduction">Payroll deduction</option>';
    const channels = (cash) => `<label><span>Channel</span><select name="channel">${cash ? '<option value="cash">Cash</option>' : ""}${bookChannels}</select></label>`;
    const open = (title, fields, path, savedMessage, signed = false) => showAccountDialog(title, fields, "Save record", async (data, dialogCurrent) => {
      const body = Object.fromEntries([...data].map(([key, value]) => [key, value.trim()]));
      const pattern = signed ? /^-?\d{1,16}(?:\.\d{1,2})?$/ : /^\d{1,16}(?:\.\d{1,2})?$/;
      if (!pattern.test(body.amount) || Number(body.amount) === 0) {
        throw new Error(signed ? "Enter a nonzero amount with up to two decimal places." : "Enter a positive amount with up to two decimal places.");
      }
      if (!(body.reference || body.externalReference)) throw new Error("Enter the receipt or statement reference.");
      await api(path, { method: "POST", body });
      if (!dialogCurrent() || !current()) return;
      byId("accountDialog").close();
      await renderTreasurerAccounting(savedMessage);
    });
    byId("recordBankCash")?.addEventListener("click", () => open("Record cash transfer with bank", `
      <label><span>Direction</span><select name="purpose"><option value="bank_withdrawal">Bank to cash on hand</option>
      <option value="bank_deposit">Cash on hand to bank</option></select></label>
      ${amountField}<label><span>Bank reference</span><input name="reference" maxlength="96" required></label>
      ${dateInput("entryDate")}${description}`, "/treasury/cash-entries", "Cash-book transfer recorded."));
    byId("recordStatementLine")?.addEventListener("click", () => open("Add statement entry", `
      ${channels(false)}<label><span>Signed statement amount (UGX)</span><input name="amount" type="number" step="0.01" required></label>
      <label><span>Statement reference</span><input name="externalReference" maxlength="120" required></label>
      ${dateInput("statementDate")}${description}`, "/statement-lines", "Statement entry recorded.", true));
    byId("recordExpense")?.addEventListener("click", async () => {
      try {
        const [accounts, suppliers] = await Promise.all([api("/chart-of-accounts"), optionalApi("/suppliers", [])]);
        if (!current()) return;
        const options = (rows, key) => rows.map((row) => `<option value="${escapeHtml(row[key])}">${escapeHtml(row.name)}</option>`).join("");
        open("Record expense", `
          <label><span>Expense account</span><select name="accountCode" required><option value="">Select an account</option>
          ${options(accounts.filter((account) => account.type === "expense"), "code")}</select></label>
          <label><span>Supplier (optional)</span><select name="supplierId"><option value="">No supplier</option>
          ${options(suppliers.filter((supplier) => supplier.status === "active"), "id")}</select></label>
          ${channels(true)}${amountField}<label><span>Expense receipt reference</span><input name="reference" maxlength="96" required></label>
          ${dateInput("expenseDate")}${description}`, "/expenses", "Expense recorded.");
      } catch (error) {
        if (current()) showMessage(feedback, error.message, "error");
      }
    });
  }

  function financeReport(format, title, summary, columns, rows, options = {}) {
    const name = options.filename || title.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
    const moneyColumns = new Set(options.moneyColumns
      ?? columns.flatMap((column, index) => /\(UGX\)/i.test(column) ? [index] : []));
    if (format === "pdf") {
      const frame = document.createElement("iframe");
      frame.title = title;
      frame.style.cssText = "position:fixed;width:0;height:0;border:0";
      const displayCell = (cell, index) => moneyColumns.has(index) && typeof cell === "number"
        ? money.format(cell) : cell;
      const summaryValue = (key, value) => typeof value === "number"
        ? (/\(UGX\)/i.test(key) ? money.format(value) : integer.format(value)) : value;
      const line = (cells, tag) => `<tr>${cells.map((cell, index) => `<${tag}${moneyColumns.has(index) ? ' class="finance-number"' : ""}>${escapeHtml(displayCell(cell, index))}</${tag}>`).join("")}</tr>`;
      frame.srcdoc = `<!doctype html><html lang="en"><meta charset="utf-8"><title>${escapeHtml(title)}</title>
        <link rel="stylesheet" href="/portal/portal.css?v=20261220-shared-official-dashboard">
        <body class="finance-print${options.wide ? " finance-print-wide" : ""}"><header><p>Tereka Online - Treasury</p>
          <div><h1>${escapeHtml(title)}</h1>${options.subtitle ? `<span>${escapeHtml(options.subtitle)}</span>` : ""}</div></header>
        <dl class="finance-print-summary">${summary.map(([key, value]) => `<div><dt>${escapeHtml(key)}</dt><dd>${escapeHtml(summaryValue(key, value))}</dd></div>`).join("")}</dl>
        <table><thead>${line(columns, "th")}</thead><tbody>${rows.map((row) => line(row, "td")).join("")}</tbody></table>
        <footer class="finance-print-footer">Generated securely from the SACCO portal.</footer></body></html>`;
      frame.addEventListener("load", () => {
        frame.contentWindow.addEventListener("afterprint", () => frame.remove(), { once: true });
        frame.contentWindow.focus();
        frame.contentWindow.print();
      }, { once: true });
      document.body.append(frame);
      return;
    }
    const workbook = financeWorkbook(title, summary, columns, rows, options);
    const link = document.createElement("a");
    link.href = URL.createObjectURL(workbook);
    link.download = `${name}.xlsx`;
    document.body.append(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(link.href), 10000);
  }

  function financeWorkbook(title, summary, columns, rows, options = {}) {
    const workbookType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    const sheetNs = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    const relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    const rels = (type, target) => `<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="${relNs}/${type}" Target="${target}"/></Relationships>`;
    const xml = (value) => escapeHtml(String(value ?? "").replace(/[\x00-\x08\x0b\x0c\x0e-\x1f]/g, ""));
    const columnName = (position) => {
      let value = position;
      let name = "";
      while (value > 0) {
        value -= 1;
        name = String.fromCharCode(65 + (value % 26)) + name;
        value = Math.floor(value / 26);
      }
      return name;
    };
    const sheetName = String(options.sheetName || "Report").replace(/[\\/?*\[\]:]/g, " ").trim().slice(0, 31) || "Report";
    const sheetReference = `'${sheetName.replaceAll("'", "''")}'`;
    const pairCapacity = Math.max(1, Math.floor(Math.max(columns.length, 2) / 2));
    const summaryPairs = Math.max(1, Math.min(Number(options.summaryPairsPerRow) || 2, pairCapacity));
    const summaryRows = [];
    for (let index = 0; index < summary.length; index += summaryPairs) {
      summaryRows.push(summary.slice(index, index + summaryPairs).flatMap(([key, value]) => [key, value ?? ""]));
    }
    const headerRow = summaryRows.length + 3;
    const lastRow = headerRow + rows.length;
    const lastColumn = columnName(Math.max(columns.length, 1));
    const sheetRows = [
      { type: "title", cells: [title] },
      ...summaryRows.map((cells) => ({ type: "summary", cells })),
      { type: "blank", cells: [] },
      { type: "header", cells: columns },
      ...rows.map((cells, index) => ({ type: index % 2 ? "alternate" : "body", cells })),
    ].map(({ type, cells }, rowOffset) => {
      const rowNumber = rowOffset + 1;
      const height = type === "title" ? 32 : type === "header" ? 28 : type === "blank" ? 8 : 20;
      const cellXml = cells.map((cell, columnOffset) => {
        const reference = `${columnName(columnOffset + 1)}${rowNumber}`;
        const numeric = typeof cell === "number" && Number.isFinite(cell);
        let style = 0;
        if (type === "title") style = 1;
        else if (type === "header") style = 2;
        else if (type === "summary") style = columnOffset % 2 === 0 ? 3 : (numeric ? 5 : 4);
        else if (type === "body") style = numeric ? 7 : 6;
        else if (type === "alternate") style = numeric ? 9 : 8;
        return numeric ? `<c r="${reference}" s="${style}"><v>${cell}</v></c>`
          : `<c r="${reference}" s="${style}" t="inlineStr"><is><t xml:space="preserve">${xml(cell)}</t></is></c>`;
      }).join("");
      return `<row r="${rowNumber}" ht="${height}" customHeight="1">${cellXml}</row>`;
    }).join("");
    const widths = columns.map((column, index) => {
      const label = String(column || "");
      const width = /description|exception/i.test(label) ? 44
        : /member name/i.test(label) ? 30
        : /membership|reference/i.test(label) ? 19
        : /eligibility|status|channel|direction/i.test(label) ? 16
        : /\(UGX\)|balance|payout|fee|debit|fund|amount/i.test(label) ? 18 : 22;
      return `<col min="${index + 1}" max="${index + 1}" width="${width}" customWidth="1"/>`;
    }).join("");
    const autoFilter = rows.length ? `<autoFilter ref="A${headerRow}:${lastColumn}${lastRow}"/>` : "";
    const files = {
      "[Content_Types].xml": `<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="${workbookType}.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>`,
      "_rels/.rels": rels("officeDocument", "xl/workbook.xml"),
      "xl/workbook.xml": `<workbook xmlns="${sheetNs}" xmlns:r="${relNs}"><bookViews><workbookView activeTab="0"/></bookViews><sheets><sheet name="${xml(sheetName)}" sheetId="1" r:id="rId1"/></sheets><definedNames><definedName name="_xlnm.Print_Titles" localSheetId="0">${sheetReference}!$${headerRow}:$${headerRow}</definedName></definedNames><calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>`,
      "xl/_rels/workbook.xml.rels": rels("worksheet", "worksheets/sheet1.xml").replace("</Relationships>", `<Relationship Id="rId2" Type="${relNs}/styles" Target="styles.xml"/></Relationships>`),
      "xl/styles.xml": `<styleSheet xmlns="${sheetNs}">
        <numFmts count="1"><numFmt numFmtId="164" formatCode="_(* #,##0_);_(* (#,##0);_(* &quot;-&quot;_);_(@_)"/></numFmts>
        <fonts count="4"><font><sz val="10"/><name val="Helvetica Neue"/></font><font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Helvetica Neue"/></font><font><b/><sz val="16"/><color rgb="FF164E3B"/><name val="Helvetica Neue"/></font><font><b/><sz val="10"/><color rgb="FF164E3B"/><name val="Helvetica Neue"/></font></fonts>
        <fills count="5"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF164E3B"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFE8F2ED"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF5F8F6"/><bgColor indexed="64"/></patternFill></fill></fills>
        <borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left/><right/><top/><bottom style="thin"><color rgb="FFD5E3DB"/></bottom><diagonal/></border></borders>
        <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
        <cellXfs count="10"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
        <xf numFmtId="0" fontId="2" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1"><alignment vertical="center"/></xf>
        <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
        <xf numFmtId="0" fontId="3" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1"><alignment vertical="center"/></xf>
        <xf numFmtId="0" fontId="0" fillId="3" borderId="0" xfId="0" applyFill="1"><alignment vertical="center" wrapText="1"/></xf>
        <xf numFmtId="164" fontId="0" fillId="3" borderId="0" xfId="0" applyFill="1" applyNumberFormat="1"><alignment horizontal="right" vertical="center"/></xf>
        <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"><alignment vertical="center" wrapText="1"/></xf>
        <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyNumberFormat="1"><alignment horizontal="right" vertical="center"/></xf>
        <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1"><alignment vertical="center" wrapText="1"/></xf>
        <xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyNumberFormat="1"><alignment horizontal="right" vertical="center"/></xf></cellXfs>
        <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>`,
      "xl/worksheets/sheet1.xml": `<worksheet xmlns="${sheetNs}"><sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>
        <dimension ref="A1:${lastColumn}${Math.max(lastRow, headerRow)}"/><sheetViews><sheetView showGridLines="0" workbookViewId="0"><pane ySplit="${headerRow}" topLeftCell="A${headerRow + 1}" activePane="bottomLeft" state="frozen"/><selection pane="bottomLeft" activeCell="A${headerRow + 1}" sqref="A${headerRow + 1}"/></sheetView></sheetViews><sheetFormatPr defaultRowHeight="18"/>
        <cols>${widths}</cols><sheetData>${sheetRows}</sheetData>${autoFilter}<mergeCells count="1"><mergeCell ref="A1:${lastColumn}1"/></mergeCells>
        <printOptions horizontalCentered="1"/>
        <pageMargins left="0.35" right="0.35" top="0.45" bottom="0.45" header="0.2" footer="0.2"/>
        <pageSetup paperSize="9" orientation="landscape" fitToWidth="1" fitToHeight="0"/>
        <headerFooter><oddHeader>&amp;LTereka Online&amp;C${xml(title)}</oddHeader><oddFooter>&amp;L${xml(sheetName)}&amp;RPage &amp;P of &amp;N</oddFooter></headerFooter></worksheet>`,
    };
    const encoder = new TextEncoder();
    const parts = [], directory = [];
    let offset = 0, directorySize = 0;
    for (const [path, content] of Object.entries(files)) {
      const filename = encoder.encode(path);
      const data = encoder.encode(content);
      let crc = 0xffffffff;
      for (const byte of data) {
        crc ^= byte;
        for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ (crc & 1 ? 0xedb88320 : 0);
      }
      const local = new DataView(new ArrayBuffer(30));
      const central = new DataView(new ArrayBuffer(46));
      local.setUint32(0, 0x04034b50, true);
      local.setUint16(4, 20, true);
      local.setUint16(12, 33, true);
      local.setUint32(14, crc ^ 0xffffffff, true);
      local.setUint32(18, data.length, true);
      local.setUint32(22, data.length, true);
      local.setUint16(26, filename.length, true);
      central.setUint32(0, 0x02014b50, true);
      central.setUint16(4, 20, true);
      new Uint8Array(central.buffer).set(new Uint8Array(local.buffer, 4, 26), 6);
      central.setUint32(42, offset, true);
      parts.push(local.buffer, filename, data);
      directory.push(central.buffer, filename);
      offset += local.byteLength + filename.length + data.length;
      directorySize += central.byteLength + filename.length;
    }
    const end = new DataView(new ArrayBuffer(22));
    end.setUint32(0, 0x06054b50, true);
    end.setUint16(8, Object.keys(files).length, true);
    end.setUint16(10, Object.keys(files).length, true);
    end.setUint32(12, directorySize, true);
    end.setUint32(16, offset, true);
    return new Blob([...parts, ...directory, end.buffer], { type: workbookType });
  }

  function renderReconciliation(panel, report) {
    const heading = "<h2>Reconciliation</h2>";
    if (!report?.summary) {
      panel.innerHTML = heading + empty("Reconciliation is unavailable for this account. Use Refresh to try again.");
      return;
    }
    const matched = report.matches ?? [];
    const statements = report.unmatchedStatementLines ?? [];
    const ledger = report.unmatchedLedgerLines ?? [];
    const index = (rows, reference) => {
      const groups = new Map();
      for (const row of rows) {
        const key = JSON.stringify([row.tenantId, row.accountCode, reference(row)]);
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(row);
      }
      return (row, ref) => groups.get(JSON.stringify([row.tenantId, row.accountCode, ref])) ?? [];
    };
    const statementIndex = index([...statements, ...matched.map(({ statementLine }) => statementLine)], (row) => row.externalReference);
    const ledgerIndex = index([...ledger, ...matched.map(({ ledgerLine }) => ledgerLine)], (row) => row.reference);
    const amount = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 2 });
    const signedAmount = (row) => amount.format(number(row.amount));
    const issues = (row, reference, sameSide, otherSide, missing) => {
      if (!reference) return "Missing reference";
      const peers = sameSide(row, reference);
      const candidates = otherSide(row, reference);
      const mismatch = candidates.length && !candidates.some((candidate) => number(candidate.amount) === number(row.amount));
      const reasons = [
        peers.filter((peer) => number(peer.amount) === number(row.amount)).length > 1 ? "Possible duplicate" : "",
        mismatch ? "Amount differs from the entry with this reference" : "",
        !candidates.length ? missing : "",
      ].filter(Boolean);
      return reasons.join(" · ") || "Matching entry already paired. Check for repeated references.";
    };
    const views = {
      exceptions: [
        ...statements.map((row) => ({ statement: row, issue: issues(row, row.externalReference, statementIndex, ledgerIndex, "No ledger entry with this reference") })),
        ...ledger.map((row) => ({ ledger: row, issue: issues(row, row.reference, ledgerIndex, statementIndex, "No statement entry with this reference") })),
      ],
      matched: matched.map(({ statementLine, ledgerLine }) => ({ statement: statementLine, ledger: ledgerLine })),
    };
    const { summary } = report;
    const total = (title, count, value) => `<div class="detail-row"><span>${title}</span>
      <strong>${integer.format(count)} · ${amount.format(number(value))}</strong></div>`;
    panel.innerHTML = heading + `<p class="muted">Totals across all dates</p><div class="detail-list">
      ${total("Matched pairs", summary.matched, summary.matchedAmount)}
      ${total("Unmatched statement lines", summary.unmatchedStatementLines, summary.unmatchedStatementAmount)}
      ${total("Unmatched ledger entries", summary.unmatchedLedgerLines, summary.unmatchedLedgerAmount)}
      </div><form id="reconciliationFilters" class="action-row">
        <label><span>Reconciliation view</span><select name="view" aria-label="Reconciliation view"><option value="exceptions">Exceptions to review</option>
          <option value="matched">Matched pairs</option></select></label>
        <label><span>Reference or description</span><input type="search" name="search" maxlength="100"></label>
        <label><span>Reconciliation from date</span><input type="date" name="from"></label>
        <label><span>Reconciliation to date</span><input type="date" name="to"></label>
        <button class="button ghost" type="submit">Apply reconciliation filters</button>
      </form><p id="reconciliationFilterStatus" class="message" role="status" hidden></p>
      <div class="action-row"><button id="reconciliationPdf" class="button ghost" type="button">Print or save PDF</button>
      <button id="reconciliationExcel" class="button ghost" type="button">Download Excel</button></div>
      <div id="reconciliationEntries" aria-live="polite"></div>`;
    const form = byId("reconciliationFilters");
    const list = byId("reconciliationEntries");
    const postedDate = new Intl.DateTimeFormat("en-UG", { day: "numeric", month: "short", year: "numeric", timeZone: "Africa/Kampala" });
    const describe = (title, row, ref, day, details) => `<div class="detail-row">
      <span><strong>${title} · ${escapeHtml(ref || "No reference")}</strong><br>
      ${[day, details, row.description].filter(Boolean).map(escapeHtml).join(" · ")}</span>
      <strong>${signedAmount(row)}</strong></div>`;
    const isoDay = new Intl.DateTimeFormat("sv-SE", { year: "numeric", month: "2-digit", day: "2-digit", timeZone: "Africa/Kampala" });
    const entryDay = ({ statement, ledger }) => statement?.statementDate
      || (ledger?.postedAt ? isoDay.format(new Date(ledger.postedAt)) : "");
    let selected;
    function applyFilters() {
      const data = new FormData(form);
      const query = data.get("search").trim().toLowerCase();
      const from = data.get("from"), to = data.get("to"), view = data.get("view");
      const feedback = byId("reconciliationFilterStatus");
      if (from && to && from > to) {
        showMessage(feedback, "The start date must be on or before the end date.", "error");
        return;
      }
      showMessage(feedback, "");
      const rows = views[view].filter(({ statement, ledger, issue }) =>
        [statement?.externalReference, statement?.description, statement?.channel, ledger?.reference,
          ledger?.description, ledger?.accountName, issue].some((value) => String(value ?? "").toLowerCase().includes(query)))
        .filter((entry) => {
          if (!from && !to) return true;
          const day = entryDay(entry);
          return day && (!from || day >= from) && (!to || day <= to);
        });
      const value = rows.reduce((sum, row) => sum + Math.round(Math.abs(number((row.statement || row.ledger).amount)) * 100), 0) / 100;
      selected = { rows, value, from, to, query, view };
      showPage();
    }
    function showPage(page = 0) {
      const { rows, value } = selected;
      const size = 20;
      list.innerHTML = rows.slice(page * size, (page + 1) * size).map(({ statement, ledger, issue }) => `<section class="meeting-card">
        ${issue ? `<p><strong>${escapeHtml(issue)}</strong></p>` : ""}
        ${statement ? describe("Statement", statement, statement.externalReference, date(statement.statementDate),
          statement.collectionAccount || label(statement.channel)) : ""}
        ${ledger ? describe("Ledger", ledger, ledger.reference, ledger.postedAt ? postedDate.format(new Date(ledger.postedAt)) : "",
          ledger.accountName || ledger.accountCode) : ""}
        </section>`).join("") || empty("No reconciliation entries match this view.");
      const controls = document.createElement("div");
      controls.className = "action-row";
      controls.textContent = `${integer.format(rows.length)} matching reconciliation entries · ${amount.format(value)}`;
      for (const [title, target, available] of [["Previous reconciliation entries", page - 1, page > 0],
        ["Next reconciliation entries", page + 1, (page + 1) * size < rows.length]]) {
        if (!available) continue;
        const button = document.createElement("button");
        button.type = "button";
        button.className = "button ghost";
        button.textContent = title;
        button.addEventListener("click", () => showPage(target));
        controls.append(button);
      }
      list.append(controls);
    }
    function exportReconciliation(format) {
      const { rows, value, from, to, query, view } = selected;
      financeReport(format, view === "matched" ? "Reconciliation matches" : "Reconciliation exceptions",
        [["SACCO", identityDetails().context], ["From", from || "All dates"], ["To", to || "All dates"],
          ["Reference or description", query], ["Matching entries", rows.length], ["Matching amount (UGX)", value]],
        ["Date", "Statement reference", "Statement amount (UGX)", "Ledger reference", "Ledger amount (UGX)", "Exception", "Description"],
        rows.map((entry) => [entryDay(entry), entry.statement?.externalReference, entry.statement ? number(entry.statement.amount) : "",
          entry.ledger?.reference, entry.ledger ? number(entry.ledger.amount) : "", entry.issue,
          [entry.statement?.description, entry.ledger?.description].filter(Boolean).join(" · ")]));
    }
    form.addEventListener("submit", (event) => { event.preventDefault(); applyFilters(); });
    form.elements.view.addEventListener("change", applyFilters);
    byId("reconciliationPdf").addEventListener("click", () => exportReconciliation("pdf"));
    byId("reconciliationExcel").addEventListener("click", () => exportReconciliation("xlsx"));
    applyFilters();
  }

  async function renderTreasurerCollections(message = "") {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === "collections" && state.session === session;
    const paymentPath = "/integrations/mobile-money";
    const canReadCashBook = session.permissionIds?.includes("accounting:view");
    content.innerHTML = '<p class="loading">Loading collections…</p>';
    try {
      const [options, cashBook, payments] = await Promise.all([
        optionalApi(`${paymentPath}/staff-collections/options`, { networks: [], funds: [] }),
        canReadCashBook ? optionalApi("/treasury/cash-entries", null) : null,
        canReadCashBook ? optionalApi(`${paymentPath}/payment-requests`, []) : []
      ]);
      if (!isCurrent()) return;
      content.innerHTML = `
        <div id="collectionFeedback" class="message" role="status" hidden></div>
        <article class="content-card">
          <h2>Receive a member payment</h2>
          <div class="action-row">
            <button class="button primary" type="button" data-collect="deposit">Receive cash deposit</button>
            <button class="button ghost" type="button" data-collect="split">Split cash deposit</button>
            <button class="button ghost" type="button" data-collect="repayment">Receive cash loan repayment</button>
            <button class="button ghost" type="button" data-collect="bank">Record bank deposit slip</button>
            <button class="button ghost" type="button" data-collect="mobile"${options.networks.length ? "" : " disabled"}>Request mobile money</button>
          </div>
          <p class="muted">Cash receipt numbers are generated automatically. For a direct bank payment, record the deposit-slip reference as evidence. Members can also pay online in the app.</p>
          ${options.networks.length ? '<p class="muted">The member authorizes the mobile-money prompt on their phone.</p>'
            : '<p class="muted">Mobile money requires verified collection settings for this SACCO.</p>'}
        </article>
        ${cashBook ? `<article class="content-card"><h2>Cash book</h2><div class="detail-list">
          <div class="detail-row"><span>Cash on hand</span><strong>${money.format(number(cashBook.cashOnHand))}</strong></div>
          <div class="detail-row"><span>Cash received</span><strong>${money.format(number(cashBook.totalIn))}</strong>
            <button type="button" class="button ghost" data-cash-drill="in">View cash received</button></div>
          <div class="detail-row"><span>Cash paid out</span><strong>${money.format(number(cashBook.totalOut))}</strong>
            <button type="button" class="button ghost" data-cash-drill="out">View cash paid out</button></div>
        </div><details class="meeting-card"><summary>Recent cash entries</summary>
          ${(cashBook.entries ?? []).slice(0, 20).map((entry) => `<div class="detail-row">
            <span>${entry.memberName ? `<strong>${escapeHtml(entry.memberName)}</strong><br>` : ""}${escapeHtml(entry.reference || label(entry.purpose))} · ${date(entry.entryDate)}</span>
            <strong>${entry.direction === "out" ? "−" : "+"}${money.format(number(entry.amount))}</strong></div>`).join("") || empty("No cash entries yet.")}
        </details></article>` : ""}
        ${canReadCashBook ? `<article class="content-card"><h2>Recent mobile-money requests</h2>
          ${payments.length ? payments.slice(0, 20).map((payment, index) => `<div class="detail-row">
            <span>${payment.memberName ? `<strong>${escapeHtml(payment.memberName)}</strong><br>` : ""}${escapeHtml(payment.externalReference)}<br>${escapeHtml(label(payment.purpose))}</span>
            <span><strong>${money.format(number(payment.amount))}</strong><br>${escapeHtml(label(payment.status))}</span>
            ${["pending_provider_callback", "paid_pending_callback"].includes(payment.status)
              ? `<button class="button ghost" type="button" data-refresh-collection="${index}">Check status</button>` : ""}
          </div>`).join("") : empty("No mobile-money requests yet.")}</article>` : ""}`;
      const feedback = byId("collectionFeedback");
      showMessage(feedback, message, "success");
      content.querySelectorAll("[data-cash-drill]").forEach((button) => button.addEventListener("click", () => {
        state.register = { mode: "cash", page: 0, filters: { direction: button.dataset.cashDrill } };
        setView("registers");
      }));
      content.querySelectorAll("[data-refresh-collection]").forEach((button) => button.addEventListener("click", async () => {
        const payment = payments[Number(button.dataset.refreshCollection)];
        button.disabled = true;
        try {
          const updated = await api(`${paymentPath}/payment-requests/${encodeURIComponent(payment.id)}/provider-status`);
          if (isCurrent()) await renderTreasurerCollections(`${payment.externalReference} · ${label(updated.status)}`);
        } catch (error) {
          if (isCurrent()) showMessage(feedback, error.message, "error");
        } finally {
          button.disabled = false;
        }
      }));
      content.querySelectorAll("[data-collect]").forEach((button) => button.addEventListener("click", async () => {
        const mode = button.dataset.collect;
        if (mode === "split") {
          openSplitCashDeposit(isCurrent);
          return;
        }
        const mobile = mode === "mobile";
        const bank = mode === "bank";
        const productCollection = mode === "deposit" || bank;
        try {
          const [members, products, sharePrice] = await Promise.all([
            api("/members/names?activeOnly=true"),
            productCollection ? api("/financial-products") : [],
            mode === "deposit" ? api("/financial-transactions/share-price").catch(() => null) : null
          ]);
          if (!isCurrent()) return;
          const contributionTypes = { savings: "savings_deposit", shares: "share_purchase", welfare: "welfare_contribution" };
          const funds = mobile ? options.funds : products.filter((product) => product.status === "active" && product.ledgerCode
              && (!bank || product.productType !== "shares"))
            .map((product) => {
              const code = product.ledgerCode.toLowerCase();
              return { name: product.name, purpose: contributionTypes[code] ?? `${code}_contribution`, category: product.productType };
            });
          const unitPrice = mobile ? options.shareUnitPrice : sharePrice?.unitPrice;
          const selectOptions = (rows) => rows.map(([value, name]) =>
            `<option value="${escapeHtml(value)}">${escapeHtml(name)}</option>`).join("");
          const reference = `SC-${Array.from(crypto.getRandomValues(new Uint8Array(16)),
            (byte) => byte.toString(16).padStart(2, "0")).join("")}`;
          const shareReference = `SHARE-${Array.from(crypto.getRandomValues(new Uint8Array(12)),
            (byte) => byte.toString(16).padStart(2, "0")).join("").toUpperCase()}`;
          const action = mobile ? "Request mobile money" : bank ? "Record bank deposit slip"
            : mode === "deposit" ? "Receive cash deposit" : "Receive cash loan repayment";
          showAccountDialog(action, `
            <label><span>Member</span><select name="memberId" required><option value="">Select a member</option>
            ${selectOptions(members.map(({ id, name }) => [id, name]))}</select></label>
            ${mode !== "repayment" ? `<label><span>Payment for</span><select name="purpose" required><option value="">Select a product</option>
              ${selectOptions(funds.map(({ purpose, name }) => [purpose, name]))}
              ${mobile ? '<option value="loan_repayment">Loan repayment</option>' : ""}</select></label>` : ""}
            <label id="collectionLoanField" hidden><span>Loan and outstanding balance</span><select name="loanId"></select></label>
            <label><span>Amount (UGX)</span><input name="amount" type="number" min="0.01" step="0.01" required></label>
            <p id="collectionAmountHelp" class="muted" hidden></p>
            ${mobile ? `<label><span>Network</span><select name="network" required>${selectOptions(options.networks.map((network) => [network, network === "mtn" ? "MTN" : "Airtel"]))}</select></label>
              <label><span>Mobile-money phone</span><input name="phone" type="tel" required></label>`
              : bank ? `<label><span>Deposit-slip / bank transaction reference</span><input name="externalReference" maxlength="120" required></label>
                  <label><span>Narration (optional)</span><input name="narration" maxlength="240"></label>
                  <p class="muted">The slip reference is evidence, not the SACCO receipt number. A SACCO receipt is issued automatically after another authorised officer approves the payment. Savings and Welfare are recorded here; use the dated share workflow for share purchases.</p>`
                : `<label><span>Narration (optional)</span><input name="narration" maxlength="240"></label>
                  <p class="muted">Record cash only after you have received it. The receipt number will be generated automatically.</p>`}`,
          mobile ? "Send payment prompt" : bank ? "Record for approval" : "Post cash receipt", async (data, dialogCurrent) => {
            const body = Object.fromEntries(data);
            const purpose = mode === "repayment" ? "loan_repayment" : body.purpose;
            const amount = body.amount;
            const selectedFund = funds.find((fund) => fund.purpose === purpose);
            const sharePurchase = selectedFund?.category === "shares";
            if (sharePurchase && unitPrice == null) {
              throw new Error("The Chairperson must set the share price.");
            }
            if (!/^\d{1,16}(?:\.\d{1,2})?$/.test(amount) || Number(amount) <= 0) throw new Error("Enter a positive amount with up to two decimal places.");
            if (purpose === "loan_repayment") {
              const selectedLoan = outstandingLoans.find((loan) => loan.id === body.loanId);
              if (!selectedLoan) throw new Error("Choose an active loan with an outstanding balance.");
              const repaymentError = loanRepaymentAmountError(amount, selectedLoan.balance);
              if (repaymentError) throw new Error(repaymentError);
            }
            const depositMinor = moneyMinorUnits(amount);
            const sharePriceMinor = sharePurchase ? moneyMinorUnits(unitPrice) : null;
            if (sharePurchase && (sharePriceMinor == null || sharePriceMinor <= 0n || depositMinor % sharePriceMinor !== 0n)) {
              throw new Error(`A share deposit must be an exact multiple of ${money.format(number(unitPrice))}. No remainder is allowed.`);
            }
            const shareUnits = sharePurchase ? depositMinor / sharePriceMinor : 0n;
            let result;
            if (mobile) {
              result = await api(`${paymentPath}/staff-collections`, { method: "POST", body: {
                memberId: body.memberId, purpose, loanId: body.loanId || null, amount,
                network: body.network, phone: body.phone.trim(), reference
              } });
            } else if (bank) {
              result = await api("/financial-transactions", { method: "POST", body: {
                memberId: body.memberId, type: purpose, amount, channel: "bank",
                externalReference: body.externalReference.trim(), narration: body.narration.trim()
              } });
            } else if (purpose === "loan_repayment") {
              result = await api(`/loans/${encodeURIComponent(body.loanId)}/repayments`, { method: "POST", body: {
                amount, channel: "cash", narration: body.narration.trim()
              } });
            } else if (sharePurchase) {
              const shareBody = { memberId: body.memberId, purpose, amount };
              const shown = await api("/financial-transactions/share-deposits/quote", {
                method: "POST", body: shareBody,
              });
              const slots = shown.slots ?? [];
              if (shown.purpose !== purpose || BigInt(shown.shareUnits ?? 0) !== shareUnits
                  || BigInt(slots.length) !== shareUnits || moneyMinorUnits(shown.unitPrice) !== sharePriceMinor) {
                throw new Error("The available share dates changed. Preview the deposit again.");
              }
              result = await api("/financial-transactions/share-deposits", { method: "POST", body: {
                ...shareBody, reference: shareReference, quoteToken: shown.quoteToken,
              } });
              result = { ...result, status: "scheduled", scheduledShares: slots.length };
            } else {
              result = await api("/financial-transactions", { method: "POST", body: {
                memberId: body.memberId, type: purpose, amount, channel: "cash", narration: body.narration.trim()
              } });
            }
            if (!dialogCurrent() || !isCurrent()) return;
            byId("accountDialog").close();
            const receipt = result.receiptNo || (!mobile && result.status === "posted" && result.reference
              ? `RCT-${result.reference}` : null);
            const tracking = mobile ? result.externalReference || result.reference : null;
            const outcome = mobile ? "Mobile-money request created"
              : bank ? "Bank deposit recorded for approval"
              : result.status === "scheduled" ? `${integer.format(result.scheduledShares)} shares scheduled`
                : result.status === "posted" ? "Cash receipt posted" : "Cash payment recorded";
            const evidence = bank ? ` · Slip ${body.externalReference.trim()}` : tracking ? ` · ${tracking}` : "";
            await renderTreasurerCollections(`${outcome}${receipt ? ` · ${receipt}` : ""}${evidence}`);
          });
          const dialog = byId("accountDialog");
          const memberField = dialog.querySelector('[name="memberId"]');
          const purposeField = dialog.querySelector('[name="purpose"]');
          const amountField = dialog.querySelector('[name="amount"]');
          const amountHelp = byId("collectionAmountHelp");
          const collectionStatus = dialog.querySelector('[role="status"]');
          const loanField = byId("collectionLoanField");
          const loanSelect = loanField.querySelector("select");
          let loanRequest = 0;
          let outstandingLoans = [];
          const updateAmountRules = () => {
            const isShare = funds.find((fund) => fund.purpose === purposeField?.value)?.category === "shares";
            const forLoan = mode === "repayment" || purposeField?.value === "loan_repayment";
            const loan = forLoan ? outstandingLoans.find((row) => row.id === loanSelect.value) : null;
            if (isShare || amountField.readOnly) amountField.value = isShare ? unitPrice ?? "" : "";
            amountField.readOnly = false;
            amountField.step = "0.01";
            amountField.removeAttribute("max");
            if (isShare) {
              amountField.min = unitPrice == null ? "0.01" : String(unitPrice);
              amountHelp.hidden = false;
              amountHelp.textContent = unitPrice == null ? "The Chairperson must set the share price."
                : `Enter an exact multiple of ${money.format(number(unitPrice))}. One share settles per day from the next available date.`;
              return;
            }
            if (forLoan) {
              amountField.min = String(loan ? Math.min(500, number(loan.balance)) : 500);
              if (loan) amountField.max = String(loan.balance);
              amountHelp.hidden = false;
              amountHelp.textContent = loan
                ? `Pay from ${money.format(Math.min(500, number(loan.balance)))} up to the demanded balance of ${money.format(number(loan.balance))}.`
                : "Loan repayments start at UGX 500. Select a loan to see the demanded balance.";
              return;
            }
            amountField.min = "0.01";
            amountHelp.hidden = true;
            amountHelp.textContent = "";
          };
          const loadLoans = async () => {
            const current = ++loanRequest;
            const forLoan = mode === "repayment" || purposeField?.value === "loan_repayment";
            outstandingLoans = [];
            loanField.hidden = !forLoan;
            loanSelect.required = forLoan;
            loanSelect.disabled = !forLoan;
            loanSelect.innerHTML = '<option value="">Select a member to load loans</option>';
            updateAmountRules();
            if (!forLoan || !memberField.value) return;
            loanSelect.innerHTML = '<option value="">Loading loans…</option>';
            const memberId = memberField.value;
            try {
              const result = await api(`/loans?search=${encodeURIComponent(memberId)}`);
              if (current !== loanRequest || !loanSelect.isConnected) return;
              outstandingLoans = result.filter((loan) => loan.memberId === memberId && loan.status === "active" && number(loan.balance) > 0);
              loanSelect.innerHTML = `<option value="">${outstandingLoans.length ? "Select an outstanding loan" : "No outstanding loans"}</option>
                ${selectOptions(outstandingLoans.map((loan) => [loan.id, `${loan.product} · ${money.format(number(loan.balance))} remaining`]))}`;
              updateAmountRules();
            } catch (error) {
              if (current === loanRequest && loanSelect.isConnected) loanSelect.innerHTML = `<option value="">${escapeHtml(error.message)}</option>`;
            }
          };
          memberField.addEventListener("change", loadLoans);
          loanSelect.addEventListener("change", updateAmountRules);
          amountField.addEventListener("input", () => {
            if (collectionStatus.classList.contains("error")) showMessage(collectionStatus, "");
          });
          purposeField?.addEventListener("change", () => {
            updateAmountRules();
            void loadLoans();
          });
          void loadLoans();
        } catch (error) {
          if (isCurrent()) showMessage(feedback, error.message, "error");
        }
      }));
    } catch (error) {
      if (isCurrent()) content.textContent = error.message;
    }
  }

  function openSplitCashReversal(receipt, memberLabel, isCurrent, onComplete) {
    const reference = receipt.reference;
    const receiptLabel = receipt.receiptNo || `RCT-${reference}`;
    showAccountDialog("Reverse full split receipt", `
      <p><strong>${escapeHtml(displayReference(receiptLabel))}</strong> · ${escapeHtml(memberLabel || "Member")}</p>
      ${receipt.amount == null ? "" : `<p>Original cash received: <strong>${money.format(number(receipt.amount))}</strong></p>`}
      <p>This posts linked correcting entries for every product allocation and cancels share dates that have not posted yet. The original receipt remains in the audit trail.</p>
      <label><span>Reason for reversal</span><textarea name="reason" required minlength="8" maxlength="240" rows="3"></textarea></label>
      <label><input type="checkbox" required> I confirm that the entire split cash receipt should be reversed.</label>`,
    "Post full reversal", async (data, dialogCurrent) => {
      const reason = data.get("reason").trim();
      if (reason.length < 8) throw new Error("Enter a reversal reason of at least eight characters.");
      const result = await api(`/financial-transactions/split-cash-deposits/${encodeURIComponent(reference)}/reversal`, {
        method: "POST", body: { reason },
      });
      if (!dialogCurrent() || !isCurrent()) return;
      byId("accountDialog").close();
      const details = [
        `${integer.format(result.reversedTransactions ?? 0)} posted allocation${number(result.reversedTransactions) === 1 ? "" : "s"} corrected`,
        `${integer.format(result.cancelledShareSlots ?? 0)} future share date${number(result.cancelledShareSlots) === 1 ? "" : "s"} cancelled`,
      ].join(" · ");
      await onComplete(`Split cash receipt reversed · ${displayReference(result.receiptNo || receiptLabel)} · ${details}`);
    });
  }

  function openSplitCashDeposit(isCurrent) {
    const path = "/financial-transactions/split-cash-deposits";
    let memberId = "";
    let products = [];
    let quote = null;
    let searchRevision = 0;
    let optionsRevision = 0;
    let receiptsRevision = 0;
    const reference = shortReference("SPL");
    showAccountDialog("Split cash deposit", `
      <label><span>Search member by name or number</span><input type="search" name="search" maxlength="100"></label>
      <button class="button ghost compact" type="button" data-find-split-member>Find member</button>
      <div data-split-member-list aria-live="polite"></div>
      <p data-split-member-selection class="muted">Select a member</p>
      <section><h3>Recent split cash receipts</h3>
        <p class="muted">A reversal corrects the full receipt; it never deletes the original record.</p>
        <div data-split-receipts aria-live="polite">Select a member to view recent receipts.</div>
      </section>
      <label><span>Cash received (UGX)</span><input name="amount" type="number" min=".01" step=".01" required></label>
      <fieldset><legend>Distribute the cash</legend>
        <p class="muted">Every configured product is shown. Enter amounts only for the products receiving this payment.</p>
        <div data-split-products aria-live="polite">Select a member to load products.</div>
      </fieldset>
      <div data-split-total class="message" role="status" hidden></div>
      <div data-split-quote aria-live="polite"></div>`, "Preview allocation", async (data, dialogCurrent) => {
      if (!memberId) throw new Error("Select a member first.");
      const body = allocationBody();
      const snapshot = JSON.stringify(body);
      if (!quote) {
        const shown = await api(`${path}/quote`, { method: "POST", body });
        if (!dialogCurrent() || !isCurrent() || snapshot !== JSON.stringify(allocationBody())) return;
        quote = shown;
        preview.innerHTML = `<h3>Allocation preview</h3><dl class="detail-list">
          ${(shown.allocations ?? []).map((line) => {
            const slots = line.shareSlots ?? [];
            const schedule = slots.length
              ? `<small>${integer.format(slots.length)} shares at ${money.format(line.unitPrice)} · ${date(slots[0].date)} to ${date(slots.at(-1).date)}</small>`
              : line.category === "loan" ? `<small>Outstanding balance ${money.format(line.maximumAmount)}</small>` : "";
            return `<div class="detail-row"><dt>${escapeHtml(line.name)}${schedule}</dt><dd>${money.format(line.amount)}</dd></div>`;
          }).join("")}
          <div class="detail-row"><dt><strong>Total cash allocated</strong></dt><dd><strong>${money.format(shown.allocated)}</strong></dd></div>
        </dl><p class="muted">Posting is atomic: if one allocation fails, none of the products is credited.</p>`;
        submit.textContent = "Post split cash deposit";
        return;
      }
      const result = await api(path, { method: "POST", body: { ...body, reference, quoteToken: quote.quoteToken } })
        .catch((error) => { if (error.code === "SPLIT_QUOTE_CHANGED") invalidate(); throw error; });
      if (!dialogCurrent() || !isCurrent()) return;
      byId("accountDialog").close();
      await renderTreasurerCollections(`Split cash deposit posted · ${displayReference(result.receiptNo || `RCT-${result.reference}`)}`);
    });
    const form = byId("accountDialog").querySelector("form");
    const preview = form.querySelector("[data-split-quote]");
    const submit = form.querySelector('[type="submit"]');
    const list = form.querySelector("[data-split-member-list]");
    const selection = form.querySelector("[data-split-member-selection]");
    const receiptList = form.querySelector("[data-split-receipts]");
    const productList = form.querySelector("[data-split-products]");
    const totalStatus = form.querySelector("[data-split-total]");
    function invalidate() {
      quote = null;
      preview.replaceChildren();
      submit.textContent = "Preview allocation";
    }
    function allocationBody() {
      const amount = form.elements.amount.value.trim();
      const received = moneyMinorUnits(amount);
      if (received == null || received <= 0n) throw new Error("Enter a positive cash amount with up to two decimal places.");
      const allocations = [];
      let allocated = 0n;
      productList.querySelectorAll("[data-split-allocation]").forEach((input) => {
        const value = input.value.trim();
        if (!value) return;
        const minor = moneyMinorUnits(value);
        if (minor == null || minor <= 0n) throw new Error(`Enter a valid amount for ${input.dataset.productName}.`);
        const product = products.find((row) => row.target === input.dataset.splitAllocation);
        if (product?.category === "loan") {
          const repaymentError = loanRepaymentAmountError(value, product.maximumAmount);
          if (repaymentError) throw new Error(`${product.name}: ${repaymentError}`);
        }
        allocations.push({ target: input.dataset.splitAllocation, amount: value });
        allocated += minor;
      });
      if (!allocations.length) throw new Error("Allocate the cash to at least one product.");
      if (allocated !== received) {
        const difference = received > allocated ? received - allocated : allocated - received;
        const direction = received > allocated ? "still unallocated" : "over-allocated";
        throw new Error(`${money.format(Number(difference) / 100)} is ${direction}. Allocations must equal the cash received.`);
      }
      return { memberId, amount, includeShare: false, allocations };
    }
    function updateTotal() {
      const received = moneyMinorUnits(form.elements.amount.value);
      let allocated = 0n;
      productList.querySelectorAll("[data-split-allocation]").forEach((input) => {
        const value = moneyMinorUnits(input.value);
        if (value != null && value > 0n) allocated += value;
      });
      if (received == null || received <= 0n) {
        showMessage(totalStatus, "Enter the cash received, then distribute it among the products.");
        return;
      }
      const difference = received - allocated;
      const message = difference === 0n
        ? `Fully allocated · ${money.format(Number(allocated) / 100)}`
        : difference > 0n
          ? `${money.format(Number(allocated) / 100)} allocated · ${money.format(Number(difference) / 100)} remaining`
          : `${money.format(Number(allocated) / 100)} allocated · ${money.format(Number(-difference) / 100)} over`;
      showMessage(totalStatus, message, difference === 0n ? "success" : difference < 0n ? "error" : "");
    }
    function renderProducts() {
      productList.innerHTML = products.length ? products.map((product) => {
        const rule = product.unavailableReason
          || (product.category === "shares" && product.unitPrice != null
            ? `Exact multiples of ${money.format(product.unitPrice)}; one share is dated per available day.`
            : product.category === "loan" ? `Minimum ${money.format(Math.min(500, number(product.maximumAmount)))}; maximum ${money.format(product.maximumAmount)} demanded.`
              : "Available for this cash receipt.");
        return `<article class="meeting-card">
          <label><span><strong>${escapeHtml(product.name)}</strong><small>${escapeHtml(label(product.category))} · ${escapeHtml(label(product.status))}</small></span>
            <input type="number" min="${product.category === "loan" ? escapeHtml(Math.min(500, number(product.maximumAmount))) : "0.01"}" step="0.01" ${product.maximumAmount > 0 ? `max="${escapeHtml(product.maximumAmount)}"` : ""}
              aria-label="${escapeHtml(product.name)} allocation (UGX)" data-product-name="${escapeHtml(product.name)}"
              data-split-allocation="${escapeHtml(product.target)}"${product.eligible ? "" : " disabled"}></label>
          <p class="muted">${escapeHtml(rule)}</p>
        </article>`;
      }).join("") : empty("No configured products are available for this member.");
      productList.querySelectorAll("[data-split-allocation]").forEach((input) => input.addEventListener("input", () => {
        invalidate();
        updateTotal();
      }));
      updateTotal();
    }
    async function loadProducts() {
      const revision = ++optionsRevision;
      products = [];
      productList.innerHTML = '<p class="loading">Loading all products…</p>';
      invalidate();
      try {
        const result = await api(`${path}/options?${new URLSearchParams({ memberId })}`);
        if (!form.isConnected || revision !== optionsRevision || !isCurrent()) return;
        products = result.products ?? [];
        renderProducts();
      } catch (error) {
        if (form.isConnected && revision === optionsRevision && isCurrent()) productList.innerHTML = empty(error.message);
      }
    }
    async function loadReceipts() {
      const revision = ++receiptsRevision;
      receiptList.innerHTML = '<p class="loading">Loading recent receipts…</p>';
      try {
        const receipts = await api(`${path}/receipts?${new URLSearchParams({ memberId })}`);
        if (!form.isConnected || revision !== receiptsRevision || !isCurrent()) return;
        const canReverse = cashRole("treasurer") && state.session?.permissionIds?.includes("transactions:create")
          && state.session?.permissionIds?.includes("transactions:approve");
        receiptList.innerHTML = receipts.length ? receipts.map((receipt, index) => `<article class="meeting-card">
          <p><strong>${escapeHtml(displayReference(receipt.receiptNo || `RCT-${receipt.reference}`))}</strong> · ${money.format(number(receipt.amount))}</p>
          <p class="muted">${escapeHtml(date(receipt.createdAt))} · ${escapeHtml(label(receipt.status))}
            ${receipt.reversalReason ? ` · ${escapeHtml(receipt.reversalReason)}` : ""}</p>
          ${canReverse && receipt.status === "posted"
            ? `<button class="button ghost compact" type="button" data-reverse-split-receipt="${index}">Reverse full split receipt</button>` : ""}
        </article>`).join("") : empty("No split cash receipts have been posted for this member.");
        receiptList.querySelectorAll("[data-reverse-split-receipt]").forEach((button) => button.addEventListener("click", () => {
          const receipt = receipts[Number(button.dataset.reverseSplitReceipt)];
          openSplitCashReversal(receipt, selection.textContent, isCurrent,
            (message) => renderTreasurerCollections(message));
        }));
      } catch (error) {
        if (form.isConnected && revision === receiptsRevision && isCurrent()) receiptList.innerHTML = empty(error.message);
      }
    }
    form.elements.amount.addEventListener("input", () => {
      invalidate();
      updateTotal();
    });
    form.querySelector("[data-find-split-member]").addEventListener("click", async () => {
      const search = form.elements.search.value.trim();
      if (!search) return;
      const request = ++searchRevision;
      list.textContent = "Searching…";
      try {
        const result = await api(`/members?${new URLSearchParams({ search, page: 0, size: 15 })}`, { keepEnvelope: true });
        if (!form.isConnected || request !== searchRevision || !isCurrent()) return;
        const members = (result.data ?? []).filter((member) => member.status === "active");
        list.innerHTML = members.map((member, index) => `<button class="button ghost compact" type="button" data-split-member="${index}">
          ${escapeHtml(member.fullName)} · ${escapeHtml(member.membershipNo)}</button>`).join("") || empty("No matching active members.");
        list.querySelectorAll("[data-split-member]").forEach((button) => button.addEventListener("click", () => {
          const member = members[Number(button.dataset.splitMember)];
          memberId = member.id;
          selection.textContent = `${member.fullName} · ${member.membershipNo}`;
          list.replaceChildren();
          void loadProducts();
          void loadReceipts();
        }));
      } catch (error) {
        if (form.isConnected && request === searchRevision && isCurrent()) list.innerHTML = empty(error.message);
      }
    });
    form.elements.search.addEventListener("keydown", (event) => {
      if (event.key !== "Enter") return;
      event.preventDefault();
      form.querySelector("[data-find-split-member]").click();
    });
  }

  async function renderCashClosing() {
    const request = ++operationsRequest;
    const session = state.session;
    const content = byId("workspaceContent");
    const today = new Date().toLocaleDateString("sv-SE", { timeZone: "Africa/Kampala" });
    const day = byId("closingDate")?.value || today;
    const isCurrent = () => request === operationsRequest && state.currentView === "cash-closing" && state.session === session;
    const endpoint = "/treasury/daily-closing";
    content.innerHTML = `<article class="content-card cash-report">
      <label class="cash-date"><span>Closing date</span><input id="closingDate" type="date" required max="${today}" value="${escapeHtml(day)}"></label>
      <div id="closingReport" aria-live="polite"><p class="loading">Loading…</p></div></article>`;
    byId("closingDate").addEventListener("change", renderCashClosing);
    const result = byId("closingReport");
    try {
      const report = await api(`${endpoint}?date=${encodeURIComponent(day)}`);
      if (!isCurrent()) return;
      const count = report.closing;
      const status = !count ? "No count submitted" : report.stale ? "Cash book changed since this count"
        : count.reviewedAt ? "Reviewed" : "Awaiting Chairperson review";
      const metrics = [["Opening cash", report.opening], ["Receipts", report.receipts], ["Payouts", report.payouts], ["Expected closing cash", report.expected]];
      if (count) {
        if (report.stale) metrics.push(["Expected cash at last count", Number(count.opening) + Number(count.receipts) - Number(count.payouts)]);
        metrics.push(["Actual cash counted", count.actual], ["Difference at count", report.variance]);
      }
      const canCount = cashRole("treasurer") && (!count || report.stale || !count.reviewedAt);
      const canReview = cashRole("chairperson") && count && !report.stale && !count.reviewedAt;
      result.innerHTML = `<h2>Cash book for ${escapeHtml(day)}</h2>
        <dl class="detail-list loan-details">${metrics.map(([name, amount]) => `<div class="detail-row"><dt>${name}</dt><dd>${money.format(amount)}</dd></div>`).join("")}</dl>
        <p role="status">${status}</p>${count?.note ? `<p>${escapeHtml(count.note)}</p>` : ""}
        ${canCount ? `<form id="cashCountForm" class="form-stack cash-controls">
          <label><span>Actual cash counted (UGX)</span><input name="actual" type="number" min="0" step="0.01" required></label>
          <label><span>Count note (required for a difference)</span><input name="note" maxlength="500"></label>
          <button class="button primary" type="submit">Submit cash count</button></form>` : ""}
        <div class="action-row cash-controls">${canReview ? '<button id="cashReview" class="button primary" type="button">Mark as reviewed</button>' : ""}
          <button id="cashPrint" class="button ghost" type="button">Print or save PDF</button></div>
        <p id="cashError" class="message error" role="alert" hidden></p>`;
      const save = async (path, body, button) => {
        button.disabled = true;
        try {
          await api(path, { method: "POST", body });
          if (isCurrent()) await renderCashClosing();
        } catch (error) {
          if (isCurrent()) {
            showMessage(byId("cashError"), error.message, "error");
            button.disabled = false;
          }
        }
      };
      byId("cashPrint").addEventListener("click", () => window.print());
      byId("cashCountForm")?.addEventListener("submit", (event) => {
        event.preventDefault();
        const fields = new FormData(event.currentTarget);
        if (!window.confirm(`Submit the UGX ${fields.get("actual")} cash count for ${day}?`)) return;
        void save(endpoint, { date: day, actualCash: String(fields.get("actual")), note: fields.get("note"), ledgerMarker: report.ledgerMarker }, event.submitter);
      });
      byId("cashReview")?.addEventListener("click", (event) => {
        if (!window.confirm(`Mark the cash count for ${day} as reviewed?`)) return;
        void save(`${endpoint}/review`, { date: day, closingId: count.id }, event.currentTarget);
      });
    } catch (error) {
      if (isCurrent()) result.textContent = error.message;
    }
  }

  async function renderOperations(page = 0, search = "", loanView = {}) {
    if (state.kind === "staff" && state.currentView === "loans") {
      return renderStaffLoanRegister(page, search, loanView);
    }
    const request = ++operationsRequest;
    const { currentView: view, session, kind } = state;
    const content = byId("workspaceContent");
    const isCurrent = () => request === operationsRequest && state.currentView === view && state.session === session;
    content.innerHTML = '<p class="loading">Loading…</p>';
    try {
      const [data, funds] = await Promise.all([
        api(kind === "member" ? "/member-auth/mobile-dashboard" : `/loans?page=${page}&size=20`, { keepEnvelope: kind === "staff" }),
        view === "balances" ? api("/member-auth/fund-balances").catch(() => null) : Promise.resolve(null)
      ]);
      if (!isCurrent()) return;
      if (view === "balances") {
        const balances = data.balances ?? {};
        content.innerHTML = renderMemberBalanceCards(balances, memberOutstanding(data), data.shareRegister)
          + renderMemberFundProducts(balances, funds)
          + '<article class="content-card" id="balancesShareRegister" aria-label="Shares and register"></article>';
        void renderShareRegister(byId("balancesShareRegister"), { initial: data.shareRegister });
        return;
      }
      const loans = kind === "member" ? data.loans ?? [] : data.data ?? [];
      content.innerHTML = renderLoanCards(loans, kind === "member");
      if (kind === "member") wireMemberLoanHistory(content, isCurrent);
    } catch (error) {
      if (isCurrent()) content.innerHTML = `<p class="empty-state">${escapeHtml(error.status === 403 ? "Your role does not have access to this view." : error.message)}</p>`;
    }
  }

  async function renderStaffLoanRegister(page = 0, search = "", view = {}) {
    const request = ++operationsRequest;
    const session = state.session;
    const isCurrent = () => request === operationsRequest && state.currentView === "loans"
      && state.kind === "staff" && state.session === session;
    const content = byId("workspaceContent");
    const requestedPage = Math.max(0, Math.trunc(number(page)));
    const allowedPageSizes = [20, 50, 100];
    const allowedSorts = ["balance", "amount", "disbursedAt", "monthlyInstallment", "createdAt"];
    const size = allowedPageSizes.includes(number(view.size)) ? number(view.size) : 20;
    const sort = allowedSorts.includes(view.sort) ? view.sort : "balance";
    const direction = ["asc", "desc"].includes(view.direction) ? view.direction : "desc";
    const registerStatus = view.status === "closed" ? "closed" : "active";
    const apiStatus = registerStatus === "closed" ? "paid" : "open";
    const registerLabel = registerStatus === "closed" ? "closed" : "active";
    const viewState = { size, sort, direction, status: registerStatus };
    const params = new URLSearchParams({
      status: apiStatus,
      page: String(requestedPage),
      size: String(size),
      sort,
      direction,
    });
    if (search) params.set("search", search);
    content.innerHTML = `<p class="loading">Loading ${registerLabel} loans…</p>`;
    try {
      const [result, portfolio] = await Promise.all([
        api(`/loans?${params}`, { keepEnvelope: true }),
        registerStatus === "active" ? api("/loans/portfolio-summary").catch(() => null) : Promise.resolve(null),
      ]);
      if (!isCurrent()) return;
      const loans = result.data ?? [];
      const pageMeta = result.page ?? {};
      const totalPages = Math.max(0, Math.trunc(number(pageMeta.totalPages)));
      const currentPage = totalPages
        ? Math.min(totalPages - 1, Math.max(0, Math.trunc(pageMeta.number == null ? requestedPage : number(pageMeta.number))))
        : 0;
      if (totalPages && requestedPage >= totalPages) {
        return renderStaffLoanRegister(totalPages - 1, search, viewState);
      }
      const effectiveSize = Math.max(1, Math.trunc(number(pageMeta.size) || size));
      const hasTotal = pageMeta.totalElements != null && Number.isFinite(Number(pageMeta.totalElements));
      const totalElements = hasTotal ? Math.max(0, Math.trunc(number(pageMeta.totalElements))) : loans.length;
      const firstLoan = loans.length ? currentPage * effectiveSize + 1 : 0;
      const lastLoan = loans.length ? firstLoan + loans.length - 1 : 0;
      const resultSummary = hasTotal
        ? (loans.length
            ? `${integer.format(firstLoan)}–${integer.format(lastLoan)} of ${integer.format(totalElements)} ${registerLabel} loans`
            : `0 ${registerLabel} loans`)
        : `${integer.format(loans.length)} ${registerLabel} loan${loans.length === 1 ? "" : "s"} on this page`;
      const pageSummary = totalPages
        ? `Page ${integer.format(currentPage + 1)} of ${integer.format(totalPages)}`
        : "No pages";
      const selected = (value, current) => value === current ? " selected" : "";
      const formatLoanDate = (value) => {
        if (!value) return "—";
        const raw = String(value);
        const parsed = new Date(/^\d{4}-\d{2}-\d{2}$/.test(raw) ? `${raw}T12:00:00Z` : raw);
        return Number.isNaN(parsed.getTime()) ? raw : new Intl.DateTimeFormat("en-UG", {
          day: "numeric", month: "short", year: "numeric", timeZone: "Africa/Kampala",
        }).format(parsed);
      };
      const detail = (name, value) => `<div class="detail-row"><dt>${escapeHtml(name)}</dt><dd>${escapeHtml(value)}</dd></div>`;
      const loanRow = (loan) => {
        const principal = number(loan.amount ?? loan.principal);
        const balance = number(loan.balance ?? loan.outstanding);
        const totalPayable = number(loan.totalPayable) || principal;
        const paid = Math.max(number(loan.repaymentTotal), Math.max(0, totalPayable - balance));
        const progress = totalPayable > 0 ? Math.min(100, Math.max(0, Math.round((paid / totalPayable) * 100))) : 0;
        const arrears = number(loan.arrearsAmount);
        const status = String(loan.status || "active").toLowerCase();
        const memberName = loan.memberName || loan.memberId || "Member unavailable";
        const memberReference = [loanCode(loan), loan.membershipNo, loan.product].filter(Boolean).join(" · ");
        const interest = number(loan.interestAmount);
        const rate = number(loan.interestRate);
        const interestLabel = rate ? `${money.format(interest)} (${rate}%)` : money.format(interest);
        const instalments = loan.scheduledInstallments
          ? `${integer.format(number(loan.paidInstallments))} of ${integer.format(number(loan.scheduledInstallments))} paid`
          : "Schedule not generated";
        const arrearsLabel = arrears > 0
          ? `${money.format(arrears)}${number(loan.oldestArrearsDays) ? ` · ${integer.format(number(loan.oldestArrearsDays))} days` : ""}`
          : "None";
        const dueOrClosedDate = registerStatus === "closed"
          ? formatLoanDate(loan.updatedAt || loan.disbursedAt)
          : formatLoanDate(loan.nextDueDate);
        return `<tr>
          <td data-label="Member"><span class="loan-member-cell"><strong>${escapeHtml(memberName)}</strong>
            <small>${escapeHtml(memberReference || "Membership number unavailable")}</small></span></td>
          <td data-label="Loan principal"><strong>${escapeHtml(money.format(principal))}</strong></td>
          <td data-label="Paid"><strong>${escapeHtml(money.format(paid))}</strong>
            <progress max="100" value="${progress}" aria-label="${escapeHtml(`Repayment progress for ${memberName}`)}">${progress}%</progress></td>
          <td data-label="Balance"><strong>${escapeHtml(money.format(balance))}</strong></td>
          <td data-label="Monthly instalment">${escapeHtml(money.format(number(loan.monthlyInstallment)))}</td>
          <td data-label="${registerStatus === "closed" ? "Closed on" : "Next due"}"><strong>${escapeHtml(dueOrClosedDate)}</strong>
            ${registerStatus === "active" && arrears > 0 ? `<small class="loan-arrears">${escapeHtml(`${money.format(arrears)} in arrears`)}</small>` : ""}</td>
          <td data-label="Status"><span class="pill ${status === "overdue" ? "warning" : "active"}">${escapeHtml(label(status))}</span></td>
          <td data-label="More"><details class="loan-register-details"><summary>Details</summary>
            <dl class="detail-list loan-details">
              ${detail("Product", loan.product || "—")}
              ${detail("Loan code", loanCode(loan))}
              ${detail("Total payable", money.format(totalPayable))}
              ${detail("Interest", interestLabel)}
              ${detail("Charges", money.format(number(loan.chargeFee)))}
              ${detail("Repayment term", loan.repaymentMonths ? `${integer.format(number(loan.repaymentMonths))} months` : "—")}
              ${detail("Instalments", instalments)}
              ${detail("Arrears", arrearsLabel)}
              ${detail("Disbursed", formatLoanDate(loan.disbursedAt))}
              ${registerStatus === "closed" ? detail("Closed", formatLoanDate(loan.updatedAt)) : ""}
              ${detail("Purpose", loan.purpose || "—")}
              ${detail("Channel", label(loan.channel))}
            </dl></details></td>
        </tr>`;
      };
      const canRecord = cashRole("treasurer") && session.permissionIds?.includes("loans:create");
      const portfolioCards = registerStatus === "closed"
        ? `<section class="metric-grid loan-portfolio-metrics" aria-label="Closed loan register summary">
          <article class="metric-card"><span>Closed loans</span><strong>${integer.format(totalElements)}</strong><small>Fully repaid loan accounts</small></article>
        </section>`
        : portfolio ? `<section class="metric-grid loan-portfolio-metrics" aria-label="Active loan portfolio summary">
        <article class="metric-card"><span>Active loans</span><strong>${integer.format(number(portfolio.openCount))}</strong><small>Loans with an open balance</small></article>
        <article class="metric-card"><span>Principal issued</span><strong>${escapeHtml(money.format(number(portfolio.disbursedOpen)))}</strong><small>Original principal for active loans</small></article>
        <article class="metric-card metric-balance"><span>Outstanding balance</span><strong>${escapeHtml(money.format(number(portfolio.outstandingOpen)))}</strong><small>Still expected from members</small></article>
        <article class="metric-card"><span>Loans in arrears</span><strong>${integer.format(number(portfolio.arrearsCount))}</strong><small>${escapeHtml(money.format(number(portfolio.arrearsAmount)))} overdue</small></article>
      </section>` : '<p class="message warning">Portfolio totals are temporarily unavailable. The active loans remain available below.</p>';
      content.innerHTML = `${portfolioCards}<article class="content-card wide loan-register-card">
        <div class="card-heading"><div><h2>Loan register</h2><p class="muted">${registerStatus === "closed"
          ? "Fully repaid member loans." : "Members with active or overdue loan balances."}</p></div>
          ${canRecord ? '<button id="recordSignedLoan" class="button primary" type="button">Record signed paid loan</button>' : ""}</div>
        <div id="loanCaptureFeedback" class="message" role="status" hidden></div>
        <form id="staffLoanSearch" class="loan-register-controls">
          <label><span>Find a loan</span><input name="search" type="search" value="${escapeHtml(search)}" placeholder="Member name, number or product"></label>
          <label><span>Loan status</span><select id="staffLoanStatus" name="status">
            <option value="active"${selected("active", registerStatus)}>Active loans</option>
            <option value="closed"${selected("closed", registerStatus)}>Closed loans</option>
          </select></label>
          <label><span>Sort by</span><select name="sort">
            <option value="balance"${selected("balance", sort)}>Outstanding balance</option>
            <option value="amount"${selected("amount", sort)}>Loan principal</option>
            <option value="disbursedAt"${selected("disbursedAt", sort)}>Disbursement date</option>
            <option value="monthlyInstallment"${selected("monthlyInstallment", sort)}>Monthly instalment</option>
            <option value="createdAt"${selected("createdAt", sort)}>Date recorded</option>
          </select></label>
          <label><span>Order</span><select name="direction">
            <option value="desc"${selected("desc", direction)}>Highest or newest first</option>
            <option value="asc"${selected("asc", direction)}>Lowest or oldest first</option>
          </select></label>
          <label><span>Loans per page</span><select name="size">
            ${allowedPageSizes.map((value) => `<option value="${value}"${value === size ? " selected" : ""}>${value}</option>`).join("")}
          </select></label>
          <button class="button ghost" type="submit">Search</button>
        </form>
        <div class="loan-register-summary" role="status" aria-live="polite"><strong>${resultSummary}</strong><span>${pageSummary}</span></div>
        ${loans.length ? `<div class="table-wrap"><table class="active-loan-table" aria-label="Members with ${registerLabel} loans">
          <thead><tr><th scope="col">Member</th><th scope="col">Loan principal</th><th scope="col">Paid</th><th scope="col">Balance</th>
            <th scope="col">Monthly instalment</th><th scope="col">${registerStatus === "closed" ? "Closed on" : "Next due"}</th><th scope="col">Status</th><th scope="col">More</th></tr></thead>
          <tbody>${loans.map(loanRow).join("")}</tbody></table></div>` : empty(`No ${registerLabel} loans to display.`)}
        ${totalPages > 1 ? `<nav class="loan-register-pager" aria-label="${label(registerStatus)} loan register pages">
          <div class="loan-register-page-buttons">
            <button id="firstStaffLoans" class="button ghost compact" type="button"${currentPage === 0 ? " disabled" : ""}>First page</button>
            <button id="previousStaffLoans" class="button ghost compact" type="button"${currentPage === 0 ? " disabled" : ""}>Previous page</button>
            <button id="nextStaffLoans" class="button ghost compact" type="button"${currentPage + 1 >= totalPages ? " disabled" : ""}>Next page</button>
            <button id="lastStaffLoans" class="button ghost compact" type="button"${currentPage + 1 >= totalPages ? " disabled" : ""}>Last page</button>
          </div>
          <form id="staffLoanPageJump" class="loan-page-jump">
            <label><span>Go to page</span><input name="page" type="number" min="1" max="${totalPages}" value="${currentPage + 1}" inputmode="numeric" required></label>
            <button class="button ghost compact" type="submit">Go</button>
          </form>
        </nav>` : ""}</article>`;
      byId("staffLoanSearch").addEventListener("submit", (event) => {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        void renderStaffLoanRegister(0, String(data.get("search") ?? "").trim(), {
          size: number(data.get("size")),
          sort: String(data.get("sort") ?? ""),
          direction: String(data.get("direction") ?? ""),
          status: String(data.get("status") ?? "active"),
        });
      });
      byId("staffLoanStatus")?.addEventListener("change", (event) => {
        const data = new FormData(event.currentTarget.form);
        void renderStaffLoanRegister(0, String(data.get("search") ?? "").trim(), {
          size: number(data.get("size")),
          sort: String(data.get("sort") ?? ""),
          direction: String(data.get("direction") ?? ""),
          status: String(data.get("status") ?? "active"),
        });
      });
      byId("firstStaffLoans")?.addEventListener("click", () => void renderStaffLoanRegister(0, search, viewState));
      byId("previousStaffLoans")?.addEventListener("click", () => void renderStaffLoanRegister(currentPage - 1, search, viewState));
      byId("nextStaffLoans")?.addEventListener("click", () => void renderStaffLoanRegister(currentPage + 1, search, viewState));
      byId("lastStaffLoans")?.addEventListener("click", () => void renderStaffLoanRegister(totalPages - 1, search, viewState));
      byId("staffLoanPageJump")?.addEventListener("submit", (event) => {
        event.preventDefault();
        const target = Math.min(totalPages, Math.max(1, Math.trunc(number(new FormData(event.currentTarget).get("page"))))) - 1;
        void renderStaffLoanRegister(target, search, viewState);
      });
      byId("recordSignedLoan")?.addEventListener("click", () => void openSignedTreasurerLoan(isCurrent));
    } catch (error) {
      if (isCurrent()) {
        const message = error.status === 403 ? `Your role does not have access to ${registerLabel} loans.` : error.message;
        content.innerHTML = `<article class="content-card"><h2>Loan register unavailable</h2>
          <p class="message error">${escapeHtml(message)}</p><button id="retryStaffLoans" class="button ghost" type="button">Retry</button></article>`;
        byId("retryStaffLoans")?.addEventListener("click", () => void renderStaffLoanRegister(requestedPage, search, viewState));
      }
    }
  }

  function renderLoanCards(loans, memberView = false) {
    const field = (name, value) => `<div class="detail-row"><dt>${name}</dt><dd>${escapeHtml(value)}</dd></div>`;
    const formatter = new Intl.DateTimeFormat("en-UG", { day: "numeric", month: "short", year: "numeric", timeZone: "Africa/Kampala" });
    return loans.length ? `<div class="content-grid loan-grid">${loans.map((loan) => {
      const loanDate = loan.disbursedAt || loan.createdAt;
      const parsed = new Date(loanDate);
      const formatted = loanDate && !Number.isNaN(parsed.getTime()) ? formatter.format(parsed) : "—";
      return `<article class="content-card"><div class="card-heading"><div><h2>${escapeHtml(loan.product ?? "Loan")}</h2><small>${escapeHtml(loanCode(loan))}</small></div><span class="pill">${escapeHtml(loan.status ?? "")}</span></div>
        <dl class="detail-list loan-details">${field("Loan code", loanCode(loan))}${field(loan.disbursedAt ? "Disbursed on" : "Recorded on", formatted)}
          ${field("Loan amount", money.format(loan.amount ?? loan.principal ?? 0))}
          ${field("Balance", money.format(loan.balance ?? loan.outstanding ?? loan.loanBalance ?? 0))}</dl>
        ${memberView ? `<button class="button ghost" type="button" data-member-loan-history="${escapeHtml(loan.id)}">View payment history</button>
          <div data-member-loan-history-panel="${escapeHtml(loan.id)}" aria-live="polite" hidden></div>` : ""}</article>`;
    }).join("")}</div>` : '<p class="empty-state">No loans to display.</p>';
  }

  function wireMemberLoanHistory(container, isCurrent) {
    container.querySelectorAll("[data-member-loan-history]").forEach((button) => button.addEventListener("click", async () => {
      const loanId = button.dataset.memberLoanHistory;
      const panel = container.querySelector(`[data-member-loan-history-panel="${CSS.escape(loanId)}"]`);
      if (!panel) return;
      if (panel.dataset.loaded === "true") {
        panel.hidden = !panel.hidden;
        button.textContent = panel.hidden ? "View payment history" : "Hide payment history";
        return;
      }
      panel.hidden = false;
      panel.innerHTML = '<p class="loading">Loading payment history…</p>';
      button.disabled = true;
      try {
        const rows = await api(`/member-auth/loans/${encodeURIComponent(loanId)}/repayments`);
        if (!isCurrent() || !panel.isConnected) return;
        const field = (name, value) => `<div class="detail-row"><dt>${name}</dt><dd>${escapeHtml(value)}</dd></div>`;
        panel.innerHTML = rows.length ? `<div class="statement-list">${rows.map((row) => {
          const reversal = Boolean(row.originalRepaymentId);
          const reversed = !reversal && Boolean(row.reversalReference);
          const status = reversal ? "Reversal posted" : reversed ? "Reversed" : "Posted";
          const amount = `${reversal ? "−" : "+"}${money.format(number(row.amount))}`;
          return `<details class="statement-entry"><summary><span><strong>${escapeHtml(status)}</strong><small>${escapeHtml(date(row.paidAt))}</small></span>
            <span class="statement-amount"><strong>${escapeHtml(amount)}</strong><small>${escapeHtml(label(row.channel))}</small></span></summary>
            <dl class="detail-list loan-details">${field("Reference", displayReference(row.reference) || "—")}${field("Status", status)}
              ${row.reversalReference ? field("Reversed by", displayReference(row.reversalReference)) : ""}
              ${row.originalRepaymentId ? field("Original repayment", row.originalRepaymentId) : ""}
              ${row.reversalReason ? field("Reversal reason", row.reversalReason) : ""}
              ${row.narration ? field("Description", row.narration) : ""}</dl></details>`;
        }).join("")}</div>` : '<p class="empty-state">No posted repayments yet.</p>';
        panel.dataset.loaded = "true";
        button.textContent = "Hide payment history";
      } catch (error) {
        if (isCurrent() && panel.isConnected) panel.textContent = error.message;
      } finally {
        if (button.isConnected) button.disabled = false;
      }
    }));
  }

  async function openSignedTreasurerLoan(isCurrent) {
    if (!isCurrent()) return;
    let loanProducts;
    try {
      loanProducts = await api("/loans/products");
    } catch (error) {
      if (isCurrent()) showMessage(byId("loanCaptureFeedback"), `Could not load loan products. ${error.message}`, "error");
      return;
    }
    if (!isCurrent()) return;
    if (!Array.isArray(loanProducts) || !loanProducts.length) {
      showMessage(byId("loanCaptureFeedback"), "No active loan product is available. Ask the Chairperson to add one under Settings, Loan products.", "error");
      return;
    }
    let borrower = null;
    const guarantors = new Map();
    const searchFields = (kind, title) => `
      <section class="loan-member-picker" data-loan-picker="${kind}" aria-label="${title}">
        <label><span>${title}</span><input type="search" autocomplete="off" maxlength="100" placeholder="Name or membership number"></label>
        <div class="loan-picker-results" aria-live="polite"></div>
      </section>`;
    const today = new Date().toLocaleDateString("sv-SE", { timeZone: "Africa/Kampala" });
    showAccountDialog("Record signed paid loan", `
      ${searchFields("borrower", "Search borrower")}
      <div id="signedLoanBorrower" aria-live="polite"></div>
      <label><span>Loan product</span><select name="product">${loanProducts.map((product) =>
        `<option value="${escapeHtml(product.id)}">${escapeHtml(product.name)}</option>`).join("")}</select></label>
      <label><span>Amount (UGX)</span><input type="number" name="amount" min="0.01" step="0.01" required></label>
      <label><span>Repayment months</span><input type="number" name="repaymentMonths" min="1" step="1" required></label>
      <label><span>Loan purpose</span><input name="purpose" required></label>
      <label><span>Signed form reference</span><input name="signedFormReference" maxlength="128" required></label>
      <label><span>Actual disbursement date</span><input type="date" name="signedDisbursementOn" max="${today}" required></label>
      <label><span>Signing official</span><select name="paperSignerOffice"><option value="chairperson">Chairperson</option>
        <option value="secretary">Secretary</option><option value="vice-chairperson">Vice Chairperson</option></select></label>
      <label><span>Channel already used</span><select name="paidChannel"><option value="cash">Cash</option><option value="bank">Bank</option><option value="mobile_money">Mobile money</option></select></label>
      ${searchFields("guarantor", "Search guarantors who signed")}
      <div id="signedLoanGuarantors" class="loan-picker-results" aria-live="polite"></div>
      <label class="check-row"><input name="eligibility" type="checkbox" required> Treasurer signed the eligibility check.</label>
      <p class="muted">Use the signed paper form for a loan already paid out. The SACCO’s configured interest and charge apply.</p>`,
    "Record paid loan", async (data, dialogCurrent) => {
      const { eligibility, ...fields } = Object.fromEntries(data);
      if (!borrower) throw new Error("Search for and select the borrower.");
      fields.purpose = fields.purpose.trim();
      fields.signedFormReference = fields.signedFormReference.trim();
      if (!fields.purpose || !fields.signedFormReference) throw new Error("Enter the purpose and signed form reference.");
      await api("/loans", { method: "POST", body: {
        ...fields, memberId: borrower.memberId, applicationSource: "staff_recorded_paid_form",
        treasurerConfirmedEligibility: Boolean(eligibility), guarantorMemberIds: [...guarantors.keys()]
      } });
      if (!dialogCurrent() || !isCurrent()) return;
      byId("accountDialog").close();
      await renderOperations();
      if (state.currentView === "loans" && byId("loanCaptureFeedback")) {
        showMessage(byId("loanCaptureFeedback"), "Signed loan recorded.", "success");
      }
    });
    const dialog = byId("accountDialog");
    const selectedBorrower = byId("signedLoanBorrower");
    const selectedGuarantors = byId("signedLoanGuarantors");
    const memberLabel = (member) => escapeHtml(`${member.fullName} · ${member.membershipNo}`);
    const exposure = (member) => {
      const metric = (key, title) => `<div><dt>${title}</dt><dd>${member[key] == null ? "Unavailable" : money.format(number(member[key]))}</dd></div>`;
      return `<dl class="loan-exposure">
        ${metric("savingsBalance", "Savings")}${metric("sharesBalance", "Shares")}
      </dl><strong class="loan-liabilities-heading">Liabilities</strong><dl class="loan-exposure">
        ${metric("openLoanBalance", "Own loan balance")}${metric("committedGuarantees", "Existing guarantees")}
      </dl>`;
    };
    const renderSelection = () => {
      selectedBorrower.innerHTML = borrower ? `<p><strong>Borrower</strong> · ${memberLabel(borrower)}</p>` : "";
      selectedGuarantors.innerHTML = guarantors.size ? `<strong>Selected guarantors</strong>
        ${[...guarantors.values()].map((member) => `<article class="loan-picker-item">
          <strong>${memberLabel(member)}</strong>${exposure(member)}
          <button class="button ghost" type="button" data-remove-guarantor="${escapeHtml(member.memberId)}"
            aria-label="Remove ${escapeHtml(member.fullName)}">Remove</button></article>`).join("")}` : "";
    };
    function bindPicker(kind, choose) {
      const picker = dialog.querySelector(`[data-loan-picker="${kind}"]`);
      const input = picker.querySelector("input");
      const results = picker.querySelector(".loan-picker-results");
      const isGuarantor = kind === "guarantor";
      let revision = 0;
      let timer;
      function search(page = 0) {
        const id = ++revision;
        const term = input.value.trim();
        clearTimeout(timer);
        if (term.length < 2) {
          results.textContent = "Enter at least two characters to search.";
          return;
        }
        results.textContent = "Searching…";
        timer = setTimeout(async () => {
          const params = new URLSearchParams({ search: term, page, size: 10, guarantorOnly: isGuarantor });
          if (isGuarantor && borrower) params.set("excludeMemberId", borrower.memberId);
          try {
            const response = await api(`/loans/member-candidates?${params}`, { keepEnvelope: true });
            if (id !== revision || !picker.isConnected || !dialog.open) return;
            const rows = response.data ?? [];
            results.innerHTML = rows.length ? rows.map((member, index) => `<article class="loan-picker-item">
                <strong>${memberLabel(member)}</strong>${isGuarantor ? exposure(member) : ""}
                <button class="button ghost" type="button" data-loan-choice="${index}"
                  aria-label="${isGuarantor ? "Add guarantor" : "Select borrower"} ${escapeHtml(member.fullName)}"
                  ${isGuarantor && guarantors.has(member.memberId) ? "disabled" : ""}>
                  ${isGuarantor && guarantors.has(member.memberId) ? "Added" : isGuarantor ? "Add guarantor" : "Select borrower"}</button>
              </article>`).join("") : '<p>No matching members.</p>';
            if ((response.page?.totalPages ?? 0) > 1) {
              results.insertAdjacentHTML("beforeend", `<div class="action-row">
                ${page > 0 ? '<button class="button ghost" type="button" data-loan-page="-1">Previous results</button>' : ""}
                ${page + 1 < response.page.totalPages ? '<button class="button ghost" type="button" data-loan-page="1">Next results</button>' : ""}
              </div>`);
            }
            results.querySelectorAll("[data-loan-page]").forEach((button) =>
              button.addEventListener("click", () => search(page + Number(button.dataset.loanPage))));
            results.querySelectorAll("[data-loan-choice]").forEach((button) => button.addEventListener("click", () => {
              choose(rows[Number(button.dataset.loanChoice)]);
              if (isGuarantor) {
                button.disabled = true;
                button.textContent = "Added";
              } else {
                input.value = "";
                results.replaceChildren();
              }
            }));
          } catch (error) {
            if (id === revision && picker.isConnected && dialog.open) results.textContent = error.message;
          }
        }, page === 0 ? 250 : 0);
      }
      input.addEventListener("input", () => search());
      input.addEventListener("keydown", (event) => {
        if (event.key === "Enter") {
          event.preventDefault();
          search();
        }
      });
      return search;
    }
    const searchGuarantors = bindPicker("guarantor", (member) => {
      if (member.memberId === borrower?.memberId) return;
      guarantors.set(member.memberId, member);
      renderSelection();
    });
    bindPicker("borrower", (member) => {
      borrower = member;
      guarantors.delete(member.memberId);
      renderSelection();
      searchGuarantors();
    });
    selectedGuarantors.addEventListener("click", (event) => {
      const button = event.target.closest("[data-remove-guarantor]");
      if (!button) return;
      guarantors.delete(button.dataset.removeGuarantor);
      renderSelection();
      searchGuarantors();
    });
  }

  function memberOutstanding(data) {
    const outstanding = (data.loans ?? []).reduce((total, loan) =>
      total + number(loan.balance ?? loan.outstanding ?? loan.loanBalance), 0);
    return outstanding || number(data.loanBalance ?? data.balances?.loanBalance);
  }

  function shareCountLabel(shares) {
    return number(shares.shareCount) === 0 && number(shares.legacyValue) > 0
      ? "Share count unverified"
      : `${integer.format(shares.shareCount)} recorded shares`;
  }

  function renderMemberBalanceCards(balances, outstanding, shares, overview = false) {
    const categories = ["savings", "shares", "welfare"];
    const savingsNotes = [
      balances.availableSavings == null ? "" : `${money.format(balances.availableSavings)} available`,
      Number(balances.savingsHold) > 0 ? `${money.format(balances.savingsHold)} on hold` : ""
    ].filter(Boolean).join(" · ");
    const totals = categories.map((category) => metric(label(category), money.format(balances[category] ?? 0),
      category === "savings" ? savingsNotes : category === "shares" && shares ? shareCountLabel(shares) : ""));
    totals.push(metric("Loan balance", money.format(outstanding), "Outstanding"));
    return `<div class="metric-grid${overview ? " member-overview-cards" : ""}">${totals.join("")}</div>`;
  }

  function renderMemberFundProducts(balances, funds, selected) {
    const categories = ["savings", "shares", "welfare"];
    const minorUnits = (amount) => Math.round(Number(amount ?? 0) * 100);
    if (!funds) return '<p class="empty-state">Product balances could not be loaded. Use Refresh to try again.</p>';
    const baseCodes = new Set(categories);
    const products = funds.filter((fund) => !baseCodes.has(String(fund.fundCode).toLowerCase()));
    const groups = (selected ? [selected] : categories).map((category) => {
      const allocated = products.filter((fund) => fund.category === category);
      const remaining = minorUnits(balances[category]) - allocated.reduce((sum, fund) => sum + minorUnits(fund.balance), 0);
      const base = funds.find((fund) => fund.fundCode === category);
      const rows = allocated.map((fund) => [fund.productName || label(fund.fundCode), fund.balance]);
      if (remaining !== 0) rows.unshift([
        remaining < 0 ? `Unallocated ${category} adjustment` : base?.productName || `General ${category}`,
        remaining / 100
      ]);
      return [`${label(category)} products`, rows];
    });
    if (!selected) groups.push(["Other funds", products.filter((fund) => !baseCodes.has(fund.category))
      .map((fund) => [fund.productName || label(fund.fundCode), fund.balance])]);
    const sections = groups.filter(([, rows]) => rows.length).map(([title, rows]) =>
      `<article class="content-card"><h2>${title}</h2><dl class="detail-list loan-details">${rows.map(([name, amount]) =>
        `<div class="detail-row"><dt>${escapeHtml(name)}</dt><dd>${money.format(amount)}</dd></div>`).join("")}</dl></article>`);
    return sections.length ? (selected ? sections : `<div class="content-grid loan-grid">${sections.join("")}</div>`)
      : '<p class="empty-state">No product allocations to display.</p>';
  }

  function renderShareCalendar(shares, period) {
    const [year, month] = shares.month.split("-").map(Number);
    const days = new Date(Date.UTC(year, month, 0)).getUTCDate();
    const offset = (new Date(Date.UTC(year, month - 1, 1)).getUTCDay() + 6) % 7;
    const purchases = new Map();
    for (const row of shares.purchaseDays ?? []) {
      const day = Number(row.date.slice(8));
      const counts = purchases.get(day) ?? { posted: 0, reversed: 0, scheduled: 0, opening: 0 };
      counts[row.reversed ? "reversed" : "posted"]++;
      purchases.set(day, counts);
    }
    for (const row of shares.scheduledDays ?? []) {
      const day = Number(row.date.slice(8));
      const counts = purchases.get(day) ?? { posted: 0, reversed: 0, scheduled: 0, opening: 0 };
      counts.scheduled++;
      purchases.set(day, counts);
    }
    for (const row of shares.openingDays ?? []) {
      const day = Number(row.date.slice(8));
      const counts = purchases.get(day) ?? { posted: 0, reversed: 0, scheduled: 0, opening: 0 };
      counts.opening++;
      purchases.set(day, counts);
    }
    return `<section class="share-calendar">
      <h3>Daily share calendar</h3>
      <p class="share-calendar-legend"><span class="posted"><strong>✓</strong> Posted share</span>
        <span class="opening"><strong>✓</strong> Dated opening share</span>
        <span class="scheduled"><strong>○</strong> Scheduled share</span>
        <span class="reversed"><strong>−</strong> Reversed share</span></p>
      <table aria-label="Daily share calendar for ${escapeHtml(period)}">
        <thead><tr>${["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((day) => `<th scope="col">${day}</th>`).join("")}</tr></thead>
        <tbody>${Array.from({ length: Math.ceil((offset + days) / 7) }, (_, week) => `<tr>${
          Array.from({ length: 7 }, (_, dayOfWeek) => {
            const day = week * 7 + dayOfWeek - offset + 1;
            if (day < 1 || day > days) return '<td class="share-calendar-blank"></td>';
            const purchase = purchases.get(day);
            const mark = purchase ? `<span class="share-calendar-mark${purchase.posted + purchase.reversed + purchase.scheduled + purchase.opening > 1 ? " share-calendar-multiple" : ""}">
              ${purchase.posted ? `<span role="img" aria-label="Posted share purchase">${purchase.posted === 1 ? "✓" : `✓×${purchase.posted}`}</span>` : ""}
              ${purchase.opening ? `<span role="img" aria-label="Dated opening share">${purchase.opening === 1 ? "✓" : `✓×${purchase.opening}`}</span>` : ""}
              ${purchase.scheduled ? `<span role="img" aria-label="Scheduled share purchase">${purchase.scheduled === 1 ? "○" : `○×${purchase.scheduled}`}</span>` : ""}
              ${purchase.reversed ? `<span role="img" aria-label="Reversed share purchase">${purchase.reversed === 1 ? "−" : `−×${purchase.reversed}`}</span>` : ""}
            </span>` : "";
            const state = purchase ? purchase.posted ? "share-calendar-bought"
              : purchase.opening ? "share-calendar-opening"
                : purchase.reversed ? "share-calendar-reversed" : "share-calendar-scheduled" : "";
            return `<td${state ? ` class="${state}"` : ""}>
              <time datetime="${escapeHtml(shares.month)}-${String(day).padStart(2, "0")}">${day}</time>${mark}</td>`;
          }).join("")}</tr>`).join("")}</tbody>
      </table>
    </section>`;
  }

  async function renderShareRegister(host, { path = "/member-auth/share-register", month = "", product = "", initial } = {}) {
    const params = new URLSearchParams();
    if (month) params.set("month", month);
    if (product) params.set("product", product);
    const query = params.size ? `?${params}` : "";
    host.innerHTML = '<p class="loading">Loading shares…</p>';
    try {
      const shares = initial ?? await api(`${path}${query}`);
      if (!host.isConnected) return;
      const currency = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 2 });
      const amount = (value) => currency.format(value);
      const periodFormatter = new Intl.DateTimeFormat("en-UG", { month: "long", year: "numeric", timeZone: "UTC" });
      const monthName = (value) => periodFormatter.format(new Date(`${value}-01T00:00:00Z`));
      const period = monthName(shares.month);
      const entries = [
        ...(shares.entries ?? []).map((entry) => ({ ...entry, opening: false })),
        ...(shares.openingDays ?? []).map((entry) => ({ ...entry, units: 1, opening: true })),
      ].sort((left, right) => left.date.localeCompare(right.date) || String(left.reference).localeCompare(String(right.reference)));
      const products = path === "/member-auth/share-register" ? (shares.products ?? []) : [];
      const hasUnverifiedOpening = number(shares.legacyValue) > 0;
      const mark = (show, reversal = false, opening = false) => show
        ? `<span class="share-passbook-slot share-passbook-mark${reversal ? " reversal" : ""}" role="img"
          aria-label="${reversal ? "One share reversed" : opening ? "One opening share dated" : "One share bought"}">${reversal ? "−" : "✓"}</span>`
        : '<span class="share-passbook-slot" aria-hidden="true"></span>';
      const totals = [
        [hasUnverifiedOpening ? "Starting recorded shares" : "Starting number of shares", shares.openingShares],
        ...(number(shares.openingDated) ? [["Opening shares dated this period", shares.openingDated]] : []),
        ["Shares bought this period", shares.bought],
        ["Shares reversed this period", shares.reversed],
        [hasUnverifiedOpening ? "Recorded shares carried forward" : "Net shares carried forward", shares.closingShares],
      ];
      const calendarMonths = [...new Set(shares.calendarMonths ?? [])]
        .filter((value) => /^\d{4}-(0[1-9]|1[0-2])$/.test(value));
      host.innerHTML = `<div class="share-passbook">
        <header class="share-passbook-heading">
          <div><h2>Share Register</h2><p>${escapeHtml(period)}</p></div>
          <div class="share-passbook-value"><span>Single share value</span>
            <strong>${shares.unitPrice == null ? "Awaiting setup" : amount(shares.unitPrice)}</strong>
          </div>
        </header>
        <div class="share-passbook-holdings">
          <div><span>Shares held</span><strong>${shareCountLabel(shares)}</strong></div>
          <div><span>Total share value</span><strong>${amount(shares.balance)}</strong></div>
        </div>
        ${number(shares.legacyValue) ? `<p class="share-passbook-note">Includes ${amount(shares.legacyValue)} in earlier balances without a recorded share count.</p>` : ""}
        <form class="share-passbook-period${products.length ? " with-products" : ""}">
          ${products.length ? `<label><span>Share product</span><select name="product"><option value="">All share products</option>
            ${products.map((row) => `<option value="${escapeHtml(row.code)}"${shares.productCode === row.code ? " selected" : ""}>
              ${escapeHtml(row.name)}</option>`).join("")}</select></label>` : ""}
          <label><span>Register period</span><input type="month" name="month" required value="${escapeHtml(shares.month)}"></label>
          <button class="button ghost compact" type="submit">View period</button>
        </form>
        ${calendarMonths.length ? `<nav class="share-calendar-months" aria-label="Months containing share dates">
          <strong>Months containing share dates</strong>
          <div>${calendarMonths.map((value) => `<button class="button ghost compact" type="button"
            data-share-month="${escapeHtml(value)}"${value === shares.month ? ' aria-current="page" disabled' : ""}>
            ${escapeHtml(monthName(value))}</button>`).join("")}</div>
        </nav>` : ""}
        ${renderShareCalendar(shares, period)}
        <table class="share-passbook-grid" aria-label="Share movements for ${escapeHtml(period)}">
          <colgroup><col class="share-passbook-date-col"><col class="share-passbook-tick-col">
            <col class="share-passbook-tick-col"><col class="share-passbook-amount-col"></colgroup>
          <thead><tr><th scope="col">Date</th><th scope="col">Bought</th>
            <th scope="col">Reversed</th><th scope="col">Value</th></tr></thead>
          <tbody>${entries.length ? entries.map((entry) => `<tr>
            <th scope="row"><time datetime="${escapeHtml(entry.date)}">${escapeHtml(date(entry.date))}</time>
              <small>${escapeHtml([!shares.productCode && entry.productName, entry.reference,
                entry.opening ? `Opening ${entry.sequence} of ${entry.total}` : ""].filter(Boolean).join(" · "))}</small></th>
            <td>${mark(entry.units > 0, false, entry.opening)}</td><td>${mark(entry.units < 0, true)}</td><td>${amount(entry.amount)}</td>
          </tr>`).join("") : '<tr><td class="share-passbook-empty" colspan="4">No share movements this month.</td></tr>'}</tbody>
          <tfoot>${totals.map(([name, value]) => `<tr><th scope="row" colspan="3">${name}</th>
            <td>${integer.format(value)}</td></tr>`).join("")}</tfoot>
        </table>
      </div>`;
      const form = host.querySelector("form");
      const apply = () => void renderShareRegister(host, {
        path, month: form.elements.month.value, product: form.elements.product?.value || "",
      });
      host.querySelectorAll("[data-share-month]").forEach((button) => button.addEventListener("click", () => {
        form.elements.month.value = button.dataset.shareMonth;
        apply();
      }));
      form.elements.product?.addEventListener("change", apply);
      form.addEventListener("submit", (event) => {
        event.preventDefault();
        apply();
      });
    } catch (error) {
      if (!host.isConnected) return;
      host.innerHTML = `<h2>Shares</h2>${empty(error.message)}<button type="button" class="button ghost">Retry share register</button>`;
      host.lastElementChild.addEventListener("click", () => void renderShareRegister(host, { path, month, product }));
    }
  }

  async function renderMemberOverview(content) {
    const request = ++operationsRequest;
    const session = state.session;
    const current = () => request === operationsRequest && state.currentView === "overview" && state.session === session;
    content.innerHTML = '<p class="loading">Loading your balances…</p>';
    try {
      const [data, funds] = await Promise.all([
        api("/member-auth/mobile-dashboard"),
        api("/member-auth/fund-balances").catch(() => null),
      ]);
      if (!current()) return;
      const balances = data.balances ?? {};
      const tabs = ["savings", "shares", "welfare", "loans"];
      const sections = {
        savings: renderMemberFundProducts(balances, funds, "savings"),
        shares: '<article class="content-card" id="memberShareRegister" aria-label="Share register"></article>',
        welfare: renderMemberFundProducts(balances, funds, "welfare"),
        loans: renderLoanCards(data.loans ?? []),
      };
      content.innerHTML = renderMemberBalanceCards(balances, memberOutstanding(data), data.shareRegister, true)
        + `<div class="settings-tabs member-fund-tabs" role="tablist" aria-label="Account balances">
          ${tabs.map((tab) => `<button class="settings-tab" type="button" role="tab" id="memberFundTab-${tab}"
            data-member-fund="${tab}" aria-controls="memberFundPanel-${tab}">${label(tab)}</button>`).join("")}
        </div>
        ${tabs.map((tab) => `<section class="member-fund-panel" id="memberFundPanel-${tab}" role="tabpanel"
          aria-labelledby="memberFundTab-${tab}" tabindex="0" hidden>${sections[tab]}</section>`).join("")}`
        + renderMemberView();
      const buttons = Array.from(content.querySelectorAll("[data-member-fund]"));
      const select = (button, focus = false) => {
        state.memberOverviewTab = button.dataset.memberFund;
        for (const tab of buttons) {
          const active = tab === button;
          tab.setAttribute("aria-selected", String(active));
          tab.tabIndex = active ? 0 : -1;
          byId(tab.getAttribute("aria-controls")).hidden = !active;
        }
        if (focus) button.focus();
        const register = byId("memberShareRegister");
        if (state.memberOverviewTab === "shares" && !register.hasChildNodes()) {
          void renderShareRegister(register, { initial: data.shareRegister });
        }
      };
      for (const button of buttons) {
        button.addEventListener("click", () => select(button));
        button.addEventListener("keydown", (event) => {
          const index = buttons.indexOf(button);
          const next = {
            ArrowRight: (index + 1) % buttons.length,
            ArrowLeft: (index + buttons.length - 1) % buttons.length,
            Home: 0,
            End: buttons.length - 1,
          }[event.key];
          if (next == null) return;
          event.preventDefault();
          select(buttons[next], true);
        });
      }
      select(byId(`memberFundTab-${state.memberOverviewTab}`) || buttons[0]);
    } catch (error) {
      if (current()) content.innerHTML = empty(error.message) + renderMemberView();
    }
  }

  function renderMemberView() {
    if (state.currentView === "subscriptions") return renderMemberSubscription();
    if (state.currentView === "sms") return renderMemberSms();
    return `<div class="content-grid">
        ${memberSubscriptionCard()}
        ${memberSmsCard()}
        <article class="content-card wide payment-protection"><div class="card-heading">${portalIcon("guarantees")}<div><h2>Payment protection</h2><p class="muted">Tereka activates subscriptions and SMS credits only after Pesapal confirms the transaction.</p></div></div><div class="detail-list"><div class="detail-row"><span>Beneficiary</span><strong>${escapeHtml(state.session?.member?.fullName || "Member")}</strong></div><div class="detail-row"><span>Membership number</span><strong>${escapeHtml(state.session?.member?.membershipNo || "-")}</strong></div></div></article>
      </div>`;
  }

  function renderMemberSubscription() { return `<div class="content-grid">${memberSubscriptionCard(true)}
    <article class="content-card wide" id="ownSaccoDues" aria-label="SACCO membership dues"><p class="loading">Loading SACCO dues…</p></article></div>`; }
  function renderMemberSms() { return `<div class="content-grid">${memberSmsCard(true)}</div>`; }

  function memberSubscriptionCard(wide = false) {
    const row = state.membership || {};
    const paid = ownSubscriptionPaid();
    return `<article class="content-card ${wide ? "wide" : ""}">
      <div class="card-heading"><div><h2>Member subscription</h2><p class="muted">${paid ? "Your subscription is paid for the current cycle." : "Annual access for yourself or another active member."}</p></div>${wide ? statusPill(row.lifecycleState || row.status) : ""}</div>
      <div class="detail-list">
        <div class="detail-row"><span>Plan</span><strong>${escapeHtml(row.planName || "Member annual access")}</strong></div>
        <div class="detail-row"><span>Amount</span><strong>${money.format(number(row.amount))}</strong></div>
        <div class="detail-row"><span>Paid</span><strong>${money.format(number(row.paid))}</strong></div>
        <div class="detail-row"><span>Expiry</span><strong>${date(row.expiry)}</strong></div>
      </div>
      <div class="action-row">
        <button type="button" class="button primary" data-action="member-subscription" ${paid ? "disabled" : ""}>Purchase my subscription</button>
        <button type="button" class="button ${paid ? "primary" : "ghost"}" data-action="gift-subscription">Subscribe for another member</button>
      </div>
    </article>`;
  }

  function ownSubscriptionPaid() {
    const subscription = state.membership;
    if (!subscription) return false;
    const balanceDue = subscription.balanceDue ?? (
      subscription.amount == null ? null : Number(subscription.amount) - Number(subscription.paid ?? 0)
    );
    return balanceDue != null && Number(balanceDue) <= 0;
  }

  function memberSmsCard(wide = false) {
    const wallet = state.smsWallet || {};
    const actions = `<div class="action-row">
      <button type="button" class="button primary" data-action="member-sms">Buy SMS credits for myself</button>
      <button type="button" class="button ghost" data-action="gift-sms">Buy SMS credits for another member</button>
      ${state.smsWalletRestriction ? '<button type="button" class="button ghost" data-action="view-subscriptions">View subscriptions</button>' : ""}
    </div>`;
    if (state.smsWalletRestriction) {
      return `<article class="content-card ${wide ? "wide" : ""}"><div class="card-heading"><div><h2>Personal SMS credits</h2><p class="muted">An active subscription is required to view your SMS wallet.</p></div></div>${actions}</article>`;
    }
    return `<article class="content-card ${wide ? "wide" : ""}"><div class="card-heading"><div><h2>Personal SMS credits</h2><p class="muted">Credits can be purchased for yourself or another active member.</p></div></div><div class="detail-list"><div class="detail-row"><span>Current balance</span><strong>${integer.format(number(wallet.balance))} SMS</strong></div><div class="detail-row"><span>Price per credit</span><strong>${money.format(number(wallet.unitPrice))}</strong></div></div>${actions}</article>`;
  }

  function renderSubscriptionFleet(content, overview) {
    const settings = state.subscriptionFleet;
    const view = state.currentView;
    const session = state.session;
    content.innerHTML = `${overview ? '<div id="subscriptionFleetSummary"></div>' : ""}
      <section class="content-card subscription-fleet" aria-labelledby="subscriptionFleetTitle">
        <div class="card-heading"><div><h2 id="subscriptionFleetTitle">${overview ? "SACCO subscription fleet" : "SACCO subscriptions"}</h2></div></div>
        <form class="fleet-search" role="search" aria-label="Search SACCO subscriptions">
          <label><span>Search SACCO subscriptions</span><input type="search" id="subscriptionFleetSearch" maxlength="120"
            placeholder="SACCO name, code or invoice" value="${escapeHtml(settings.search)}"></label>
          <label><span>Renewal status</span><select id="subscriptionFleetRenewal"><option value="">All statuses</option>
            <option value="expiring">Expiring within 30 days</option><option value="expired">Expired</option></select></label>
          <label><span>Rows per page</span><select id="subscriptionFleetSize"><option value="10">10</option>
            <option value="20">20</option><option value="50">50</option></select></label>
        </form>
        <div id="subscriptionFleetRows"></div>
        <div class="fleet-pages" role="navigation" aria-label="Subscription pages">
          <p id="subscriptionFleetCount" class="muted" role="status"></p>
          <div>
            <button class="button ghost compact" type="button" id="subscriptionFleetPrevious" disabled>Previous</button>
            <button class="button ghost compact" type="button" id="subscriptionFleetNext" disabled>Next</button>
          </div>
        </div>
      </section>`;
    const search = byId("subscriptionFleetSearch");
    const size = byId("subscriptionFleetSize");
    const renewal = byId("subscriptionFleetRenewal");
    const rows = byId("subscriptionFleetRows");
    const count = byId("subscriptionFleetCount");
    const previous = byId("subscriptionFleetPrevious");
    const next = byId("subscriptionFleetNext");
    const current = () => view === state.currentView && session === state.session && search.isConnected;
    let revision = 0;
    let debounce;
    size.value = String(settings.size);
    renewal.value = settings.renewal;

    async function loadPage() {
      if (!current()) return;
      const request = ++revision;
      previous.disabled = next.disabled = true;
      rows.setAttribute("aria-busy", "true");
      rows.innerHTML = '<p class="loading">Loading subscriptions…</p>';
      count.textContent = "";
      try {
        const params = new URLSearchParams({ search: settings.search, page: settings.page, size: settings.size, renewal: settings.renewal });
        const { data, page } = await api(`/subscriptions/fleet?${params}`, { keepEnvelope: true });
        if (!current() || request !== revision) return;
        if (page.number >= page.totalPages && page.number > 0) {
          settings.page = Math.max(0, page.totalPages - 1);
          await loadPage();
          return;
        }
        settings.page = page.number;
        rows.innerHTML = data.length ? fleetSubscriptionRows(data)
          : empty(settings.search || settings.renewal ? "No SACCO subscriptions match your search." : "No SACCO subscriptions found.");
        const start = page.number * page.size + 1;
        count.textContent = data.length
          ? `${integer.format(start)}–${integer.format(start + data.length - 1)} of ${integer.format(page.totalElements)} SACCOs · Page ${integer.format(page.number + 1)} of ${integer.format(page.totalPages)}`
          : "0 SACCOs";
        previous.disabled = page.number === 0;
        next.disabled = page.number + 1 >= page.totalPages;
      } catch (error) {
        if (current() && request === revision) {
          rows.innerHTML = `${empty(error.message)}<button class="button ghost compact" type="button" id="subscriptionFleetRetry">Retry</button>`;
          byId("subscriptionFleetRetry").addEventListener("click", loadPage);
        }
      } finally {
        if (current() && request === revision) rows.removeAttribute("aria-busy");
      }
    }

    search.addEventListener("input", () => {
      settings.search = search.value.trim();
      settings.page = 0;
      revision += 1;
      previous.disabled = next.disabled = true;
      rows.setAttribute("aria-busy", "true");
      clearTimeout(debounce);
      debounce = setTimeout(loadPage, 250);
    });
    search.form.addEventListener("submit", (event) => {
      event.preventDefault();
      clearTimeout(debounce);
      void loadPage();
    });
    size.addEventListener("change", () => {
      settings.size = Number(size.value);
      settings.page = 0;
      clearTimeout(debounce);
      void loadPage();
    });
    renewal.addEventListener("change", () => {
      settings.renewal = renewal.value;
      settings.page = 0;
      clearTimeout(debounce);
      void loadPage();
    });
    previous.addEventListener("click", () => { settings.page -= 1; void loadPage(); });
    next.addEventListener("click", () => { settings.page += 1; void loadPage(); });
    if (overview) {
      api("/subscriptions/fleet/summary").then((summary) => {
        if (!current()) return;
        byId("subscriptionFleetSummary").innerHTML = `<div class="metric-grid">
          ${metric("SACCO accounts", integer.format(summary.accounts), "Current subscriptions")}
          ${metric("Operating access", integer.format(summary.operating), "Active or trial")}
          ${metric("Balance due", money.format(summary.balanceDue), "Recorded subscription balances")}
          ${metric("Billable members", integer.format(summary.billableMembers), "Recorded billing figures")}
        </div>`;
      }).catch((error) => {
        if (current()) byId("subscriptionFleetSummary").innerHTML = empty(error.message);
      });
    }
    void loadPage();
  }

  function fleetSubscriptionRows(entries) {
    const records = entries.map(({ saccoName, saccoCode, subscription }) => {
      const name = escapeHtml(saccoName || subscription.tenantId);
      const code = escapeHtml(saccoCode || subscription.tenantId);
      const status = statusPill(subscription.lifecycleState || subscription.status);
      const balance = Math.max(0, number(subscription.amount) - number(subscription.paid));
      const due = money.format(balance);
      const expiry = date(subscription.expiry);
      const members = integer.format(subscription.billableMembers ?? subscription.memberCount);
      const capacity = integer.format(subscription.paidMemberCapacity);
      const invoice = escapeHtml(subscription.invoice || "–");
      const actionLabel = balance > 0 ? "Pay subscription" : "Renew / add capacity";
      const action = `${platformCan("tenants:view") ? `<button class="button ghost compact" type="button" data-action="sacco-billing"
        data-id="${escapeHtml(subscription.tenantId)}" data-sacco-name="${name}" data-sacco-code="${code}">Payment history</button>` : ""}
        ${platformCan("subscriptions:manage") ? `<button class="button ghost compact" type="button" data-action="sacco-subscription"
        data-id="${escapeHtml(subscription.id)}" aria-label="${actionLabel} for ${name}">${actionLabel}</button>` : ""}`;
      return { name, code, status, due, expiry, members, capacity, invoice, action };
    });
    return `<div class="table-wrap fleet-table"><table aria-label="SACCO subscriptions">
      <thead><tr>${["SACCO", "Status", "Members", "Paid capacity", "Balance due", "Expiry", "Action"]
        .map((heading) => `<th scope="col">${heading}</th>`).join("")}</tr></thead>
      <tbody>${records.map((row) => `<tr><th scope="row">${row.name}<small>${row.code} · ${row.invoice}</small></th>
        <td>${row.status}</td><td>${row.members}</td><td>${row.capacity}</td><td>${row.due}</td>
        <td>${row.expiry}</td><td>${row.action}</td></tr>`).join("")}</tbody></table></div>
      <div class="fleet-mobile">${records.map((row) => `<details class="fleet-record">
        <summary><span><strong>${row.name}</strong><small>${row.code}</small></span><span class="fleet-record-totals">${row.status}<strong>${row.due}</strong></span></summary>
        <dl>${[["Invoice", row.invoice], ["Members", row.members], ["Paid capacity", row.capacity], ["Expiry", row.expiry]]
          .map(([name, value]) => `<div class="detail-row"><dt>${name}</dt><dd>${value}</dd></div>`).join("")}</dl>
        <div class="action-row">${row.action}</div>
      </details>`).join("")}</div>`;
  }

  async function renderOfficialOverview(content) {
    const request = ++operationsRequest;
    const session = state.session;
    const current = () => request === operationsRequest && state.currentView === "overview"
      && state.session === session && financialOfficialRole();
    content.innerHTML = '<p class="loading">Loading SACCO totals…</p>';
    try {
      const summary = await api("/treasurer-overview");
      if (!current()) return;
      const genderParts = [
        `Male ${integer.format(number(summary.maleMembers))}`,
        `Female ${integer.format(number(summary.femaleMembers))}`,
      ];
      if (number(summary.genderNotSpecified) > 0) {
        genderParts.push(`Not specified ${integer.format(number(summary.genderNotSpecified))}`);
      }
      content.innerHTML = `<section class="metric-grid official-overview-metrics" aria-label="SACCO financial overview">
        ${metric("Total savings", money.format(number(summary.totalSavings)), "All registered member savings")}
        ${metric("Total shares", money.format(number(summary.totalShares)), "All registered member shares")}
        ${metric("Total welfare", money.format(number(summary.totalWelfare)), "All registered member welfare funds")}
        ${metric("Members", integer.format(number(summary.totalMembers)), genderParts.join(" · "))}
        ${metric("Loan balance", money.format(number(summary.loanBalance)), "Outstanding active and overdue loans")}
        ${metric("Platform amount due", money.format(number(summary.platformAmountDue)), "Amount currently demanded from the SACCO")}
      </section><div class="content-grid"><article class="content-card wide"><div class="card-heading"><div>
        <h2>Your SACCO subscription</h2><p class="muted">Review access, capacity and the platform amount due.</p>
        </div><span class="pill active">Live</span></div>${subscriptionTable(state.subscriptions.slice(0, 8))}
        <div class="action-row"><button class="button primary" data-action="view-subscriptions">Manage subscriptions</button>
        <button class="button ghost" data-action="view-sms">Buy SMS credits</button></div></article></div>`;
    } catch (error) {
      if (!current()) return;
      content.innerHTML = `<article class="content-card"><h2>SACCO overview unavailable</h2>
        <p class="message error">${escapeHtml(error.message)}</p>
        <button id="retryOfficialOverview" class="button ghost" type="button">Retry</button></article>`;
      byId("retryOfficialOverview")?.addEventListener("click", () => void renderOfficialOverview(content));
    }
  }

  function renderStaffView() {
    if (state.currentView === "subscriptions") return renderStaffSubscriptions();
    if (state.currentView === "sms") return renderStaffSms();
    const active = state.subscriptions.filter((row) => ["active", "trial"].includes(String(row.status).toLowerCase())).length;
    const due = state.subscriptions.reduce((sum, row) => sum + Math.max(0, number(row.amount) - number(row.paid)), 0);
    const members = state.subscriptions.reduce((sum, row) => sum + number(row.billableMembers || row.memberCount), 0);
    return `<div class="metric-grid">${metric("Subscription", integer.format(state.subscriptions.length), "Current SACCO plan")}${metric("Operating access", integer.format(active), "Active or trial")}${metric("Balance due", money.format(due), "Verified payment required")}${metric("Billable members", integer.format(members), "Current capacity demand")}</div><div class="content-grid"><article class="content-card wide"><div class="card-heading"><div><h2>Your SACCO subscription</h2><p class="muted">Review access, capacity and outstanding balances before checkout.</p></div><span class="pill active">Live</span></div>${subscriptionTable(state.subscriptions.slice(0, 8))}<div class="action-row"><button class="button primary" data-action="view-subscriptions">Manage subscriptions</button><button class="button ghost" data-action="view-sms">Buy SMS credits</button></div></article></div>`;
  }

  function renderStaffSubscriptions() {
    if (!state.subscriptions.length) return empty("No subscription account is available for this login.");
    return `<div class="content-grid">${state.subscriptions.map((row) => subscriptionCard(row)).join("")}</div>`;
  }

  function subscriptionCard(row) {
    const due = Math.max(0, number(row.amount) - number(row.paid));
    return `<article class="content-card"><div class="card-heading"><div><h2>${escapeHtml(subscriptionName(row))}</h2><p class="muted">${escapeHtml(row.billingDescription || row.tierLabel || "SACCO platform access")}</p></div>${statusPill(row.lifecycleState || row.status)}</div><div class="detail-list"><div class="detail-row"><span>Invoice</span><strong>${escapeHtml(row.invoice || "-")}</strong></div><div class="detail-row"><span>Members</span><strong>${integer.format(number(row.billableMembers || row.memberCount))}</strong></div><div class="detail-row"><span>Paid capacity</span><strong>${integer.format(number(row.paidMemberCapacity))}</strong></div><div class="detail-row"><span>Balance due</span><strong>${money.format(due)}</strong></div><div class="detail-row"><span>Expiry</span><strong>${date(row.expiry)}</strong></div></div><div class="action-row"><button class="button primary" data-action="sacco-subscription" data-id="${escapeHtml(row.id)}">${due > 0 ? "Pay subscription" : "Renew / add capacity"}</button></div></article>`;
  }

  function renderStaffSms() {
    return `<div class="content-grid"><article class="content-card"><div class="card-heading"><div><h2>SACCO SMS wallet</h2><p class="muted">Purchase credits used for official SACCO notifications.</p></div><span class="pill">Prepaid</span></div><div class="action-row"><button class="button primary" data-action="sacco-sms">Buy SACCO SMS credits</button></div></article><article class="content-card"><div class="card-heading"><div><h2>Member SMS wallet</h2><p class="muted">Purchase personal messaging credits for an active member.</p></div><span class="pill">Member owned</span></div><div class="action-row"><button class="button primary" data-action="staff-member-sms">Buy member SMS credits</button></div></article></div>`;
  }

  function handleWorkspaceAction(event) {
    const button = event.target.closest("[data-action]");
    if (!button) return;
    const action = button.dataset.action;
    if (action === "view-subscriptions") return setView("subscriptions");
    if (action === "view-sms") return setView("sms");
    if (action === "member-subscription" && !ownSubscriptionPaid()) return openPurchase("member_subscription");
    if (action === "gift-subscription") return openPurchase("member_subscription", "", true);
    if (action === "member-sms") return openPurchase("member_sms");
    if (action === "gift-sms") return openPurchase("member_sms", "", true);
    if (action === "sacco-billing") return openAdminSacco({
      id: button.dataset.id, name: button.dataset.saccoName, saccoCode: button.dataset.saccoCode
    }, "billing");
    if (action === "sacco-subscription") return openPurchase("sacco_subscription", button.dataset.id);
    if (action === "sacco-sms") return openPurchase("sacco_sms", button.dataset.id || ownTenantId());
    if (action === "staff-member-sms") return openPurchase("staff_member_sms", button.dataset.id || ownTenantId());
  }

  function openPurchase(type, targetId = "", forAnotherMember = false) {
    state.purchase = { type, targetId, forAnotherMember };
    const fields = byId("purchaseFields");
    const definitions = {
      member_subscription: forAnotherMember
        ? ["Subscribe for another member", "Enter the membership number of an active member in your SACCO whose subscription is unpaid.", beneficiaryField()]
        : ["Purchase my subscription", "Pay the balance for your current subscription cycle.", ""],
      member_sms: forAnotherMember
        ? ["Buy SMS credits for another member", "Enter the membership number of an active member in your SACCO.", `${smsCountField()}${beneficiaryField()}`]
        : ["Buy SMS credits for myself", "Choose how many credits to add to your SMS wallet.", smsCountField()],
      sacco_sms: ["SACCO SMS credits", "Credits are added only after Pesapal verifies payment.", smsCountField("100")],
      staff_member_sms: ["Member SMS credits", "Enter an active membership number in the selected SACCO.", `${smsCountField("100")}${beneficiaryField()}`],
      sacco_subscription: ["SACCO subscription", "Pay the outstanding balance or add paid member capacity.", `<label><span>Additional member slots (optional)</span><input id="memberSlots" inputmode="numeric" placeholder="Leave blank to pay the balance"></label>`]
    };
    const [title, description, html] = definitions[type];
    byId("purchaseTitle").textContent = title;
    byId("purchaseDescription").textContent = description;
    fields.innerHTML = `${html}<label><span>Payer mobile number</span><input id="checkoutPhone" type="tel"
      autocomplete="tel" maxlength="24" placeholder="e.g. 0700 123456" required></label>`;
    showMessage(byId("purchaseMessage"), "");
    byId("purchaseDialog").showModal();
  }

  function beneficiaryField() { return `<label><span>Beneficiary membership number</span><input id="beneficiaryMembershipNo" required placeholder="Enter membership number"></label>`; }
  function smsCountField(value = "20") { return `<label><span>Number of SMS credits</span><input id="smsCount" value="${value}" inputmode="numeric" required></label>`; }

  async function submitPurchase(event) {
    event.preventDefault();
    if (!state.purchase) return;
    setBusy(byId("purchaseSubmit"), true, "Preparing checkout...");
    showMessage(byId("purchaseMessage"), "");
    try {
      const { type, targetId, forAnotherMember } = state.purchase;
      const suppliedPhone = byId("checkoutPhone").value.trim().replace(/[ ()-]/g, "");
      const phone = suppliedPhone.replace(/^0(?=7\d{8}$)/, "+256").replace(/^256(?=7\d{8}$)/, "+256");
      if (!/^\+2567\d{8}$/.test(phone)) throw new Error("Enter a valid Ugandan mobile number for the payer.");
      const membershipNo = byId("beneficiaryMembershipNo")?.value.trim() || "";
      let path;
      let body;
      if (type === "sacco_subscription") {
        path = `/subscriptions/${encodeURIComponent(targetId)}/pesapal-checkout`;
        const slots = positiveInteger(byId("memberSlots")?.value);
        body = slots ? { memberSlots: slots } : {};
      } else if (state.kind === "member") {
        if (type === "member_subscription" && !forAnotherMember && ownSubscriptionPaid()) {
          throw new Error("Your subscription is already paid.");
        }
        if (forAnotherMember && (!membershipNo || membershipNo.toUpperCase() === state.session?.member?.membershipNo?.toUpperCase())) {
          throw new Error("Enter another member’s membership number.");
        }
        path = "/member-auth/pesapal-checkouts";
        body = { purchaseType: type, smsCount: positiveInteger(byId("smsCount")?.value), beneficiaryMembershipNo: membershipNo };
      } else {
        path = "/members/pesapal-checkouts";
        body = {
          purchaseType: type === "staff_member_sms" ? "member_sms" : type,
          tenantId: targetId || ownTenantId(),
          smsCount: positiveInteger(byId("smsCount")?.value),
          beneficiaryMembershipNo: byId("beneficiaryMembershipNo")?.value.trim() || ""
        };
      }
      const order = await api(path, { method: "POST", headers: { "Idempotency-Key": crypto.randomUUID() }, body: { ...body, phone } });
      if (!order.redirectUrl) throw new Error("The payment provider did not return a checkout address.");
      const checkoutLink = document.createElement("a");
      checkoutLink.href = order.redirectUrl;
      checkoutLink.target = "_blank";
      checkoutLink.rel = "noopener noreferrer";
      document.body.appendChild(checkoutLink);
      checkoutLink.click();
      checkoutLink.remove();
      byId("purchaseDialog").close();
      showMessage(byId("statusMessage"), "Pesapal opened in a new tab. Complete payment, then return and select Refresh.", "success");
    } catch (error) {
      showMessage(byId("purchaseMessage"), error.message, "error");
    } finally {
      setBusy(byId("purchaseSubmit"), false, "Continue to Pesapal");
    }
  }

  function ownTenantId() { return state.session?.user?.tenantId || state.session?.tenant?.id || ""; }
  function subscriptionName(row) {
    const tenant = state.session?.tenant;
    return row.tenantName || row.saccoName || (tenant?.id === row.tenantId ? tenant?.name : "") || row.tenantId || "SACCO subscription";
  }
  function subscriptionTable(rows) {
    if (!rows.length) return empty("No subscriptions found.");
    const headings = ["SACCO", "Status", "Members", "Balance due", "Expiry"];
    const records = rows.map((row) => [
      escapeHtml(subscriptionName(row)),
      statusPill(row.lifecycleState || row.status),
      integer.format(number(row.billableMembers || row.memberCount)),
      money.format(Math.max(0, number(row.amount) - number(row.paid))),
      date(row.expiry)
    ]);
    return `
      <div class="table-wrap subscription-table">
        <table aria-label="SACCO subscriptions">
          <thead><tr>${headings.map((heading) => `<th scope="col">${heading}</th>`).join("")}</tr></thead>
          <tbody>${records.map((values) => `<tr>${values.map((value) => `<td>${value}</td>`).join("")}</tr>`).join("")}</tbody>
        </table>
      </div>
      <div class="subscription-details">
        ${records.map((values) => `<dl>${values.map((value, index) => `
          <div class="detail-row"><dt>${headings[index]}</dt><dd>${value}</dd></div>`).join("")}</dl>`).join("")}
      </div>`;
  }

  function metric(name, value, note) {
    const icon = state.kind === "member" && state.currentView === "overview"
      ? portalIcon({ Subscription: "meetings", "Balance due": "wallet", "SMS credits": "sms" }[name]) : "";
    return `<article class="metric-card${["Balance due", "Platform amount due"].includes(name) ? " metric-balance" : ""}">${icon}<span>${name}</span><strong>${value}</strong><small>${note}</small></article>`;
  }

  function portalIcon(name) {
    const paths = {
      overview: "M3 10 12 3l9 7v11h-6v-7H9v7H3z",
      members: "M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0z M4 21v-2c0-4 16-4 16 0v2z",
      "staff-access": "M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0z M4 21v-2c0-4 16-4 16 0v2z M19 3v6 M16 6h6",
      "member-dues": "M4 6h16v12H4z M7 12h2 M15 12h2",
      "chairperson-settings": "M4 6h16 M4 12h16 M4 18h16 M8 4v4 M15 10v4 M10 16v4",
      balances: "m3 8 9-5 9 5-9 5z M3 12l9 5 9-5 M3 16l9 5 9-5",
      statement: "M6 3h9l4 4v14H6z M9 11h7 M9 15h7",
      inbox: "M3 5h18v14H3z m0 1 9 7 9-7",
      meetings: "M3 6h18v15H3z M7 3v6 M17 3v6 M3 11h18",
      support: "M4 13v-2a8 8 0 0 1 16 0v2 M4 12h4v6H4z M16 12h4v6h-4z",
      profile: "M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0z M4 21v-2c0-4 16-4 16 0v2z",
      guarantees: "M12 2l8 3v6c0 5-3 8-8 11-5-3-8-6-8-11V5z m-4 9 3 3 5-5",
      loans: "M4 6h16v12H4z M7 9h10 M7 15h10",
      payments: "M3 7h18v12H3z M3 11h18 M7 15h3",
      "loan-follow-up": "M5 4h14v16H5z M8 8h8 M8 12h8 M8 16h4",
      "cash-closing": "M3 7h18v12H3z M3 11h18 M7 15h3 M15 15h2",
      collections: "M3 7h18v12H3z M3 11h18 M10 15h4",
      accounting: "M5 3h14v18H5z M8 8h8 M8 12h8 M8 16h8",
      registers: "M4 4h16v16H4z M4 9h16 M10 9v11",
      "bulk-withdrawals": "M4 4h16v6H4z M12 12v8 M8 16l4 4 4-4",
      "member-audit": "M4 3h12v16H4z M7 7h6 M7 11h4 M14 15a3 3 0 1 0 6 0a3 3 0 0 0-6 0 M19 17l3 3",
      subscriptions: "M5 3h14v18H5z M8 8h8 M8 12h8 M8 16h5",
      sms: "M21 11a9 8 0 0 1-9 8H8l-5 2 2-5a9 8 0 1 1 16-5z M8 11h.1 M12 11h.1 M16 11h.1",
      wallet: "M3 6h17v14H3z M17 11h5v5h-5z M3 6l13-3v3"
    };
    return paths[name] ? `<svg class="portal-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${paths[name]}"/></svg>` : "";
  }

  function addPortalNavigationIcons() {
    for (const item of document.querySelectorAll(".portal-nav [data-view]")) {
      if (!item.querySelector(".portal-icon")) item.insertAdjacentHTML("afterbegin", portalIcon(item.dataset.view));
    }
  }
  function statusPill(status) { const value = String(status || "pending").toLowerCase(); const tone = ["active", "trial"].includes(value) ? "active" : ["expired", "pending_payment", "expiring", "grace"].includes(value) ? "warning" : ""; return `<span class="pill ${tone}">${escapeHtml(label(value))}</span>`; }
  function empty(message) { return `<div class="empty-state">${escapeHtml(message)}</div>`; }
  function number(value) { const parsed = Number(value); return Number.isFinite(parsed) ? parsed : 0; }
  function loanCode(loan) {
    const supplied = String(loan?.applicationNo || "").trim();
    if (supplied) return supplied;
    const source = String(loan?.id || "").replace(/^loan[_-]?/i, "").toUpperCase().replace(/[^A-Z0-9]/g, "");
    if (!source) return "LN-UNKNOWN";
    return `LN-${source.length <= 10 ? source : `${source.slice(0, 5)}${source.slice(-5)}`}`;
  }
  function displayReference(value) {
    const reference = String(value || "").trim();
    if (!reference) return reference;
    if (reference.startsWith("RCT-")) return `RCT-${displayReference(reference.slice(4))}`;
    if (/^loan-payout-loan_/i.test(reference)) return loanCode({ id: reference.slice("loan-payout-".length) });
    if (/^loan_/i.test(reference)) return loanCode({ id: reference });
    const legacyRepayment = reference.match(/^[A-Z0-9]{2,16}-LR-([A-F0-9]{10})$/i);
    if (legacyRepayment) return `LR-${legacyRepayment[1].toUpperCase()}`;
    const legacySplit = reference.match(/^SPLIT-([A-F0-9]{16,32})(.*)$/i);
    if (!legacySplit) return reference;
    const token = legacySplit[1].toUpperCase();
    return `SPL-${token.slice(0, 5)}${token.slice(-5)}${legacySplit[2].toUpperCase()}`;
  }
  function shortReference(prefix) {
    const alphabet = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    const token = [];
    const unbiasedLimit = Math.floor(256 / alphabet.length) * alphabet.length;
    while (token.length < 10) {
      const bytes = crypto.getRandomValues(new Uint8Array((10 - token.length) * 2));
      for (const byte of bytes) {
        if (byte >= unbiasedLimit) continue;
        token.push(alphabet[byte % alphabet.length]);
        if (token.length === 10) break;
      }
    }
    return `${prefix}-${token.join("")}`;
  }
  function moneyMinorUnits(value) {
    const match = /^(\d{1,16})(?:\.(\d{1,2}))?$/.exec(String(value ?? "").trim());
    if (!match) return null;
    return BigInt(match[1]) * 100n + BigInt((match[2] ?? "").padEnd(2, "0"));
  }
  function loanRepaymentAmountError(value, outstandingBalance) {
    const payment = moneyMinorUnits(value);
    const demanded = moneyMinorUnits(outstandingBalance);
    if (payment == null || payment <= 0n) return "Enter a positive loan repayment with up to two decimal places.";
    if (demanded == null || demanded <= 0n) return "This loan has no outstanding balance to repay.";
    if (payment > demanded) return `Loan payment cannot exceed the demanded balance of ${money.format(Number(demanded) / 100)}.`;
    const minimum = demanded < 50000n ? demanded : 50000n;
    if (payment < minimum) {
      return demanded < 50000n
        ? `Pay the exact final balance of ${money.format(Number(demanded) / 100)}.`
        : "Loan payment must be at least UGX 500.";
    }
    return "";
  }
  function positiveInteger(value) { const parsed = Number.parseInt(String(value || "").replaceAll(",", ""), 10); return Number.isFinite(parsed) && parsed > 0 ? parsed : null; }
  function label(value) { return String(value || "-").replaceAll("_", " ").replace(/\b\w/g, (letter) => letter.toUpperCase()); }
  function webDeviceLabel() {
    const agent = navigator.userAgent || "";
    const browser = agent.includes("Edg/") ? "Edge" : agent.includes("Firefox/") ? "Firefox"
      : agent.includes("Chrome/") ? "Chrome" : agent.includes("Safari/") ? "Safari" : "Web browser";
    const rawPlatform = navigator.userAgentData?.platform || navigator.platform || "";
    const platform = /android/i.test(agent) ? "Android" : /iphone|ipad/i.test(agent) ? "iOS"
      : /win/i.test(rawPlatform) ? "Windows" : /mac/i.test(rawPlatform) ? "macOS"
      : /linux/i.test(rawPlatform) ? "Linux" : "device";
    return `${browser} on ${platform}`.slice(0, 80);
  }
  function formatDateTime(value) { const parsed = new Date(value); return Number.isNaN(parsed.getTime()) ? "-" : new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short" }).format(parsed); }
  function date(value) { if (!value) return "-"; const parsed = new Date(`${value}T00:00:00`); return Number.isNaN(parsed.getTime()) ? escapeHtml(value) : new Intl.DateTimeFormat("en-UG", { day: "numeric", month: "short", year: "numeric" }).format(parsed); }
  function escapeHtml(value) { return String(value ?? "").replace(/[&<>'"]/g, (character) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "'": "&#39;", '"': "&quot;" })[character]); }

  function showMessage(element, message, tone = "") {
    element.hidden = !message;
    element.textContent = message || "";
    element.className = `message ${tone}`.trim();
  }

  function setBusy(button, busy, text) {
    button.disabled = busy;
    button.textContent = text;
  }

  async function optionalApi(path, fallback) {
    try { return await api(path); } catch (error) { if (![403, 404].includes(error.status)) throw error; return fallback; }
  }

  async function api(path, options = {}, token = state.token) {
    const { keepEnvelope, ...requestOptions } = options;
    const headers = { Accept: "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(options.headers || {}) };
    let body = options.body;
    if (body !== undefined && body !== null && typeof body !== "string" && !(body instanceof FormData)) {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify(body);
    }
    const response = await fetch(`${API}${path}`, { ...requestOptions, headers, body });
    const payload = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(payload.error?.message || payload.message || `Request failed (${response.status}).`);
      error.status = response.status;
      error.code = payload.error?.code || payload.code || "";
      throw error;
    }
    return keepEnvelope ? payload : payload.data ?? payload;
  }
})();
