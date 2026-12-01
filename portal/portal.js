(() => {
  "use strict";

  const API = "/api/v1";
  const TOKEN_KEY = "tereka-portal-token";
  const SESSION_KIND_KEY = "tereka-portal-kind";
  const state = {
    accountType: "staff",
    token: sessionStorage.getItem(TOKEN_KEY) || "",
    kind: sessionStorage.getItem(SESSION_KIND_KEY) || "",
    session: null,
    subscriptions: [],
    packages: [],
    tenants: [],
    membership: null,
    smsWallet: null,
    smsWalletRestriction: "",
    currentView: "overview",
    purchase: null,
    challengeId: ""
  };

  const byId = (id) => document.getElementById(id);
  const money = new Intl.NumberFormat("en-UG", { style: "currency", currency: "UGX", maximumFractionDigits: 0 });
  const integer = new Intl.NumberFormat("en-UG", { maximumFractionDigits: 0 });

  document.addEventListener("DOMContentLoaded", init);

  async function init() {
    bindEvents();
    if (!state.token || !state.kind) return showLogin();
    try {
      state.session = await api(state.kind === "member" ? "/member-auth/me" : "/auth/me");
      await loadPortalData();
      showApp();
    } catch {
      clearSession();
      showLogin("Your portal session expired. Sign in again.");
    }
  }

  function bindEvents() {
    document.querySelectorAll("[data-account-type]").forEach((button) => button.addEventListener("click", () => setAccountType(button.dataset.accountType)));
    document.querySelectorAll("[data-view]").forEach((button) => button.addEventListener("click", () => setView(button.dataset.view)));
    byId("loginForm").addEventListener("submit", login);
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
    byId("saccoCode").placeholder = member ? "e.g. HOIM" : "e.g. HOIM or PLATFORM";
    byId("identifierLabel").textContent = member ? "Member username" : "Email, phone or username";
    byId("identifier").placeholder = member ? "e.g. HOIM-0001" : "";
  }

  function setPasswordVisible(visible) {
    byId("password").type = visible ? "text" : "password";
    byId("passwordToggle").setAttribute("aria-pressed", String(visible));
  }

  async function login(event) {
    event.preventDefault();
    setBusy(byId("loginButton"), true, "Signing in...");
    showMessage(byId("loginMessage"), "");
    const identifier = byId("identifier").value.trim();
    const password = byId("password").value;
    const accountType = state.accountType;
    const saccoCode = byId("saccoCode").value.trim();
    setPasswordVisible(false);
    try {
      const result = await api(accountType === "member" ? "/member-auth/login" : "/auth/login", {
        method: "POST",
        body: accountType === "member"
          ? { saccoCode, identifier, password }
          : { code: saccoCode, saccoCode, username: identifier, password }
      }, "");
      byId("password").value = "";
      if (result.passwordChangeRequired) throw new Error("Complete your first-login password change in the Staff app before using this portal.");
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
    state.token = "";
    state.kind = "";
    state.session = null;
    state.subscriptions = [];
    state.membership = null;
    state.smsWallet = null;
    state.smsWalletRestriction = "";
    state.currentView = "overview";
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
    [state.subscriptions, state.packages, state.tenants] = await Promise.all([
      optionalApi("/subscriptions", []),
      optionalApi("/subscription-packages", []),
      isPlatform() ? optionalApi("/tenants/fleet?page=0&size=500", []) : Promise.resolve([])
    ]);
  }

  async function refresh() {
    setBusy(byId("refreshButton"), true, "Refreshing...");
    try {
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
    byId("loginView").hidden = false;
    byId("appView").hidden = true;
    byId("sessionActions").hidden = true;
    if (message) showMessage(byId("loginMessage"), message, "success");
  }

  function showApp() {
    document.body.classList.remove("portal-sign-in");
    byId("loginView").hidden = true;
    byId("appView").hidden = false;
    byId("sessionActions").hidden = false;
    const identity = identityDetails();
    byId("sessionIdentity").textContent = identity.context;
    byId("profileName").textContent = identity.name;
    byId("profileContext").textContent = identity.context;
    byId("profileInitial").textContent = identity.name.slice(0, 1).toUpperCase();
    setView(state.smsWalletRestriction === "MEMBER_APP_SUBSCRIPTION_REQUIRED" ? "subscriptions" : state.currentView);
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

  function setView(view) {
    state.currentView = ["overview", "subscriptions", "sms"].includes(view) ? view : "overview";
    document.querySelectorAll("[data-view]").forEach((button) => {
      const selected = button.dataset.view === state.currentView;
      button.classList.toggle("active", selected);
      if (selected) button.setAttribute("aria-current", "page");
      else button.removeAttribute("aria-current");
    });
    render();
    byId("viewTitle").focus();
  }

  function render() {
    const titles = {
      overview: ["Account overview", `Welcome, ${escapeHtml(identityDetails().name.split(" ")[0])}`],
      subscriptions: ["Subscription management", "Access plans and member capacity"],
      sms: ["Messaging wallet", "Purchase SMS credits"]
    };
    byId("viewEyebrow").textContent = titles[state.currentView][0];
    byId("viewTitle").innerHTML = titles[state.currentView][1];
    const content = byId("workspaceContent");
    content.innerHTML = state.kind === "member" ? renderMemberView() : renderStaffView();
  }

  function renderMemberView() {
    if (state.currentView === "subscriptions") return renderMemberSubscription();
    if (state.currentView === "sms") return renderMemberSms();
    const membership = state.membership || {};
    const wallet = state.smsWallet || {};
    return `
      <div class="metric-grid">
        ${metric("Subscription", label(membership.lifecycleState || membership.status || "not active"), membership.expiry ? `Expires ${date(membership.expiry)}` : "Annual member access")}
        ${metric("Balance due", money.format(number(membership.balanceDue)), "Member app subscription")}
        ${state.smsWalletRestriction
          ? metric("SMS credits", "Unavailable", "Subscription required to view balance")
          : metric("SMS credits", integer.format(number(wallet.balance)), `${money.format(number(wallet.unitPrice))} per credit`)}
        ${metric("SACCO", escapeHtml(state.session?.tenant?.name || "-"), escapeHtml(state.session?.member?.membershipNo || "Member"))}
      </div>
      <div class="content-grid">
        ${memberSubscriptionCard()}
        ${memberSmsCard()}
        <article class="content-card wide"><div class="card-heading"><div><h3>Payment protection</h3><p class="muted">Tereka activates subscriptions and SMS credits only after Pesapal confirms the transaction.</p></div><span class="pill active">Verified</span></div><div class="detail-list"><div class="detail-row"><span>Beneficiary</span><strong>${escapeHtml(state.session?.member?.fullName || "Member")}</strong></div><div class="detail-row"><span>Membership number</span><strong>${escapeHtml(state.session?.member?.membershipNo || "-")}</strong></div></div></article>
      </div>`;
  }

  function renderMemberSubscription() { return `<div class="content-grid">${memberSubscriptionCard(true)}</div>`; }
  function renderMemberSms() { return `<div class="content-grid">${memberSmsCard(true)}</div>`; }

  function memberSubscriptionCard(wide = false) {
    const row = state.membership || {};
    const paid = ownSubscriptionPaid();
    return `<article class="content-card ${wide ? "wide" : ""}">
      <div class="card-heading"><div><h2>Member subscription</h2><p class="muted">${paid ? "Your subscription is paid for the current cycle." : "Annual access for yourself or another active member."}</p></div>${statusPill(row.lifecycleState || row.status)}</div>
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
    return `<article class="content-card ${wide ? "wide" : ""}"><div class="card-heading"><div><h2>Personal SMS credits</h2><p class="muted">Credits can be purchased for yourself or another active member.</p></div><span class="pill active">${integer.format(number(wallet.balance))} available</span></div><div class="detail-list"><div class="detail-row"><span>Current balance</span><strong>${integer.format(number(wallet.balance))} SMS</strong></div><div class="detail-row"><span>Price per credit</span><strong>${money.format(number(wallet.unitPrice))}</strong></div></div>${actions}</article>`;
  }

  function renderStaffView() {
    if (state.currentView === "subscriptions") return renderStaffSubscriptions();
    if (state.currentView === "sms") return renderStaffSms();
    const active = state.subscriptions.filter((row) => ["active", "trial"].includes(String(row.status).toLowerCase())).length;
    const due = state.subscriptions.reduce((sum, row) => sum + Math.max(0, number(row.amount) - number(row.paid)), 0);
    const members = state.subscriptions.reduce((sum, row) => sum + number(row.billableMembers || row.memberCount), 0);
    return `<div class="metric-grid">${metric(isPlatform() ? "SACCO accounts" : "Subscription", integer.format(state.subscriptions.length), isPlatform() ? "Visible billing accounts" : "Current SACCO plan")}${metric("Operating access", integer.format(active), "Active or trial")}${metric("Balance due", money.format(due), "Verified payment required")}${metric("Billable members", integer.format(members), "Current capacity demand")}</div><div class="content-grid"><article class="content-card wide"><div class="card-heading"><div><h2>${isPlatform() ? "SACCO subscription fleet" : "Your SACCO subscription"}</h2><p class="muted">Review access, capacity and outstanding balances before checkout.</p></div><span class="pill active">Live</span></div>${subscriptionTable(state.subscriptions.slice(0, 8))}<div class="action-row"><button class="button primary" data-action="view-subscriptions">Manage subscriptions</button><button class="button ghost" data-action="view-sms">Buy SMS credits</button></div></article></div>`;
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
    const tenantOptions = state.subscriptions.map((row) => `<option value="${escapeHtml(row.tenantId)}">${escapeHtml(subscriptionName(row))}</option>`).join("");
    return `<div class="content-grid"><article class="content-card"><div class="card-heading"><div><h2>SACCO SMS wallet</h2><p class="muted">Purchase credits used for official SACCO notifications.</p></div><span class="pill">Prepaid</span></div>${isPlatform() ? `<label><span>SACCO account</span><select id="smsTenant">${tenantOptions}</select></label>` : ""}<div class="action-row"><button class="button primary" data-action="sacco-sms">Buy SACCO SMS credits</button></div></article><article class="content-card"><div class="card-heading"><div><h2>Member SMS wallet</h2><p class="muted">Purchase personal messaging credits for an active member.</p></div><span class="pill">Member owned</span></div>${isPlatform() ? `<label><span>SACCO account</span><select id="memberSmsTenant">${tenantOptions}</select></label>` : ""}<div class="action-row"><button class="button primary" data-action="staff-member-sms">Buy member SMS credits</button></div></article></div>`;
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
    if (action === "sacco-subscription") return openPurchase("sacco_subscription", button.dataset.id);
    if (action === "sacco-sms") return openPurchase("sacco_sms", byId("smsTenant")?.value || ownTenantId());
    if (action === "staff-member-sms") return openPurchase("staff_member_sms", byId("memberSmsTenant")?.value || ownTenantId());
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
    fields.innerHTML = html;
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
      const order = await api(path, { method: "POST", headers: { "Idempotency-Key": crypto.randomUUID() }, body });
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
    const tenant = state.tenants.find((item) => item.id === row.tenantId || item.tenantId === row.tenantId);
    return row.tenantName || row.saccoName || tenant?.name || row.tenantId || "SACCO subscription";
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

  function metric(name, value, note) { return `<article class="metric-card${name === "Balance due" ? " metric-balance" : ""}"><span>${name}</span><strong>${value}</strong><small>${note}</small></article>`; }
  function statusPill(status) { const value = String(status || "pending").toLowerCase(); const tone = ["active", "trial"].includes(value) ? "active" : ["expired", "pending_payment", "expiring", "grace"].includes(value) ? "warning" : ""; return `<span class="pill ${tone}">${escapeHtml(label(value))}</span>`; }
  function empty(message) { return `<div class="empty-state">${escapeHtml(message)}</div>`; }
  function number(value) { const parsed = Number(value); return Number.isFinite(parsed) ? parsed : 0; }
  function positiveInteger(value) { const parsed = Number.parseInt(String(value || "").replaceAll(",", ""), 10); return Number.isFinite(parsed) && parsed > 0 ? parsed : null; }
  function label(value) { return String(value || "-").replaceAll("_", " ").replace(/\b\w/g, (letter) => letter.toUpperCase()); }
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
    const headers = { Accept: "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(options.headers || {}) };
    let body = options.body;
    if (body !== undefined && body !== null && typeof body !== "string") {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify(body);
    }
    const response = await fetch(`${API}${path}`, { ...options, headers, body });
    const payload = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(payload.error?.message || payload.message || `Request failed (${response.status}).`);
      error.status = response.status;
      error.code = payload.error?.code || payload.code || "";
      throw error;
    }
    return payload.data ?? payload;
  }
})();
