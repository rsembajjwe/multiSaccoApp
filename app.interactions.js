// Complaint, notification, quick-search, table paging and event-binding handlers for Tereka Online.
// Loaded after feature/action modules and before app.js bootstraps the application.

async function createComplaintFromForm(event) {
  event.preventDefault();
  state.complaintFormMessage = "";
  state.complaintFormError = "";
  const threadType = event.currentTarget.dataset.threadType || "MEMBER_SUPPORT";
  const subject = value("newComplaintSubject").trim();
  const message = value("newComplaintDescription").trim();
  const memberId = value("newComplaintMemberId");
  if (!subject || !message) {
    state.complaintFormError = "Enter a subject and a message to start a chat.";
    renderShell();
    return;
  }
  if (threadType === "MEMBER_SUPPORT" && !memberId) {
    state.complaintFormError = "Select a member to start a member chat.";
    renderShell();
    return;
  }
  try {
    const payload = {
      type: threadType,
      subject,
      message,
      tenantId: value("newComplaintTenantId") || state.user?.tenantId
    };
    if (threadType === "MEMBER_SUPPORT") payload.memberId = memberId;
    const thread = await api("/chat/threads", {
      method: "POST",
      body: JSON.stringify(payload)
    });
    state.selectedComplaintId = thread.id;
    state.chatMessages[thread.id] = undefined;
    await refreshAll();
    state.selectedComplaintId = thread.id;
    state.complaintFormMessage = `Started chat: ${thread.subject || thread.id}.`;
    renderShell();
  } catch (error) {
    state.complaintFormError = error.message;
    renderShell();
  }
}

function openComplaintDetail(complaintId) {
  state.selectedComplaintId = complaintId;
  const complaint = dataRows("complaints").find((row) => row.id === complaintId);
  state.moduleTabs.complaints = isPlatform()
    ? "chat"
    : complaint && !complaint.memberId
      ? "platform-chat"
      : "member-chat";
  state.selectedComplaintMessage = "";
  state.selectedComplaintError = "";
  renderShell();
}

function openComplaintChat(complaintId) {
  const complaint = dataRows("complaints").find((row) => row.id === complaintId) || {};
  const thread = resolveComplaintChatThread(complaintId, complaint);
  state.currentView = "complaints";
  state.selectedComplaintId = thread?.id || complaintId;
  state.moduleTabs.complaints = isPlatform()
    ? "chat"
    : thread?.type === "PLATFORM_SUPPORT" || (!thread && !complaint.memberId)
      ? "platform-chat"
      : "member-chat";
  state.selectedComplaintMessage = "";
  state.selectedComplaintError = "";
  state.chatError = thread ? "" : "No chat thread is linked to this complaint yet.";
  renderShell();
  if (thread?.id) loadChatMessages(thread.id);
}

function resolveComplaintChatThread(complaintId, complaint = {}) {
  const threads = dataRows("chatThreads") || [];
  const normalizedId = String(complaintId || "");
  return threads.find((thread) => thread.id === normalizedId)
    || threads.find((thread) => thread.complaintId === normalizedId)
    || threads.find((thread) => thread.id === `chat_${normalizedId}`)
    || threads.find((thread) => complaint.memberId && thread.memberId === complaint.memberId && normal(thread.subject) === normal(complaint.subject))
    || null;
}

async function saveComplaintStatus(status = null) {
  const complaintId = value("selectedComplaintId") || state.selectedComplaintId;
  if (!complaintId) return;
  const nextStatus = status || value("selectedComplaintStatus");
  state.selectedComplaintMessage = "";
  state.selectedComplaintError = "";
  try {
    const complaint = await api(`/complaints/${encodeURIComponent(complaintId)}/status`, {
      method: "PATCH",
      body: JSON.stringify({
        status: nextStatus,
        resolutionNotes: value("selectedComplaintNotes") || "Updated in Tereka Online",
        resolution: value("selectedComplaintNotes") || "Updated in Tereka Online"
      })
    });
    state.selectedComplaintMessage = `Complaint ${complaint.id} updated to ${labelize(complaint.status)}.`;
    const message = state.selectedComplaintMessage;
    await refreshAll();
    state.selectedComplaintId = complaint.id;
    state.selectedComplaintMessage = message;
    renderShell();
  } catch (error) {
    state.selectedComplaintError = error.message;
    renderShell();
  }
}

async function createNotificationTemplate(event) {
  event.preventDefault();
  state.notificationTemplateMessage = "";
  state.notificationTemplateError = "";
  try {
    const template = await api("/notification-templates", {
      method: "POST",
      body: JSON.stringify({
        tenantId: value("newTemplateTenantId") || null,
        eventType: value("newTemplateEventType"),
        channel: value("newTemplateChannel"),
        title: value("newTemplateTitle"),
        body: value("newTemplateBody"),
        status: value("newTemplateStatus")
      })
    });
    state.notificationTemplateMessage = `Created template ${template.eventType} for ${labelize(template.channel)}.`;
    state.selectedTemplateId = template.id;
    await refreshAll();
    state.selectedTemplateId = template.id;
    state.notificationTemplateMessage = `Created template ${template.eventType} for ${labelize(template.channel)}.`;
    renderShell();
  } catch (error) {
    state.notificationTemplateError = error.message;
    renderShell();
  }
}

function openTemplateDetail(templateId) {
  state.selectedTemplateId = templateId;
  state.selectedTemplateMessage = "";
  state.selectedTemplateError = "";
  renderShell();
}

async function saveNotificationTemplate(event) {
  event.preventDefault();
  const templateId = value("selectedTemplateId") || state.selectedTemplateId;
  if (!templateId) return;
  state.selectedTemplateMessage = "";
  state.selectedTemplateError = "";
  try {
    const template = await api(`/notification-templates/${encodeURIComponent(templateId)}`, {
      method: "PATCH",
      body: JSON.stringify({
        eventType: value("selectedTemplateEventType"),
        channel: value("selectedTemplateChannel"),
        title: value("selectedTemplateTitle"),
        body: value("selectedTemplateBody"),
        status: value("selectedTemplateStatus")
      })
    });
    state.selectedTemplateMessage = `Template ${template.eventType} saved.`;
    const message = state.selectedTemplateMessage;
    await refreshAll();
    state.selectedTemplateId = template.id;
    state.selectedTemplateMessage = message;
    renderShell();
  } catch (error) {
    state.selectedTemplateError = error.message;
    renderShell();
  }
}

async function acknowledgeNotification(notificationId) {
  if (!notificationId) return;
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    await api(`/notifications/${encodeURIComponent(notificationId)}/acknowledge`, { method: "PATCH" });
    state.notificationMessage = "Notification acknowledged.";
    await refreshAll();
    state.currentView = "notifications";
    state.notificationMessage = "Notification acknowledged.";
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

async function retryNotificationDelivery(deliveryId) {
  if (!deliveryId) return;
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    const retry = await api(`/notifications/deliveries/${encodeURIComponent(deliveryId)}/retry`, { method: "PATCH" });
    const message = `Retry created with status ${labelize(retry.status || "pending")}.`;
    state.notificationMessage = message;
    await refreshAll();
    state.currentView = "notifications";
    state.moduleTabs.notifications = "failed";
    state.notificationMessage = message;
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

async function checkNotificationProviderStatus() {
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    const [rows, evidence] = await Promise.all([
      api("/notifications/provider-status"),
      api("/notifications/provider-evidence")
    ]);
    state.notificationProviderStatus = Array.isArray(rows) ? rows : [];
    state.providerOperationalEvidence = evidence || null;
    state.notificationProviderStatusCheckedAt = new Date().toISOString();
    state.notificationMessage = "Notification provider status checked.";
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

async function runMobileMoneyReconciliation() {
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    const summary = await api("/notifications/provider-job-runs/mobile-money-reconciliation", { method: "POST" });
    const message = `Reconciliation checked ${summary.scanned || 0} payment request(s), updated ${summary.updated || 0}, failed ${summary.failed || 0}.`;
    state.notificationMessage = message;
    await refreshAll();
    state.currentView = "notifications";
    state.moduleTabs.notifications = "job-history";
    state.notificationMessage = message;
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

async function acknowledgeVisibleNotifications(notificationIdsText) {
  const notificationIds = String(notificationIdsText || "")
    .split(",")
    .map((id) => id.trim())
    .filter(Boolean);
  if (!notificationIds.length) return;
  if (!window.confirm(`Acknowledge ${notificationIds.length} visible alert(s)?`)) return;
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    const result = await api("/notifications/acknowledge", {
      method: "PATCH",
      body: JSON.stringify({ notificationIds })
    });
    state.notificationMessage = `${result.acknowledged || notificationIds.length} notification(s) acknowledged.`;
    await refreshAll();
    state.currentView = "notifications";
    state.notificationMessage = `${result.acknowledged || notificationIds.length} notification(s) acknowledged.`;
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

async function toggleSaccoChannel(channel, enabled) {
  if (!channel) return;
  state.notificationMessage = "";
  state.notificationError = "";
  try {
    const channels = await api(`/notification-channels/${encodeURIComponent(channel)}`, {
      method: "PATCH",
      body: JSON.stringify({ enabled: Boolean(enabled) })
    });
    state.notificationChannels = channels && typeof channels === "object" ? channels : state.notificationChannels;
    state.notificationMessage = `${labelize(channel)} channel ${enabled ? "enabled" : "disabled"}.`;
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

function setMessageCategory(category) {
  state.messageCategoryFilter = category || "all";
  state.tableState = {};
  renderShell();
}

async function sendSaccoMessage() {
  const title = (document.querySelector("#broadcastTitle")?.value || "").trim();
  const body = (document.querySelector("#broadcastBody")?.value || "").trim();
  const tenantId = (document.querySelector("#broadcastTenant")?.value || "").trim();
  state.notificationMessage = "";
  state.notificationError = "";
  if (!title || !body) {
    state.notificationError = "A subject and message are required.";
    renderShell();
    return;
  }
  if (!window.confirm("Send this message to all members?")) return;
  try {
    const payload = { title, body };
    if (tenantId) payload.tenantId = tenantId;
    const result = await api("/notifications/messages/broadcast", {
      method: "POST",
      body: JSON.stringify(payload)
    });
    const message = `Message queued for ${result.recipients || 0} member(s); delivery is in progress.`;
    await refreshAll();
    state.currentView = "notifications";
    state.moduleTabs.notifications = "messages";
    state.notificationMessage = message;
    renderShell();
  } catch (error) {
    state.notificationError = error.message;
    renderShell();
  }
}

function updateNotificationFilter(event) {
  const key = event.target.dataset.notificationFilter;
  if (!key) return;
  state.notificationFilters = {
    ...(state.notificationFilters || {}),
    [key]: event.target.value
  };
  state.tableState = {};
  renderShell();
}

async function openQuickSearchResult(resultId) {
  /** @type {TerekaQuickSearchResult | undefined} */
  const result = quickSearchResults().find((item) => item.id === resultId);
  if (!result) return;
  openView(result.view);
  if (result.saccoRegistrationTab) state.saccoRegistrationTab = result.saccoRegistrationTab;
  if (result.memberTab) state.memberTab = result.memberTab;
  if (result.userAdminTab) state.userAdminTab = result.userAdminTab;
  if (result.moduleTabView && result.moduleTab) state.moduleTabs[result.moduleTabView] = result.moduleTab;

  if (result.selectedTenantId) {
    state.search = "";
    await openTenantDetail(result.selectedTenantId);
    return;
  }
  if (result.selectedMemberId) {
    state.search = "";
    await openMemberDetail(result.selectedMemberId);
    return;
  }
  if (result.selectedLoanId) {
    state.search = "";
    await openLoanDetail(result.selectedLoanId);
    return;
  }
  if (result.selectedUserId) {
    state.search = "";
    await openUserDetail(result.selectedUserId);
    return;
  }
  if (result.selectedSubscriptionId) {
    state.selectedSubscriptionId = result.selectedSubscriptionId;
    state.search = "";
    renderShell();
    return;
  }
  if (result.selectedComplaintId) {
    state.selectedComplaintId = result.selectedComplaintId;
    state.search = "";
    renderShell();
    return;
  }
  state.search = result.title;
  renderShell();
}

function moveQuickSearchSelection(direction) {
  const results = quickSearchResults();
  if (!results.length) return;
  const currentIndex = results.findIndex((result) => result.id === state.quickSearchActiveId);
  const nextIndex = currentIndex === -1
    ? (direction > 0 ? 0 : results.length - 1)
    : (currentIndex + direction + results.length) % results.length;
  state.quickSearchActiveId = results[nextIndex].id;
  renderShell();
}

async function activateQuickSearchSelection() {
  const results = quickSearchResults();
  if (!results.length) return;
  const resultId = state.quickSearchActiveId || results[0].id;
  await openQuickSearchResult(resultId);
}

function openView(view) {
  state.currentView = view;
  state.lastError = "";
}

async function loadServerTablePage(tableKey, pageNumber) {
  const config = highVolumeTableConfig(tableKey);
  if (!config || !state.networkOnline) {
    if (!state.networkOnline) state.lastError = t("offlineActionBlocked");
    renderShell();
    return;
  }
  const tableState = state.tableState[tableKey] || {};
  const page = Math.max(0, Number(pageNumber || 0));
  state.loading = true;
  state.lastError = "";
  renderShell();
  try {
    const value = await api(serverTablePagePath(config, page, tableState.search, tableState.sort, tableState.direction));
    state.data[config.key] = value;
    state.pageMeta[config.key] = pageEnvelope(value);
    state.tableState[tableKey] = { ...tableState, page: 1 };
    state.lastSync = new Date().toISOString();
  } catch (error) {
    state.lastError = error.message;
  } finally {
    state.loading = false;
    renderShell();
  }
}

function scheduleServerTableSearch(tableKey) {
  window.clearTimeout(serverTableSearchTimers[tableKey]);
  serverTableSearchTimers[tableKey] = window.setTimeout(() => loadServerTablePage(tableKey, 0), 350);
}

function resetSaccoApplicationTableSearch() {
  const tableKey = tableStateKey("SACCO application list");
  state.search = "";
  state.tableState[tableKey] = {
    ...(state.tableState[tableKey] || {}),
    search: "",
    page: 1
  };
}

function schedulePlatformQuickSearch(query) {
  if (!isPlatform()) return;
  window.clearTimeout(platformQuickSearchTimer);
  const normalizedQuery = String(query || "").trim();
  const sequence = ++platformQuickSearchSequence;
  state.platformQuickSearchError = "";
  if (normalizedQuery.length < 2) {
    state.platformQuickSearchResults = [];
    state.platformQuickSearchLoading = false;
    return;
  }
  state.platformQuickSearchLoading = true;
  platformQuickSearchTimer = window.setTimeout(async () => {
    try {
      const rows = await api(`/tenants/fleet?search=${encodeURIComponent(normalizedQuery)}&page=0&size=8&sort=name&direction=asc`);
      if (sequence !== platformQuickSearchSequence || normalizedQuery !== state.search.trim()) return;
      state.platformQuickSearchResults = (rows || []).map((tenant) => buildQuickSearchResult(
        "SACCOs",
        tenant.id,
        "sacco-applications",
        tenant.name,
        `${tenant.saccoCode || tenant.abbreviation || ""} ${tenant.district || ""} ${labelize(tenant.status || "")}`,
        { selectedTenantId: tenant.id, saccoRegistrationTab: "applications" }
      ));
    } catch (error) {
      if (sequence !== platformQuickSearchSequence) return;
      state.platformQuickSearchResults = [];
      state.platformQuickSearchError = friendlyUserError(error, true);
    } finally {
      if (sequence !== platformQuickSearchSequence) return;
      state.platformQuickSearchLoading = false;
      renderShell();
      window.requestAnimationFrame(() => {
        const input = document.getElementById("globalSearch");
        if (!input || state.search.trim() !== normalizedQuery) return;
        input.focus();
        const searchInput = /** @type {HTMLInputElement} */ (input);
        searchInput.setSelectionRange(searchInput.value.length, searchInput.value.length);
      });
    }
  }, 300);
}

function bindEvents() {
  document.querySelectorAll("[data-action='toggle-theme']").forEach((button) => {
    button.addEventListener("click", () => {
      state.theme = state.theme === "dark" ? "light" : "dark";
      localStorage.setItem(THEME_KEY, state.theme);
      applyTheme(state.theme);
      if (state.auth === "none") renderLogin();
      else renderShell();
    });
  });
  document.querySelector("#loginLocale")?.addEventListener("change", (event) => {
    state.locale = supportedLocales.some((locale) => locale.code === event.target.value) ? event.target.value : DEFAULT_REGION.locale;
    localStorage.setItem(LOCALE_KEY, state.locale);
    applyRegionalDocumentSettings();
    renderLogin();
  });
  document.querySelector("#shellLocale")?.addEventListener("change", (event) => {
    state.locale = supportedLocales.some((locale) => locale.code === event.target.value) ? event.target.value : DEFAULT_REGION.locale;
    localStorage.setItem(LOCALE_KEY, state.locale);
    applyRegionalDocumentSettings();
    renderShell();
  });
  document.querySelectorAll("[data-auth-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.authTab = button.dataset.authTab;
      if (state.authTab !== "forgot") clearPasswordResetState();
      clearMfaState();
      clearFirstLoginState();
      renderLogin();
    });
  });
  document.querySelector("#loginForm")?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const button = document.getElementById("loginButton");
    const error = document.getElementById("loginError");
    if (!value("code") || !value("username") || !value("password")) {
      error.textContent = t("loginRequired");
      error.hidden = false;
      return;
    }
    button.disabled = true;
    button.textContent = t("verifyingAccess");
    error.hidden = true;
    try {
      await login(value("code"), value("username"), value("password"));
    } catch (loginError) {
      error.textContent = state.lastError || loginError.message || t("invalidLogin");
      error.hidden = false;
    } finally {
      button.disabled = false;
      button.textContent = t("loginSecurely");
    }
  });
  document.querySelector("#firstLoginPasswordForm")?.addEventListener("submit", changeFirstLoginPasswordFromForm);
  document.querySelector("[data-action='cancel-first-login']")?.addEventListener("click", () => {
    clearFirstLoginState();
    renderLogin();
  });
  document.querySelectorAll("[data-demo]").forEach((button) => {
    button.addEventListener("click", () => {
      const account = demoAccounts[Number(button.dataset.demo)];
      document.getElementById("code").value = account.code;
      document.getElementById("username").value = account.username;
      document.getElementById("password").value = account.password;
    });
  });
  document.querySelector("[data-action='fill-demo']")?.addEventListener("click", () => {
    const account = demoAccounts[Number(document.getElementById("demoAccountSelect")?.value || 0)];
    if (!account) return;
    document.getElementById("code").value = account.code;
    document.getElementById("username").value = account.username;
    document.getElementById("password").value = account.password;
  });
  document.querySelector("[data-action='toggle-password']")?.addEventListener("click", (event) => {
    const password = document.getElementById("password");
    if (!password) return;
    const showing = password.type === "text";
    password.type = showing ? "password" : "text";
    event.currentTarget.textContent = showing ? "Show" : "Hide";
  });
  document.querySelector("[data-action='open-notifications']")?.addEventListener("click", () => {
    if (state.auth === "member") {
      state.moduleTabs.complaints = "notifications";
      openView("complaints");
    } else {
      openView("notifications");
    }
    renderShell();
  });
  document.querySelector("#passwordResetRequestForm")?.addEventListener("submit", requestPasswordResetFromForm);
  document.querySelector("#passwordResetConfirmForm")?.addEventListener("submit", confirmPasswordResetFromForm);
  document.querySelector("#memberPasswordResetRequestForm")?.addEventListener("submit", requestMemberPasswordResetFromForm);
  document.querySelector("#memberPasswordResetConfirmForm")?.addEventListener("submit", confirmMemberPasswordResetFromForm);
  document.querySelector("#mfaVerifyForm")?.addEventListener("submit", verifyMfaFromForm);
  document.querySelector("[data-action='cancel-mfa']")?.addEventListener("click", () => {
    clearMfaState();
    state.authTab = "login";
    renderLogin();
  });
  document.querySelector(".nav-list")?.addEventListener("click", (event) => {
    const button = event.target.closest("button[data-view]");
    if (button) {
      openView(button.dataset.view);
      renderShell();
    }
  });
  document.querySelectorAll("[data-summary-view]").forEach((button) => {
    button.addEventListener("click", () => {
      if (button.dataset.summaryTab) {
        state.moduleTabs[button.dataset.summaryView] = button.dataset.summaryTab;
        // The merged SACCOs section keeps its tab in a dedicated state field.
        if (button.dataset.summaryView === "sacco-applications") {
          state.saccoRegistrationTab = button.dataset.summaryTab === "accounts" ? "applications" : button.dataset.summaryTab;
        }
      }
      openView(button.dataset.summaryView);
      renderShell();
    });
  });
  document.querySelectorAll("[data-member-shortcut-view]").forEach((button) => {
    button.addEventListener("click", () => {
      const view = button.dataset.memberShortcutView;
      const tab = button.dataset.memberShortcutTab;
      if (tab) state.moduleTabs[view] = tab;
      openView(view);
      renderShell();
    });
  });
  document.querySelectorAll("[data-user-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.userAdminTab = button.dataset.userTab;
      renderShell();
    });
  });
  document.querySelectorAll("[data-sacco-registration-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.saccoRegistrationTab = button.dataset.saccoRegistrationTab === "accounts" ? "applications" : button.dataset.saccoRegistrationTab;
      renderShell();
    });
  });
  document.querySelectorAll("[data-onboarding-next]").forEach((button) => {
    button.addEventListener("click", () => {
      const target = Number(button.dataset.onboardingNext || 1);
      const current = button.closest("[data-onboarding-stage]");
      if (target > Number(current?.dataset.onboardingStage || 1)) {
        const invalid = current?.querySelector("input[required]:invalid, select[required]:invalid");
        if (invalid instanceof HTMLInputElement || invalid instanceof HTMLSelectElement) {
          invalid.reportValidity();
          return;
        }
      }
      document.querySelectorAll("[data-onboarding-stage]").forEach((stage) => stage.classList.toggle("active", Number(stage.dataset.onboardingStage) === target));
      document.querySelectorAll("[data-onboarding-step]").forEach((step) => {
        const number = Number(step.dataset.onboardingStep);
        step.classList.toggle("active", number === target);
        step.classList.toggle("complete", number < target);
      });
      document.querySelector(`[data-onboarding-stage="${target}"]`)?.scrollIntoView({ behavior: "smooth", block: "start" });
    });
  });
  const directoryFilters = [
    ["saccoDirectorySearch", "saccoDirectorySearch"],
    ["saccoDirectoryDistrict", "saccoDirectoryDistrict"],
    ["saccoDirectoryStatus", "saccoDirectoryStatus"],
    ["saccoDirectorySubscription", "saccoDirectorySubscription"]
  ];
  directoryFilters.forEach(([id, key]) => document.getElementById(id)?.addEventListener("change", (event) => {
    state[key] = event.target.value;
    renderShell();
  }));
  document.querySelector('[data-action="clear-sacco-directory-filters"]')?.addEventListener("click", () => {
    state.saccoDirectorySearch = "";
    state.saccoDirectoryDistrict = "";
    state.saccoDirectoryStatus = "";
    state.saccoDirectorySubscription = "";
    renderShell();
  });
  document.querySelectorAll("[data-sacco-approval-filter]").forEach((button) => {
    button.addEventListener("click", () => {
      state.saccoApprovalQueueFilter = button.dataset.saccoApprovalFilter;
      renderShell();
    });
  });
  document.getElementById("saccoApprovalQueueSearch")?.addEventListener("change", (event) => {
    state.saccoApprovalQueueSearch = event.target.value;
    renderShell();
  });
  document.querySelectorAll("[data-sacco-approval-decision]").forEach((button) => {
    button.addEventListener("click", async () => {
      state.selectedTenantId = button.dataset.tenantId;
      state.selectedTenant = tenantRows().find((tenant) => tenant.id === state.selectedTenantId) || null;
      await saveTenantStatus(button.dataset.saccoApprovalDecision);
    });
  });
  document.querySelector("#saccoApplicationApprovalFilter")?.addEventListener("change", (event) => {
    state.saccoApplicationApprovalFilter = event.target.value;
    resetSaccoApplicationTableSearch();
    renderShell();
  });
  document.querySelector("#fleetHealthFilter")?.addEventListener("change", async (event) => {
    state.fleetHealthFilter = event.target.value;
    state.fleetSelectedIds = [];
    await loadServerTablePage(tableStateKey("SACCO fleet directory"), 0);
  });
  document.querySelector("#fleetStatusFilter")?.addEventListener("change", async (event) => {
    state.fleetStatusFilter = event.target.value;
    state.fleetSelectedIds = [];
    await loadServerTablePage(tableStateKey("SACCO fleet directory"), 0);
  });
  document.querySelector("#fleetDistrictFilter")?.addEventListener("change", async (event) => {
    state.fleetDistrictFilter = event.target.value;
    state.fleetSelectedIds = [];
    await loadServerTablePage(tableStateKey("SACCO fleet directory"), 0);
  });
  document.querySelector("#fleetManagerFilter")?.addEventListener("change", async (event) => {
    state.fleetManagerFilter = event.target.value;
    state.fleetSelectedIds = [];
    await loadServerTablePage(tableStateKey("SACCO fleet directory"), 0);
  });
  document.querySelector("[data-action='clear-fleet-filters']")?.addEventListener("click", async () => {
    state.fleetHealthFilter = "";
    state.fleetStatusFilter = "";
    state.fleetDistrictFilter = "";
    state.fleetManagerFilter = "";
    state.fleetSelectedIds = [];
    const key = tableStateKey("SACCO fleet directory");
    state.tableState[key] = { ...(state.tableState[key] || {}), search: "", page: 1 };
    await loadServerTablePage(key, 0);
  });
  document.querySelectorAll("[data-fleet-select]").forEach((input) => input.addEventListener("change", () => {
    const selected = new Set(state.fleetSelectedIds || []);
    if (input.checked) selected.add(input.dataset.fleetSelect); else selected.delete(input.dataset.fleetSelect);
    state.fleetSelectedIds = [...selected];
    renderShell();
  }));
  document.querySelector("[data-fleet-select-all]")?.addEventListener("change", (event) => {
    const visibleIds = dataRows("fleetTenants").map((row) => row.id);
    const selected = new Set(state.fleetSelectedIds || []);
    visibleIds.forEach((id) => event.target.checked ? selected.add(id) : selected.delete(id));
    state.fleetSelectedIds = [...selected];
    renderShell();
  });
  document.querySelector("#fleetBulkForm")?.addEventListener("submit", applyFleetBulkUpdate);
  document.querySelector("#fleetSaveViewForm")?.addEventListener("submit", saveFleetView);
  document.querySelector("[data-action='apply-fleet-view']")?.addEventListener("click", applyFleetSavedView);
  document.querySelector("[data-action='delete-fleet-view']")?.addEventListener("click", deleteFleetSavedView);
  document.querySelectorAll("[data-fleet-drilldown]").forEach((button) => button.addEventListener("click", async () => {
    const filterType = button.dataset.fleetDrilldown;
    const filterValue = button.dataset.filterValue || "";
    if (filterType === "manager") state.fleetManagerFilter = filterValue;
    if (filterType === "district") state.fleetDistrictFilter = button.dataset.filterLabel || "";
    state.fleetSelectedIds = [];
    await loadServerTablePage(tableStateKey("SACCO fleet directory"), 0);
    document.querySelector(".fleet-directory-panel")?.scrollIntoView({ behavior: "smooth", block: "start" });
  }));
  document.querySelectorAll("[data-fleet-job-results]").forEach((button) => button.addEventListener("click", () => openFleetJobResults(button.dataset.fleetJobResults)));
  document.querySelectorAll("[data-fleet-job-decision]").forEach((button) => button.addEventListener("click", () => decideFleetBulkJob(button.dataset.jobId, button.dataset.fleetJobDecision)));
  document.querySelectorAll("[data-review-fleet-approval]").forEach((button) => button.addEventListener("click", () => {
    state.selectedFleetApprovalId = button.dataset.reviewFleetApproval;
    renderShell();
    document.querySelector("#fleetApprovalReview")?.scrollIntoView({ behavior: "smooth", block: "start" });
  }));
  document.querySelector("[data-close-fleet-approval]")?.addEventListener("click", () => {
    state.selectedFleetApprovalId = "";
    renderShell();
  });
  document.querySelectorAll("[data-fleet-approval-filter]").forEach((button) => button.addEventListener("click", () => {
    state.fleetApprovalFilter = button.dataset.fleetApprovalFilter;
    state.selectedFleetApprovalId = "";
    renderShell();
  }));
  [["fleetApprovalSearch", "fleetApprovalSearch"], ["fleetApprovalTypeFilter", "fleetApprovalTypeFilter"], ["fleetApprovalPriorityFilter", "fleetApprovalPriorityFilter"]].forEach(([id, key]) => {
    document.getElementById(id)?.addEventListener("change", (event) => {
      state[key] = event.target.value;
      state.selectedFleetApprovalId = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-fleet-approval-page]").forEach((button) => button.addEventListener("click", () => loadFleetApprovalQueue(Number(button.dataset.fleetApprovalPage || 0))));
  document.querySelector("[data-action='refresh-fleet-approvals']")?.addEventListener("click", () => loadFleetApprovalQueue(state.fleetApprovalPage));
  document.querySelector("#platformPaymentApprovalFilters")?.addEventListener("submit", (event) => {
    event.preventDefault();
    state.platformPaymentApprovalSearch = value("platformPaymentApprovalSearch").trim();
    state.platformPaymentApprovalChannel = value("platformPaymentApprovalChannel");
    state.platformPaymentApprovalAmount = value("platformPaymentApprovalAmount");
    state.platformPaymentApprovalTenant = value("platformPaymentApprovalTenant");
    state.selectedPaymentApprovalId = "";
    loadPlatformPaymentApprovals(0);
  });
  document.querySelector("[data-action='clear-payment-approval-filters']")?.addEventListener("click", () => {
    state.platformPaymentApprovalSearch = "";
    state.platformPaymentApprovalChannel = "";
    state.platformPaymentApprovalAmount = "";
    state.platformPaymentApprovalTenant = "";
    state.selectedPaymentApprovalId = "";
    loadPlatformPaymentApprovals(0);
  });
  document.querySelector("[data-action='refresh-payment-approvals']")?.addEventListener("click", () => loadPlatformPaymentApprovals(state.platformPaymentApprovalPage));
  document.querySelectorAll("[data-payment-approval-page]").forEach((button) => button.addEventListener("click", () => loadPlatformPaymentApprovals(Number(button.dataset.paymentApprovalPage || 0))));
  document.querySelectorAll("[data-payment-decision]").forEach((button) => button.addEventListener("click", () => decidePlatformPayment(button.dataset.transactionId, button.dataset.paymentDecision)));
  document.querySelectorAll("[data-payment-approval-tab]").forEach((button) => button.addEventListener("click", () => {
    state.platformPaymentApprovalTab = button.dataset.paymentApprovalTab;
    state.selectedPaymentApprovalId = "";
    renderShell();
  }));
  document.querySelectorAll("[data-review-payment-approval]").forEach((button) => button.addEventListener("click", () => {
    state.selectedPaymentApprovalId = button.dataset.reviewPaymentApproval;
    renderShell();
  }));
  document.querySelector("[data-action='close-payment-approval-review']")?.addEventListener("click", () => {
    state.selectedPaymentApprovalId = "";
    renderShell();
  });
  document.querySelector("[data-action='close-fleet-job-results']")?.addEventListener("click", closeFleetJobResults);
  document.querySelector("[data-action='export-fleet-job-results']")?.addEventListener("click", exportFleetJobResults);
  document.querySelectorAll("[data-incident-action]").forEach((button) => button.addEventListener("click", () => updateFleetIncident(button.dataset.incidentKey, button.dataset.incidentAction)));
  document.querySelectorAll("[data-assign-incident]").forEach((button) => button.addEventListener("click", () => assignFleetIncident(button.dataset.assignIncident)));
  document.querySelector("#fleetRenewalRate")?.addEventListener("change", (event) => {
    state.fleetRenewalRate = Number(event.target.value);
    renderShell();
  });
  document.querySelector("#fleetRenewalPriceAdjustment")?.addEventListener("change", (event) => {
    state.fleetRenewalPriceAdjustment = Number(event.target.value);
    renderShell();
  });
  document.querySelectorAll("[data-renewal-preset]").forEach((button) => button.addEventListener("click", () => {
    const preset = button.dataset.renewalPreset;
    const values = preset === "conservative" ? [65, -5] : preset === "growth" ? [95, 8] : [85, 0];
    state.fleetRenewalRate = values[0];
    state.fleetRenewalPriceAdjustment = values[1];
    renderShell();
  }));
  document.querySelector("#fleetScenarioSaveForm")?.addEventListener("submit", saveFleetRenewalScenario);
  document.querySelectorAll("[data-apply-renewal-scenario]").forEach((button) => button.addEventListener("click", () => applyFleetRenewalScenario(button.dataset.applyRenewalScenario)));
  document.querySelectorAll("[data-delete-renewal-scenario]").forEach((button) => button.addEventListener("click", () => deleteFleetRenewalScenario(button.dataset.deleteRenewalScenario)));
  document.querySelector("#saccoApplicationAccessFilter")?.addEventListener("change", (event) => {
    state.saccoApplicationAccessFilter = event.target.value;
    resetSaccoApplicationTableSearch();
    renderShell();
  });
  document.querySelector("#saccoApplicationYearFilter")?.addEventListener("change", (event) => {
    state.saccoApplicationYearFilter = event.target.value;
    resetSaccoApplicationTableSearch();
    renderShell();
  });
  document.querySelector("#saccoApplicationMonthFilter")?.addEventListener("change", (event) => {
    state.saccoApplicationMonthFilter = event.target.value;
    resetSaccoApplicationTableSearch();
    renderShell();
  });
  document.querySelector("[data-action='clear-sacco-application-filters']")?.addEventListener("click", () => {
    state.saccoApplicationApprovalFilter = "";
    state.saccoApplicationAccessFilter = "";
    state.saccoApplicationYearFilter = "";
    state.saccoApplicationMonthFilter = "";
    resetSaccoApplicationTableSearch();
    renderShell();
  });
  document.querySelectorAll("[data-sacco-settings-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.saccoSettingsTab = button.dataset.saccoSettingsTab;
      renderShell();
    });
  });
  document.querySelectorAll("[data-member-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.memberTab = button.dataset.memberTab;
      renderShell();
    });
  });
  document.querySelectorAll("[data-module-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.moduleTabs[button.dataset.moduleTabView] = button.dataset.moduleTab;
      renderShell();
    });
  });
  document.querySelector("#paymentRequestSelect")?.addEventListener("change", (event) => {
    state.selectedPaymentRequestId = event.target.value;
    state.paymentRequestStatusMessage = "";
    state.paymentRequestStatusError = "";
    renderShell();
  });
  document.querySelector("#paymentRequestReason")?.addEventListener("input", (event) => {
    state.paymentRequestStatusReason = event.target.value;
  });
  document.querySelectorAll("[data-payment-request-status]").forEach((button) => {
    button.addEventListener("click", () => updatePaymentRequestStatus(button.dataset.paymentRequestStatus));
  });
  document.querySelector("#reconAttributionLineSelect")?.addEventListener("change", (event) => {
    state.selectedReconAttributionLineId = event.target.value;
    state.selectedReconAttributionAccountId = "";
    state.reconAttributionMessage = "";
    state.reconAttributionError = "";
    renderShell();
  });
  document.querySelector("#reconAttributionAccountSelect")?.addEventListener("change", (event) => {
    state.selectedReconAttributionAccountId = event.target.value;
  });
  document.querySelectorAll("[data-save-collection-account]").forEach((button) => {
    button.addEventListener("click", () => saveStatementLineCollectionAccount(button.dataset.saveCollectionAccount, false));
  });
  document.querySelectorAll("[data-clear-collection-account]").forEach((button) => {
    button.addEventListener("click", () => saveStatementLineCollectionAccount(button.dataset.clearCollectionAccount, true));
  });
  document.querySelector("#callbackAttributionSelect")?.addEventListener("change", (event) => {
    state.selectedCallbackAttributionId = event.target.value;
    state.selectedCallbackAttributionAccountId = "";
    state.callbackAttributionMessage = "";
    state.callbackAttributionError = "";
    renderShell();
  });
  document.querySelector("#callbackAttributionAccountSelect")?.addEventListener("change", (event) => {
    state.selectedCallbackAttributionAccountId = event.target.value;
  });
  document.querySelectorAll("[data-save-callback-account]").forEach((button) => {
    button.addEventListener("click", () => saveCallbackCollectionAccount(button.dataset.saveCallbackAccount, false));
  });
  document.querySelectorAll("[data-clear-callback-account]").forEach((button) => {
    button.addEventListener("click", () => saveCallbackCollectionAccount(button.dataset.clearCallbackAccount, true));
  });
  document.querySelectorAll("[data-save-funding-source]").forEach((button) => {
    button.addEventListener("click", () => saveFundingSource(button.dataset.saveFundingSource));
  });
  document.querySelectorAll("[data-cancel-funding-source]").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFundingSourceId = "";
      state.fundingSourceMessage = "";
      state.fundingSourceError = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-row-action='funding-source-edit']").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFundingSourceId = button.dataset.rowId;
      state.fundingSourceMessage = "";
      state.fundingSourceError = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-save-fund-type]").forEach((button) => {
    button.addEventListener("click", () => saveFundType(button.dataset.saveFundType));
  });
  document.querySelectorAll("[data-edit-fund-type]").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFundTypeId = button.dataset.editFundType;
      state.fundTypeMessage = "";
      state.fundTypeError = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-cancel-fund-type]").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFundTypeId = "";
      state.fundTypeMessage = "";
      state.fundTypeError = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-row-action='user-detail']").forEach((button) => {
    button.addEventListener("click", () => openUserDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='user-session-revoke']").forEach((button) => {
    button.addEventListener("click", () => revokeSelectedUserSession(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='tenant-detail']").forEach((button) => {
    button.addEventListener("click", () => openTenantDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='subscription-detail']").forEach((button) => {
    button.addEventListener("click", () => openSubscriptionDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='platform-transaction-detail']").forEach((button) => {
    button.addEventListener("click", () => openPlatformTransactionDetail(button.dataset.rowId));
  });
  document.querySelector("#platformTransactionFilters")?.addEventListener("submit", (event) => {
    event.preventDefault();
    state.platformTransactionSearch = value("platformTransactionSearch").trim();
    state.platformTransactionDateFrom = value("platformTransactionDateFrom");
    state.platformTransactionDateTo = value("platformTransactionDateTo");
    state.platformTransactionTenant = value("platformTransactionTenant");
    state.platformTransactionChannel = value("platformTransactionChannel");
    state.platformTransactionStatus = value("platformTransactionStatus");
    renderShell();
  });
  document.querySelector("[data-action='clear-platform-transaction-filters']")?.addEventListener("click", () => {
    state.platformTransactionSearch = "";
    state.platformTransactionDateFrom = "";
    state.platformTransactionDateTo = "";
    state.platformTransactionTenant = "";
    state.platformTransactionChannel = "";
    state.platformTransactionStatus = "";
    renderShell();
  });
  document.querySelector("[data-action='export-platform-transactions']")?.addEventListener("click", exportPlatformTransactions);
  document.querySelector("[data-action='clear-platform-transaction-form']")?.addEventListener("click", () => {
    state.platformTransactionMessage = "";
    state.platformTransactionError = "";
  });
  document.querySelector("#platformTransactionSaccoSearch")?.addEventListener("change", (event) => {
    const match = resolvePlatformTransactionSearch(event.target.value);
    if (!match) return;
    state.selectedSubscriptionId = match.id;
    state.platformTransactionSubscriptionId = match.id;
    renderShell();
  });
  document.querySelector("#platformTransactionSaccoSearch")?.addEventListener("input", (event) => {
    const match = resolvePlatformTransactionSearch(event.target.value);
    if (!match) return;
    document.getElementById("platformTransactionSubscriptionId").value = match.id;
    document.getElementById("selectedSubscriptionId").value = match.id;
    document.getElementById("selectedSubscriptionTenantId").value = match.tenantId || "";
  });
  document.querySelector("#billingTenantSelect")?.addEventListener("change", (event) => openBillingBreakdown(event.target.value));
  document.querySelector("#subscriptionYearFilter")?.addEventListener("change", (event) => {
    state.subscriptionYearFilter = event.target.value;
    renderShell();
  });
  document.querySelector("#subscriptionControlFilters")?.addEventListener("submit", (event) => {
    event.preventDefault();
    state.subscriptionControlSearch = value("subscriptionControlSearch").trim();
    state.subscriptionControlStatus = value("subscriptionControlStatus");
    renderShell();
  });
  document.querySelector("[data-action='clear-subscription-control-filters']")?.addEventListener("click", () => {
    state.subscriptionControlSearch = "";
    state.subscriptionControlStatus = "";
    renderShell();
  });
  document.querySelectorAll("[data-open-subscription-renewal]").forEach((button) => button.addEventListener("click", () => {
    state.selectedSubscriptionRenewalId = button.dataset.openSubscriptionRenewal;
    state.selectedSubscriptionId = button.dataset.openSubscriptionRenewal;
    state.selectedSubscriptionError = "";
    state.moduleTabs.subscriptions = "expiring";
    renderShell();
  }));
  document.querySelectorAll("[data-row-action='subscription-renewal']").forEach((button) => button.addEventListener("click", () => {
    state.selectedSubscriptionRenewalId = button.dataset.rowId;
    state.selectedSubscriptionId = button.dataset.rowId;
    state.selectedSubscriptionError = "";
    renderShell();
  }));
  document.querySelector("[data-action='close-subscription-renewal']")?.addEventListener("click", () => {
    state.selectedSubscriptionRenewalId = "";
    state.selectedSubscriptionError = "";
    renderShell();
  });
  document.querySelector("#subscriptionRenewalForm")?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const verifiedInput = /** @type {HTMLInputElement | null} */ (document.getElementById("subscriptionRenewalPaymentVerified"));
    const verified = Boolean(verifiedInput?.checked);
    const overrideReason = value("subscriptionRenewalOverrideReason").trim();
    if (!verified && !overrideReason) {
      state.selectedSubscriptionError = "Verify payment or provide an authorized administrative override reason.";
      renderShell();
      return;
    }
    await recordSubscriptionPayment(Number(value("subscriptionPaymentAmount") || 0));
    if (!state.selectedSubscriptionError) state.selectedSubscriptionRenewalId = "";
  });
  document.querySelector("#subscriptionYearSort")?.addEventListener("change", (event) => {
    state.subscriptionYearSort = event.target.value;
    renderShell();
  });
  document.querySelector("[data-action='clear-subscription-year-filter']")?.addEventListener("click", () => {
    state.subscriptionYearFilter = "";
    renderShell();
  });
  document.querySelectorAll("[data-assign-billing-item]").forEach((button) => {
    button.addEventListener("click", () => assignBillingItem());
  });
  document.querySelectorAll("[data-cancel-billing-item]").forEach((button) => {
    button.addEventListener("click", () => cancelBillingItem(button.dataset.cancelBillingItem));
  });
  document.querySelectorAll("[data-package-manage]").forEach((button) => {
    button.addEventListener("click", () => openPackageSetup(button.dataset.packageManage));
  });
  document.querySelectorAll("[data-row-action='member-detail']").forEach((button) => {
    button.addEventListener("click", () => {
      state.currentView = "members";
      openMemberDetail(button.dataset.rowId);
    });
  });
  document.querySelectorAll("[data-row-action='monthly-performance-detail']").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedMonthlyPerformanceId = button.dataset.rowId;
      renderShell();
    });
  });
  document.querySelectorAll("[data-row-action='finance-month-detail']").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFinanceMonth = button.dataset.rowId;
      state.selectedFinanceMemberId = "";
      state.selectedFinanceMetric = button.dataset.financeMetric || "transactionCount";
      renderShell();
    });
  });
  document.querySelectorAll("[data-row-action='finance-member-detail']").forEach((button) => {
    button.addEventListener("click", () => {
      state.selectedFinanceMonth = "";
      state.selectedFinanceMemberId = button.dataset.rowId;
      state.selectedFinanceMetric = button.dataset.financeMetric || "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-finance-member-column]").forEach((input) => {
    input.addEventListener("change", () => {
      const column = input.dataset.financeMemberColumn;
      const hidden = new Set(state.financeMemberHiddenColumns || []);
      if (input.checked) hidden.delete(column);
      else hidden.add(column);
      state.financeMemberHiddenColumns = [...hidden];
      renderShell();
    });
  });
  document.querySelectorAll("[data-action='open-monthly-performance-member']").forEach((button) => {
    button.addEventListener("click", () => {
      state.currentView = "members";
      openMemberDetail(button.dataset.memberId, "statement");
    });
  });
  document.querySelectorAll("[data-staff-statement-export='csv']").forEach((button) => {
    button.addEventListener("click", () => exportStaffMemberStatementCsv(button.dataset.memberId));
  });
  document.querySelectorAll("[data-staff-statement-export='excel']").forEach((button) => {
    button.addEventListener("click", () => exportStaffMemberStatementExcel(button.dataset.memberId));
  });
  document.querySelectorAll("[data-staff-statement-export='pdf']").forEach((button) => {
    button.addEventListener("click", () => exportStaffMemberStatementPdf(button.dataset.memberId));
  });
  document.querySelectorAll("[data-action='open-member-register']").forEach((button) => {
    button.addEventListener("click", () => {
      state.currentView = "members";
      state.memberTab = "register";
      state.memberListMessage = "";
      state.memberListError = "";
      renderShell();
    });
  });
  document.querySelectorAll("[data-action='download-selected-member-statement']").forEach((button) => {
    button.addEventListener("click", downloadSelectedMemberStatement);
  });
  document.querySelectorAll("[data-action='download-selected-member-statement-pdf']").forEach((button) => {
    button.addEventListener("click", downloadSelectedMemberStatementPdf);
  });
  document.querySelectorAll("[data-action='download-selected-member-statement-excel']").forEach((button) => {
    button.addEventListener("click", downloadSelectedMemberStatementExcel);
  });
  document.querySelectorAll("[data-action='export-member-list-excel']").forEach((button) => {
    button.addEventListener("click", exportMemberListExcel);
  });
  document.querySelectorAll("[data-action='export-member-list-pdf']").forEach((button) => {
    button.addEventListener("click", exportMemberListPdf);
  });
  document.querySelectorAll("[data-staff-statement-print]").forEach((button) => {
    button.addEventListener("click", () => window.print());
  });
  document.querySelectorAll("[data-row-action='member-statement-line']").forEach((button) => {
    button.addEventListener("click", () => openMemberStatementDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='member-fund-detail']").forEach((button) => {
    button.addEventListener("click", () => openMemberFundDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-member-loan-history]").forEach((button) => {
    button.addEventListener("click", () => openMemberLoanHistory(button.dataset.memberLoanHistory));
  });
  document.querySelectorAll("[data-action='close-loan-history']").forEach((element) => {
    element.addEventListener("click", closeMemberLoanHistory);
  });
  document.querySelectorAll("[data-action='close-fund-detail']").forEach((element) => {
    element.addEventListener("click", closeMemberFundDetail);
  });
  document.querySelectorAll("[data-action='close-statement-detail']").forEach((element) => {
    element.addEventListener("click", closeMemberStatementDetail);
  });
  document.querySelector("[data-member-statement-month]")?.addEventListener("change", (event) => {
    state.memberStatementMonth = event.target.value;
    renderShell();
  });
  document.querySelector("[data-member-statement-method]")?.addEventListener("change", (event) => {
    state.memberStatementMethod = event.target.value;
    renderShell();
  });
  document.querySelector("[data-member-statement-source]")?.addEventListener("change", (event) => {
    state.memberStatementSource = event.target.value;
    renderShell();
  });
  document.querySelector("[data-member-statement-sort]")?.addEventListener("change", (event) => {
    state.memberStatementSort = event.target.value;
    renderShell();
  });
  document.querySelectorAll("[data-action='member-statement-pdf']").forEach((button) => {
    button.addEventListener("click", exportMemberStatementPdf);
  });
  document.querySelectorAll("[data-action='member-statement-excel']").forEach((button) => {
    button.addEventListener("click", exportMemberStatementExcel);
  });
  document.querySelectorAll("[data-row-action='transaction-detail']").forEach((button) => {
    button.addEventListener("click", () => openTransactionDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='loan-detail']").forEach((button) => {
    button.addEventListener("click", () => openLoanDetail(button.dataset.rowId));
  });
  document.querySelector("[data-loan-status-filter]")?.addEventListener("change", (event) => {
    state.loanStatusFilter = event.target.value;
    renderShell();
  });
  document.querySelector("[data-loan-type-filter]")?.addEventListener("change", (event) => {
    state.loanTypeFilter = event.target.value;
    renderShell();
  });
  document.querySelectorAll("[data-row-action='complaint-detail']").forEach((button) => {
    button.addEventListener("click", () => openComplaintDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='complaint-chat']").forEach((button) => {
    button.addEventListener("click", () => openComplaintChat(button.dataset.rowId));
  });
  document.querySelectorAll("[data-chat-complaint-id]").forEach((button) => {
    button.addEventListener("click", () => selectChatThread(button.dataset.chatComplaintId));
  });
  document.querySelectorAll("[data-chat-search]").forEach((input) => {
    input.addEventListener("input", () => {
      state.chatFilters[input.dataset.chatSearch] = input.value;
      renderShell();
    });
  });
  document.querySelector("#chatComposerForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    sendChatMessage(event.currentTarget.dataset.threadId);
  });
  document.querySelector("#chatRoutingForm")?.addEventListener("submit", routeChatThread);
  document.querySelector("#memberNewChatForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    startMemberChatThread();
  });
  maybeAutoLoadChatMessages();
  document.querySelectorAll("[data-row-action='template-detail']").forEach((button) => {
    button.addEventListener("click", () => openTemplateDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='notification-acknowledge']").forEach((button) => {
    button.addEventListener("click", () => acknowledgeNotification(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='notification-retry']").forEach((button) => {
    button.addEventListener("click", () => retryNotificationDelivery(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='notification-detail']").forEach((button) => button.addEventListener("click", () => {
    state.selectedNotificationDeliveryId = button.dataset.rowId;
    renderShell();
  }));
  document.querySelector("[data-action='close-notification-delivery-detail']")?.addEventListener("click", () => {
    state.selectedNotificationDeliveryId = "";
    renderShell();
  });
  document.querySelectorAll("[data-notification-bulk-ack]").forEach((button) => {
    button.addEventListener("click", () => acknowledgeVisibleNotifications(button.dataset.notificationBulkAck));
  });
  document.querySelectorAll("[data-message-category]").forEach((button) => {
    button.addEventListener("click", () => setMessageCategory(button.dataset.messageCategory));
  });
  document.querySelectorAll("[data-message-repository-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      state.messageRepositoryTab = button.dataset.messageRepositoryTab;
      renderShell();
    });
  });
  document.querySelector("[data-send-sacco-message]")?.addEventListener("click", () => sendSaccoMessage());
  document.querySelector("[data-save-membership-calendar]")?.addEventListener("click", () => saveMembershipCalendar());
  document.getElementById("memberKycPolicyForm")?.addEventListener("submit", saveMemberKycPolicy);
  document.querySelector("[data-save-sacco-logo]")?.addEventListener("click", () => saveSaccoLogoSettings(false));
  document.querySelector("[data-clear-sacco-logo]")?.addEventListener("click", () => saveSaccoLogoSettings(true));
  document.querySelector("[data-download-mobile-approval]")?.addEventListener("click", () => downloadMobileNumberApprovalForm());
  document.querySelector("[data-save-mobile-approval]")?.addEventListener("click", () => saveMobileNumberApproval(false));
  document.querySelector("[data-clear-mobile-approval]")?.addEventListener("click", () => saveMobileNumberApproval(true));
  document.querySelector("[data-member-dues-filter]")?.addEventListener("change", (event) => {
    state.memberDuesFilter = event.target.value;
    renderShell();
  });
  document.querySelector("[data-member-subscription-year]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(event.target.value);
    state.memberDuesDetailsId = "";
    state.memberDuesCashDialogId = "";
    state.subscriptionPaymentDialogId = "";
    renderShell();
  });
  document.querySelector("[data-member-subscription-month]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(undefined, event.target.value);
    state.memberDuesDetailsId = "";
    state.memberDuesCashDialogId = "";
    state.subscriptionPaymentDialogId = "";
    renderShell();
  });
  document.querySelector("[data-pay-member-dues]")?.addEventListener("click", () => recordMemberDuesPayment());
  document.querySelector("[data-member-dues-select]")?.addEventListener("change", (event) => {
    state.selectedMemberDuesId = event.target.value;
    renderShell();
  });
  document.querySelectorAll("[data-member-dues-pay]").forEach((button) => {
    button.addEventListener("click", () => selectMemberDuesPayment(button.dataset.memberDuesPay));
  });
  document.querySelectorAll("[data-member-dues-cash]").forEach((button) => {
    button.addEventListener("click", () => openMemberDuesCashDialog(button.dataset.memberDuesCash));
  });
  document.querySelectorAll("[data-member-dues-details]").forEach((button) => {
    button.addEventListener("click", () => openMemberDuesDetailsDialog(button.dataset.memberDuesDetails));
  });
  document.querySelector("#memberDuesCashForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    recordMemberDuesPayment();
  });
  document.querySelectorAll("[data-action='close-member-dues-cash-dialog']").forEach((button) => {
    button.addEventListener("click", closeMemberDuesCashDialog);
  });
  document.querySelectorAll("[data-action='close-member-dues-details-dialog']").forEach((button) => {
    button.addEventListener("click", closeMemberDuesDetailsDialog);
  });
  document.querySelectorAll("[data-member-dues-mobile-money]").forEach((button) => {
    button.addEventListener("click", () => openSubscriptionPaymentDialog(button.dataset.memberDuesMobileMoney));
  });
  document.querySelectorAll("[data-member-dues-participation]").forEach((button) => {
    button.addEventListener("click", () => setMemberDuesParticipation(button.dataset.memberDuesParticipation, button.dataset.participationStatus));
  });
  document.querySelector("#memberSubscriptionPaymentForm")?.addEventListener("submit", initiateMemberDuesMobileMoney);
  document.querySelectorAll("[data-action='close-subscription-payment-dialog']").forEach((button) => {
    button.addEventListener("click", closeSubscriptionPaymentDialog);
  });
  document.querySelector("[data-create-savings-transfer]")?.addEventListener("click", () => createSavingsTransfer());
  document.querySelector("[data-create-group-deduction]")?.addEventListener("click", () => createGroupDeduction());
  document.querySelectorAll("[data-decide-savings-transfer]").forEach((button) => {
    button.addEventListener("click", () => decideSavingsTransfer(button.dataset.decideSavingsTransfer, button.dataset.decision));
  });
  document.querySelectorAll("[data-reverse-savings-transfer]").forEach((button) => {
    button.addEventListener("click", () => reverseSavingsTransfer(button.dataset.reverseSavingsTransfer));
  });
  document.querySelectorAll("[data-toggle-sacco-channel]").forEach((button) => {
    button.addEventListener("click", () => toggleSaccoChannel(button.dataset.toggleSaccoChannel, button.dataset.channelEnabled === "true"));
  });
  document.querySelectorAll("[data-row-action='welfare-claim-detail']").forEach((button) => {
    button.addEventListener("click", () => openWelfareClaimDetail(button.dataset.rowId));
  });
  document.querySelectorAll("[data-row-action='governance-meeting-detail']").forEach((button) => {
    button.addEventListener("click", () => openGovernanceMeetingDetail(button.dataset.rowId));
  });
  document.querySelector("[data-action='close-user-detail']")?.addEventListener("click", () => {
    state.selectedUserId = "";
    state.selectedUserRoles = [];
    state.selectedUserSessions = [];
    state.selectedUserPasswordResets = [];
    state.selectedUserResetToken = "";
    state.selectedUserResetExpiresAt = "";
    state.selectedUserMessage = "";
    state.selectedUserError = "";
    renderShell();
  });
  document.querySelectorAll("[data-save-collection-mode]").forEach((button) => {
    button.addEventListener("click", () => saveCollectionMode(button.dataset.saveCollectionMode));
  });
  document.querySelectorAll("[data-save-collection-settings]").forEach((button) => {
    button.addEventListener("click", () => saveCollectionSettings(button.dataset.saveCollectionSettings));
  });
  document.querySelectorAll("[data-add-collection-account]").forEach((button) => {
    button.addEventListener("click", () => saveCollectionAccount(button.dataset.accountTenantId || ""));
  });
  document.querySelectorAll("[data-remove-collection-account]").forEach((button) => {
    button.addEventListener("click", () => removeCollectionAccount(button.dataset.removeCollectionAccount, button.dataset.accountTenantId || ""));
  });
  document.querySelectorAll("[data-update-collection-account]").forEach((button) => {
    button.addEventListener("click", () => updateCollectionAccount(button.dataset.updateCollectionAccount, button.dataset.accountTenantId || ""));
  });
  document.querySelectorAll("[data-add-platform-mobile-money-account]").forEach((button) => {
    button.addEventListener("click", () => savePlatformMobileMoneyAccount());
  });
  document.querySelectorAll("[data-remove-platform-mobile-money-account]").forEach((button) => {
    button.addEventListener("click", () => removePlatformMobileMoneyAccount(button.dataset.removePlatformMobileMoneyAccount));
  });
  document.querySelector("[data-action='close-tenant-detail']")?.addEventListener("click", () => {
    state.selectedTenantId = "";
    state.selectedTenant = null;
    state.selectedTenantProfile = null;
    state.selectedTenantPaymentAccounts = [];
    state.selectedTenantOfficials = [];
    state.selectedTenantMembers = [];
    state.selectedTenantMessage = "";
    state.selectedTenantError = "";
    renderShell();
  });
  document.querySelector("[data-action='open-member-registration-for-tenant']")?.addEventListener("click", () => {
    state.memberFormTenantId = state.selectedTenantId || "";
    state.currentView = "members";
    state.memberTab = "register";
    renderShell();
  });
  document.querySelector("[data-action='close-subscription-detail']")?.addEventListener("click", () => {
    state.selectedSubscriptionId = "";
    state.selectedSubscriptionMessage = "";
    state.selectedSubscriptionError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-package-setup']")?.addEventListener("click", () => {
    state.selectedPackageId = "";
    state.selectedPackageMessage = "";
    state.selectedPackageError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-member-detail']")?.addEventListener("click", () => {
    state.selectedMemberId = "";
    state.selectedMember = null;
    state.selectedMemberStatement = null;
    state.selectedMemberNextOfKin = [];
    state.selectedMemberBeneficiaries = [];
    state.selectedMemberDocuments = [];
    state.selectedMemberMessage = "";
    state.selectedMemberError = "";
    state.memberTab = "list";
    renderShell();
  });
  document.querySelector("[data-action='close-monthly-performance-detail']")?.addEventListener("click", () => {
    state.selectedMonthlyPerformanceId = "";
    renderShell();
  });
  document.querySelector("[data-action='close-finance-month-detail']")?.addEventListener("click", () => {
    state.selectedFinanceMonth = "";
    state.selectedFinanceMemberId = "";
    state.selectedFinanceMetric = "";
    renderShell();
  });
  document.querySelector("[data-action='close-transaction-detail']")?.addEventListener("click", () => {
    state.selectedTransactionId = "";
    state.selectedTransactionReceipt = null;
    state.selectedTransactionMessage = "";
    state.selectedTransactionError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-loan-detail']")?.addEventListener("click", () => {
    state.selectedLoanId = "";
    state.selectedLoanGuarantors = [];
    state.selectedLoanRepayments = [];
    state.selectedLoanSchedule = [];
    state.selectedLoanMessage = "";
    state.selectedLoanError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-complaint-detail']")?.addEventListener("click", () => {
    state.selectedComplaintId = "";
    state.selectedComplaintMessage = "";
    state.selectedComplaintError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-template-detail']")?.addEventListener("click", () => {
    state.selectedTemplateId = "";
    state.selectedTemplateMessage = "";
    state.selectedTemplateError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-welfare-claim-detail']")?.addEventListener("click", () => {
    state.selectedWelfareClaimId = "";
    state.selectedWelfareClaimMessage = "";
    state.selectedWelfareClaimError = "";
    renderShell();
  });
  document.querySelector("[data-action='close-governance-meeting-detail']")?.addEventListener("click", () => {
    state.selectedMeetingId = "";
    state.selectedMeetingMessage = "";
    state.selectedMeetingError = "";
    renderShell();
  });
  document.querySelector("#addUserForm")?.addEventListener("submit", createUserFromForm);
  document.querySelector("#userProfileForm")?.addEventListener("submit", saveSelectedUserProfile);
  document.querySelector("#userRoleForm")?.addEventListener("submit", saveSelectedUserRole);
  document.querySelectorAll("[data-user-status]").forEach((button) => {
    button.addEventListener("click", () => updateSelectedUserStatus(button.dataset.rowId, button.dataset.userStatus));
  });
  document.querySelectorAll("[data-user-mfa]").forEach((button) => {
    button.addEventListener("click", () => updateSelectedUserMfa(button.dataset.rowId, button.dataset.userMfa === "true"));
  });
  document.querySelectorAll("[data-user-delete]").forEach((button) => {
    button.addEventListener("click", () => deleteSelectedUser(button.dataset.userDelete));
  });
  document.querySelectorAll("[data-user-revoke-sessions]").forEach((button) => {
    button.addEventListener("click", () => revokeSelectedUserSessions(button.dataset.userRevokeSessions));
  });
  document.querySelectorAll("[data-user-password-reset]").forEach((button) => {
    button.addEventListener("click", () => requestSelectedUserPasswordReset(button.dataset.userPasswordReset));
  });
  document.querySelectorAll("[data-role-checkbox]").forEach((input) => {
    input.addEventListener("change", () => {
      const selected = dataRows("users").find((user) => user.id === state.selectedUserId);
      const platformOnly = input.dataset.roleCheckbox === "selected" ? selected?.tenantId === "tenant_platform" : isPlatform();
      const name = input.dataset.roleCheckbox === "selected" ? "selectedUserRoleIds" : "newUserRoleIds";
      const preview = document.getElementById(input.dataset.roleCheckbox === "selected" ? "selectedUserRolePreview" : "newUserRolePreview");
      if (preview) {
        preview.textContent = roleSummaryTextFor(
          checkedRoleIds(name),
          filterRolesForScope(dataRows("roles"), platformOnly, state.user?.tenantId),
          platformOnly
        );
      }
    });
  });
  document.querySelectorAll("[data-rich-editor]").forEach((editor) => {
    syncRichTextEditorValue(editor.dataset.richEditor);
    editor.addEventListener("input", () => syncRichTextEditorValue(editor.dataset.richEditor));
    editor.addEventListener("keydown", (event) => {
      if (event.key !== "Tab") return;
      event.preventDefault();
      const keyboardEvent = /** @type {KeyboardEvent} */ (event);
      runRichTextEditorCommand(editor.dataset.richEditor, keyboardEvent.shiftKey ? "outdent" : "indent");
    });
    editor.addEventListener("paste", (event) => {
      event.preventDefault();
      const pasteEvent = /** @type {ClipboardEvent} */ (event);
      const text = pasteEvent.clipboardData?.getData("text/plain") || "";
      document.execCommand("insertText", false, richTextAllowedPasteText(editor, text));
      syncRichTextEditorValue(editor.dataset.richEditor);
    });
  });
  document.querySelectorAll("[data-rich-editor-command]").forEach((button) => {
    const eventName = ["SELECT", "INPUT"].includes(button.tagName) ? "change" : "click";
    button.addEventListener(eventName, () => runRichTextEditorCommand(button.dataset.richEditorTarget, button.dataset.richEditorCommand, button.value));
  });
  document.querySelectorAll("[data-governance-chair-search]").forEach((input) => {
    input.addEventListener("input", syncGovernanceChairpersonMemberSelection);
    input.addEventListener("change", syncGovernanceChairpersonMemberSelection);
  });
  document.querySelector("#memberRegistrationForm")?.addEventListener("submit", createMemberFromForm);
  document.querySelector("#newMemberTenantId")?.addEventListener("change", (event) => {
    state.memberFormTenantId = event.target.value || "";
    renderShell();
  });
  document.querySelector("#memberDocumentForm")?.addEventListener("submit", createMemberDocumentFromForm);
  document.querySelector("#platformSaccoForm")?.addEventListener("submit", createPlatformSacco);
  document.querySelector("#trialExtensionForm")?.addEventListener("submit", extendSelectedTenantTrial);
  document.querySelector("#newTenantName")?.addEventListener("input", updateGeneratedSaccoCode);
  document.querySelector("#newTenantCountry")?.addEventListener("change", () => syncCountryCurrency("newTenantCountry", "newTenantCurrencyCode"));
  syncCountryCurrency("newTenantCountry", "newTenantCurrencyCode");
  updateGeneratedSaccoCode();
  document.querySelector("#publicSaccoRegistrationForm")?.addEventListener("submit", submitPublicSaccoRegistration);
  document.querySelector("#publicTenantName")?.addEventListener("input", () => {
    const input = document.getElementById("publicTenantCode");
    if (input) input.value = generatedSaccoCode(value("publicTenantName"));
  });
  document.querySelector("#publicTenantCountry")?.addEventListener("change", () => syncCountryCurrency("publicTenantCountry", "publicTenantCurrencyCode"));
  syncCountryCurrency("publicTenantCountry", "publicTenantCurrencyCode");
  document.querySelector("#transactionForm")?.addEventListener("submit", createTransactionFromForm);
  document.querySelector("#newTransactionMemberId")?.addEventListener("change", syncTransactionLoanBalance);
  document.querySelector("#newTransactionType")?.addEventListener("change", syncTransactionLoanBalance);
  document.querySelector("#newTransactionAmount")?.addEventListener("input", syncTransactionLoanBalance);
  document.querySelector("#newTransactionChannel")?.addEventListener("change", syncTransactionPaymentProvider);
  syncTransactionLoanBalance();
  syncTransactionPaymentProvider();
  document.querySelector("#loanApplicationForm")?.addEventListener("submit", createLoanFromForm);
  document.querySelector("#loanGuarantorForm")?.addEventListener("submit", addLoanGuarantor);
  document.querySelector("#loanGuarantorSignatureForm")?.addEventListener("submit", markLoanGuarantorSigned);
  document.querySelector("#loanAppraisalForm")?.addEventListener("submit", recordLoanAppraisal);
  document.querySelector("#loanRepaymentForm")?.addEventListener("submit", recordLoanRepayment);
  document.querySelector("#complaintForm")?.addEventListener("submit", createComplaintFromForm);
  document.querySelector("#complaintStatusForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    saveComplaintStatus();
  });
  document.querySelector("#notificationTemplateForm")?.addEventListener("submit", createNotificationTemplate);
  document.querySelector("#notificationTemplateEditForm")?.addEventListener("submit", saveNotificationTemplate);
  document.querySelector("#platformSecurityPolicyForm")?.addEventListener("submit", savePlatformSecurityPolicy);
  document.querySelector("#platformMobileMoneyConfigForm")?.addEventListener("submit", savePlatformMobileMoneyConfig);
  document.querySelector("#platformProfileForm")?.addEventListener("submit", savePlatformProfile);
  document.querySelector("#branchSetupForm")?.addEventListener("submit", createBranchFromForm);
  document.querySelectorAll("[data-product-form]").forEach((form) => form.addEventListener("submit", createFinancialProduct));
  document.querySelectorAll("[data-account-form]").forEach((form) => form.addEventListener("submit", openFinancialAccount));
  document.querySelector("#memberLoanForm")?.addEventListener("submit", submitMemberLoan);
  document.querySelector("#memberAddGuarantorForm")?.addEventListener("submit", addMemberLoanGuarantor);
  document.querySelectorAll("[data-guarantor-search]").forEach((button) => {
    button.addEventListener("click", () => searchMemberGuarantors(button.dataset.guarantorSearch));
  });
  document.querySelector("[data-member-payment-purpose]")?.addEventListener("change", syncMemberPaymentPurposeContext);
  syncMemberPaymentPurposeContext();
  document.querySelector("#memberPaymentForm")?.addEventListener("submit", postMemberPayment);
  document.querySelector("#memberComplaintForm")?.addEventListener("submit", submitMemberComplaint);
  document.querySelector("#memberPrivacyConsentForm")?.addEventListener("submit", saveMemberPrivacyConsents);
  document.querySelector("#memberPrivacyRequestForm")?.addEventListener("submit", submitMemberPrivacyRequest);
  document.querySelector("#welfareClaimForm")?.addEventListener("submit", submitWelfareClaim);
  document.querySelector("#expenseForm")?.addEventListener("submit", postExpense);
  document.querySelector("#assetForm")?.addEventListener("submit", registerAsset);
  document.querySelector("#governanceMeetingForm")?.addEventListener("submit", createGovernanceMeeting);
  document.querySelector("#governanceMeetingUpdateForm")?.addEventListener("submit", updateGovernanceMeeting);
  document.querySelector("#governanceResolutionForm")?.addEventListener("submit", createGovernanceResolution);
  document.querySelector("[data-action='export-governance-meeting-pdf']")?.addEventListener("click", exportGovernanceMeetingPdf);
  document.querySelector("[data-governance-cycle-year]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(event.target.value);
    state.selectedMeetingId = "";
    renderShell();
  });
  document.querySelector("[data-governance-cycle-month]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(undefined, event.target.value);
    state.selectedMeetingId = "";
    renderShell();
  });
  document.querySelector("[data-report-cycle-year]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(event.target.value);
    renderShell();
  });
  document.querySelector("[data-report-cycle-month]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(undefined, event.target.value);
    renderShell();
  });
  document.querySelector("[data-platform-dashboard-year]")?.addEventListener("change", (event) => {
    state.platformDashboardYear = event.target.value;
    renderShell();
  });
  document.querySelector("[data-sacco-cycle-year]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(event.target.value);
    state.selectedMeetingId = "";
    state.memberDuesDetailsId = "";
    state.memberDuesCashDialogId = "";
    state.subscriptionPaymentDialogId = "";
    renderShell();
  });
  document.querySelector("[data-sacco-cycle-month]")?.addEventListener("change", (event) => {
    setSaccoCycleSelection(undefined, event.target.value);
    state.selectedMeetingId = "";
    state.memberDuesDetailsId = "";
    state.memberDuesCashDialogId = "";
    state.subscriptionPaymentDialogId = "";
    renderShell();
  });
  document.querySelector("[data-report-member-form-select]")?.addEventListener("change", (event) => {
    state.reportMemberFormMemberId = event.target.value;
    state.reportExportMessage = "";
    state.reportExportError = "";
    renderShell();
  });
  document.querySelector("[data-action='export-secretary-report-pdf']")?.addEventListener("click", exportSecretaryReportPdf);
  document.querySelector("[data-action='open-member-registration-report']")?.addEventListener("click", () => {
    state.moduleTabs.reports = "member-form";
    state.reportExportMessage = "";
    state.reportExportError = "";
    renderShell();
  });
  document.querySelector("[data-action='export-member-registration-form-pdf']")?.addEventListener("click", exportMemberRegistrationFormPdf);
  document.querySelector("[data-action='export-member-registration-forms-pdf']")?.addEventListener("click", exportMemberRegistrationFormsPdf);
  document.querySelector("[data-action='open-selected-member-documents']")?.addEventListener("click", (event) => {
    const memberId = event.currentTarget.dataset.memberId || value("reportMemberFormMemberId") || state.reportMemberFormMemberId || state.selectedMemberId || state.selectedMember?.id;
    if (memberId) {
      state.currentView = "members";
      openMemberDetail(memberId, "contacts");
    }
  });
  document.querySelector("#memberStatusForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    runMemberDecision("custom");
  });
  document.querySelector("#memberProfileForm")?.addEventListener("submit", saveMemberProfile);
  document.querySelector("#memberSelfProfileForm")?.addEventListener("submit", saveMemberContact);
  document.querySelector("#memberProfilePhotoForm")?.addEventListener("submit", uploadMemberProfilePhoto);
  document.querySelector("#memberStaffLinkForm")?.addEventListener("submit", saveMemberStaffLink);
  document.querySelector("#tenantStatusForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    saveTenantStatus(value("selectedTenantStatus"));
  });
  document.querySelectorAll("[data-assign-sacco-official]").forEach((button) => {
    button.addEventListener("click", () => assignSaccoOfficial(button.dataset.assignSaccoOfficial));
  });
  document.querySelector("#addTenantMemberForm")?.addEventListener("submit", addTenantMember);
  document.querySelectorAll("[data-approve-tenant-member]").forEach((button) => {
    button.addEventListener("click", () => approveTenantMember(button.dataset.approveTenantMember));
  });
  document.querySelectorAll("[data-reject-tenant-member]").forEach((button) => {
    button.addEventListener("click", () => rejectTenantMember(button.dataset.rejectTenantMember));
  });
  document.querySelectorAll("[data-reactivate-tenant-member]").forEach((button) => {
    button.addEventListener("click", () => reactivateTenantMember(button.dataset.reactivateTenantMember));
  });
  document.querySelectorAll("[data-verify-member-kyc]").forEach((button) => {
    button.addEventListener("click", () => verifyMemberKyc(button.dataset.verifyMemberKyc));
  });
  document.querySelectorAll("[data-reject-member-kyc]").forEach((button) => {
    button.addEventListener("click", () => rejectMemberKyc(button.dataset.rejectMemberKyc));
  });
  document.querySelectorAll("[data-grant-official-staff]").forEach((button) => {
    button.addEventListener("click", () => grantOfficialStaffAccess(button.dataset.memberId, button.dataset.grantOfficialStaff));
  });
  document.querySelector("#deleteTenantForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    deleteSelectedSacco(value("deleteTenantConfirmCode"));
  });
  document.querySelector("#tenantDetailsForm")?.addEventListener("submit", saveSelectedTenantDetails);
  document.querySelector("#subscriptionPaymentForm")?.addEventListener("submit", (event) => {
    event.preventDefault();
    if (document.getElementById("platformTransactionSubscriptionId")) recordPlatformSubscriptionPayment();
    else recordSubscriptionPayment();
  });
  document.querySelector("[data-subscription-payment-mode]")?.addEventListener("change", syncSubscriptionPaymentMode);
  document.querySelector("[data-subscription-member-slots]")?.addEventListener("input", syncSubscriptionPaymentMode);
  document.querySelector("#subscriptionPaymentChannel")?.addEventListener("change", syncSubscriptionPaymentChannel);
  syncSubscriptionPaymentChannel();
  document.querySelector("#savingsImportCsv")?.addEventListener("input", (event) => { state.savingsImportCsv = event.target.value; });
  document.querySelector("[data-action='download-savings-template']")?.addEventListener("click", downloadSavingsImportTemplate);
  document.querySelector("[data-action='validate-savings-import']")?.addEventListener("click", () => importSavingsDeposits(true));
  document.querySelector("[data-action='import-savings-deposits']")?.addEventListener("click", () => importSavingsDeposits(false));
  document.querySelector("#memberImportCsv")?.addEventListener("input", (event) => { state.memberImportCsv = event.target.value; });
  document.querySelector("[data-action='download-member-template']")?.addEventListener("click", downloadMemberImportTemplate);
  document.querySelector("[data-action='validate-member-import']")?.addEventListener("click", () => importMembersFromCsv(true));
  document.querySelector("[data-action='import-members']")?.addEventListener("click", () => importMembersFromCsv(false));
  document.querySelector("#packageSetupForm")?.addEventListener("submit", savePackageSetup);
  document.querySelectorAll("[data-tenant-status]").forEach((button) => {
    button.addEventListener("click", () => saveTenantStatus(button.dataset.tenantStatus));
  });
  document.querySelectorAll("[data-subscription-action]").forEach((button) => {
    button.addEventListener("click", () => runSubscriptionAction(button.dataset.subscriptionAction));
  });
  document.querySelectorAll("[data-member-decision]").forEach((button) => {
    button.addEventListener("click", () => runMemberDecision(button.dataset.memberDecision));
  });
  document.querySelectorAll("[data-send-member-credentials]").forEach((button) => {
    button.addEventListener("click", () => sendMemberActivationCredentials(button.dataset.memberId, button.dataset.sendMemberCredentials));
  });
  document.querySelectorAll("[data-transaction-action]").forEach((button) => {
    button.addEventListener("click", () => runTransactionAction(button.dataset.transactionAction));
  });
  document.querySelectorAll("[data-approve-transaction]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalTransaction(button.dataset.approveTransaction, "approve"));
  });
  document.querySelectorAll("[data-reject-transaction]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalTransaction(button.dataset.rejectTransaction, "reject"));
  });
  document.querySelectorAll("[data-approve-repayment]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalRepayment(button.dataset.approveRepayment, button.dataset.repaymentLoan, "approve"));
  });
  document.querySelectorAll("[data-reject-repayment]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalRepayment(button.dataset.rejectRepayment, button.dataset.repaymentLoan, "reject"));
  });
  document.querySelectorAll("[data-approve-loan]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalLoan(button.dataset.approveLoan, "approve"));
  });
  document.querySelectorAll("[data-reject-loan]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalLoan(button.dataset.rejectLoan, "reject"));
  });
  document.querySelectorAll("[data-approve-member]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalMember(button.dataset.approveMember, "approve"));
  });
  document.querySelectorAll("[data-reject-member]").forEach((button) => {
    button.addEventListener("click", () => decideApprovalMember(button.dataset.rejectMember, "reject"));
  });
  document.querySelectorAll("[data-loan-action]").forEach((button) => {
    button.addEventListener("click", () => runLoanAction(button.dataset.loanAction));
  });
  document.querySelectorAll("[data-complaint-status]").forEach((button) => {
    button.addEventListener("click", () => saveComplaintStatus(button.dataset.complaintStatus));
  });
  document.querySelectorAll("[data-welfare-claim-action]").forEach((button) => {
    button.addEventListener("click", () => runWelfareClaimAction(button.dataset.welfareClaimAction));
  });
  document.querySelectorAll("[data-member-guarantor-action]").forEach((button) => {
    button.addEventListener("click", () => decideMemberGuarantor(button.dataset.rowId, button.dataset.memberGuarantorAction));
  });
  document.querySelectorAll("[data-document-retention-action]").forEach((button) => {
    button.addEventListener("click", () => updateMemberDocumentRetention(button.dataset.rowId, button.dataset.documentRetentionAction));
  });
  document.querySelectorAll("[data-document-view]").forEach((button) => {
    button.addEventListener("click", () => viewMemberDocument(button.dataset.documentView));
  });
  document.querySelectorAll("[data-member-notification-acknowledge]").forEach((button) => {
    button.addEventListener("click", () => acknowledgeMemberNotification(button.dataset.memberNotificationAcknowledge));
  });
  document.querySelectorAll("[data-toggle-member-channel]").forEach((button) => {
    button.addEventListener("click", () => toggleMemberChannel(button.dataset.toggleMemberChannel, button.dataset.channelEnabled === "true"));
  });
  document.querySelectorAll("[data-toggle-guarantor-listing]").forEach((button) => {
    button.addEventListener("click", () => toggleGuarantorListing(button.dataset.toggleGuarantorListing === "true"));
  });
  document.querySelectorAll("[data-member-draft-save]").forEach((button) => {
    button.addEventListener("click", () => saveMemberDraftFromForm(button.dataset.memberDraftSave));
  });
  document.querySelectorAll("[data-member-draft-sync]").forEach((button) => {
    button.addEventListener("click", () => syncMemberDraft(button.dataset.memberDraftSync));
  });
  document.querySelectorAll("[data-member-draft-discard]").forEach((button) => {
    button.addEventListener("click", () => discardMemberDraft(button.dataset.memberDraftDiscard));
  });
  document.querySelectorAll("[data-payment-provider-status]").forEach((button) => {
    button.addEventListener("click", () => refreshPaymentRequestProviderStatus(button.dataset.paymentProviderStatus));
  });
  document.querySelectorAll("[data-chat-retry]").forEach((button) => {
    button.addEventListener("click", () => {
      const threadId = button.dataset.chatRetry || state.selectedComplaintId;
      state.chatError = "";
      if (threadId) loadChatMessages(threadId);
      else refreshChatThreads().then(() => renderShell());
    });
  });
  document.querySelectorAll("[data-action='refresh']").forEach((button) => button.addEventListener("click", refreshAll));
  document.querySelectorAll("[data-action='refresh-member']").forEach((button) => button.addEventListener("click", refreshMember));
  document.querySelectorAll("[data-action='export-summary']").forEach((button) => button.addEventListener("click", exportSummaryPdf));
  document.querySelectorAll("[data-action='toggle-finance-chart-zoom']").forEach((button) => button.addEventListener("click", () => {
    state.financeSavingsChartZoomed = !state.financeSavingsChartZoomed;
    renderShell();
  }));
  document.querySelectorAll("[data-action='export-finance-deposits-chart-pdf']").forEach((button) => button.addEventListener("click", exportFinanceDepositsChartPdf));
  document.querySelectorAll("[data-action='toggle-session-menu']").forEach((button) => button.addEventListener("click", () => {
    state.sessionMenuOpen = !state.sessionMenuOpen;
    state.helpMenuOpen = false;
    state.accountMenuOpen = false;
    state.quickSearchActiveId = "";
    renderShell();
  }));
  document.querySelectorAll("[data-action='toggle-help-menu']").forEach((button) => button.addEventListener("click", () => {
    state.helpMenuOpen = !state.helpMenuOpen;
    state.sessionMenuOpen = false;
    state.accountMenuOpen = false;
    state.quickSearchActiveId = "";
    renderShell();
  }));
  document.querySelectorAll("[data-action='toggle-account-menu']").forEach((button) => button.addEventListener("click", () => {
    state.accountMenuOpen = !state.accountMenuOpen;
    state.sessionMenuOpen = false;
    state.helpMenuOpen = false;
    state.quickSearchActiveId = "";
    renderShell();
  }));
  document.querySelectorAll("[data-action='open-security-settings']").forEach((button) => button.addEventListener("click", openSecuritySettings));
  document.querySelectorAll("[data-action='open-member-security']").forEach((button) => button.addEventListener("click", openMemberSecurity));
  document.querySelectorAll("[data-action='open-account-profile']").forEach((button) => button.addEventListener("click", openAccountProfile));
  document.querySelectorAll("[data-action='open-help-complaints']").forEach((button) => button.addEventListener("click", openHelpComplaints));
  document.querySelectorAll("[data-action='open-help-notifications']").forEach((button) => button.addEventListener("click", openHelpNotifications));
  document.querySelectorAll("[data-action='open-help-security']").forEach((button) => button.addEventListener("click", openHelpSecurity));
  document.querySelectorAll("[data-action='extend-session']").forEach((button) => button.addEventListener("click", extendSession));
  document.querySelectorAll("[data-action='toggle-current-mfa']").forEach((button) => button.addEventListener("click", () => updateCurrentUserMfa(button.dataset.mfaEnabled === "true")));
  document.querySelectorAll("[data-action='logout']").forEach((button) => button.addEventListener("click", logout));
  document.querySelectorAll("[data-action='clear-search']").forEach((button) => button.addEventListener("click", () => {
    state.search = "";
    state.tableState = {};
    renderShell();
  }));
  document.querySelectorAll("[data-action='clear-notification-filters']").forEach((button) => button.addEventListener("click", () => {
    state.notificationFilters = { status: "all", channel: "all", provider: "all", tenantId: "all", date: "" };
    state.tableState = {};
    renderShell();
  }));
  document.querySelectorAll("[data-action='check-notification-provider-status']").forEach((button) => {
    button.addEventListener("click", checkNotificationProviderStatus);
  });
  document.querySelectorAll("[data-action='run-mobile-money-reconciliation']").forEach((button) => {
    button.addEventListener("click", runMobileMoneyReconciliation);
  });
  document.querySelectorAll("[data-notification-filter]").forEach((input) => input.addEventListener("input", updateNotificationFilter));
  document.querySelectorAll("select[data-notification-filter]").forEach((select) => select.addEventListener("change", updateNotificationFilter));
  document.querySelectorAll("[data-table-search]").forEach((input) => input.addEventListener("input", (event) => {
    const tableKey = event.target.dataset.tableSearch;
    state.tableState[tableKey] = { ...(state.tableState[tableKey] || {}), search: event.target.value, page: 1, pageSize: state.tableState[tableKey]?.pageSize || 10 };
    if (highVolumeTableConfig(tableKey)) {
      scheduleServerTableSearch(tableKey);
      return;
    }
    renderShell();
  }));
  document.querySelectorAll("[data-table-page-size]").forEach((select) => select.addEventListener("change", (event) => {
    const tableKey = event.target.dataset.tablePageSize;
    state.tableState[tableKey] = { ...(state.tableState[tableKey] || {}), pageSize: Number(event.target.value || 10), page: 1 };
    renderShell();
  }));
  document.querySelectorAll("[data-table-page]").forEach((button) => button.addEventListener("click", () => {
    const tableKey = button.dataset.tablePage;
    state.tableState[tableKey] = { ...(state.tableState[tableKey] || {}), page: Number(button.dataset.page || 1), pageSize: state.tableState[tableKey]?.pageSize || 10 };
    renderShell();
  }));
  document.querySelectorAll("[data-server-table-page]").forEach((button) => button.addEventListener("click", () => {
    loadServerTablePage(button.dataset.serverTablePage, button.dataset.page);
  }));
  document.querySelectorAll("[data-server-table-sort]").forEach((button) => button.addEventListener("click", () => {
    const tableKey = button.dataset.serverTableSort;
    state.tableState[tableKey] = {
      ...(state.tableState[tableKey] || {}),
      sort: button.dataset.sort,
      direction: button.dataset.direction,
      page: 1
    };
    loadServerTablePage(tableKey, 0);
  }));
  document.querySelectorAll("[data-action='toggle-sidebar']").forEach((button) => button.addEventListener("click", () => document.querySelector(".app-shell")?.classList.toggle("sidebar-open")));
  document.querySelector("#globalSearch")?.addEventListener("input", (event) => {
    state.search = event.target.value;
    state.quickSearchActiveId = "";
    schedulePlatformQuickSearch(state.search);
    if (!isPlatform()) renderShell();
  });
  document.querySelectorAll("[data-search-input]").forEach((input) => input.addEventListener("input", (event) => {
    state.search = event.target.value;
    renderShell();
  }));
  document.querySelector("#globalSearch")?.addEventListener("keydown", async (event) => {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      moveQuickSearchSelection(1);
      return;
    }
    if (event.key === "ArrowUp") {
      event.preventDefault();
      moveQuickSearchSelection(-1);
      return;
    }
    if (event.key === "Enter" && state.search.trim()) {
      event.preventDefault();
      await activateQuickSearchSelection();
      return;
    }
    if (event.key === "Escape" && state.search) {
      event.preventDefault();
      closeTopbarMenus({ clearSearch: true });
      renderShell();
    }
  });
  document.querySelectorAll("[data-quick-result]").forEach((button) => {
    button.addEventListener("click", () => openQuickSearchResult(button.dataset.quickResult));
  });
  document.removeEventListener("keydown", handleGlobalDismissKey);
  document.removeEventListener("click", handleGlobalDismissClick);
  document.addEventListener("keydown", handleGlobalDismissKey);
  document.addEventListener("click", handleGlobalDismissClick);
}

function hasOpenTopbarMenu() {
  return state.sessionMenuOpen || state.helpMenuOpen || state.accountMenuOpen || Boolean(state.search.trim());
}

function handleGlobalDismissKey(event) {
  if (event.key !== "Escape" || !hasOpenTopbarMenu()) return;
  event.preventDefault();
  closeTopbarMenus({ clearSearch: Boolean(state.search.trim()) });
  renderShell();
}

function handleGlobalDismissClick(event) {
  if (!hasOpenTopbarMenu()) return;
  if (event.target.closest(".topbar-actions")) return;
  closeTopbarMenus({ clearSearch: Boolean(state.search.trim()) });
  renderShell();
}

function runRichTextEditorCommand(targetId, command, commandValue = null) {
  if (!targetId || !command) return;
  const editor = document.querySelector(`[data-rich-editor="${CSS.escape(targetId)}"]`);
  if (!editor || editor.getAttribute("contenteditable") !== "true") return;
  /** @type {HTMLElement} */ (editor).focus();
  if (command === "clear") {
    editor.innerHTML = "";
    syncRichTextEditorValue(targetId);
    return;
  }
  const value = richTextCommandValue(command, commandValue);
  document.execCommand(command, false, value);
  syncRichTextEditorValue(targetId);
}

function richTextCommandValue(command, commandValue) {
  const value = String(commandValue || "");
  if (command === "formatBlock") return value || "P";
  if (command === "fontName") return value || "Arial";
  if (command === "fontSize") return value || "3";
  if (command === "foreColor") return value || "#17231f";
  if (command === "hiliteColor") return value || "#fff4bf";
  return null;
}

function syncRichTextEditorValue(targetId) {
  if (!targetId) return "";
  const editor = document.querySelector(`[data-rich-editor="${CSS.escape(targetId)}"]`);
  const input = document.getElementById(targetId);
  if (!editor || !input) return "";
  enforceRichTextCharacterLimit(editor);
  const html = normalizeRichTextHtml(editor.innerHTML);
  input.value = html;
  updateRichTextCounter(targetId, richTextPlainText(editor).length, richTextMaxLength(editor));
  return html;
}

function richTextAllowedPasteText(editor, text) {
  const maxLength = richTextMaxLength(editor);
  if (!maxLength) return text;
  const remaining = Math.max(0, maxLength - richTextPlainText(editor).length);
  return String(text || "").slice(0, remaining);
}

function enforceRichTextCharacterLimit(editor) {
  const maxLength = richTextMaxLength(editor);
  if (!maxLength) return;
  const text = richTextPlainText(editor);
  if (text.length <= maxLength) return;
  editor.textContent = text.slice(0, maxLength);
}

function richTextMaxLength(editor) {
  return Number(editor?.dataset?.richEditorMaxlength || 0);
}

function richTextPlainText(editor) {
  return String(editor?.textContent || "").trim();
}

function updateRichTextCounter(targetId, count, maxLength) {
  const counter = document.querySelector(`[data-rich-editor-counter="${CSS.escape(targetId)}"]`);
  if (!counter || !maxLength) return;
  const remaining = Math.max(0, maxLength - count);
  counter.textContent = remaining
    ? `${remaining.toLocaleString()} characters remaining`
    : `Maximum ${maxLength.toLocaleString()} characters reached`;
  counter.classList.toggle("limit-reached", count >= maxLength);
}

function normalizeRichTextHtml(html) {
  const container = document.createElement("div");
  container.innerHTML = String(html || "");
  container.querySelectorAll("script,style,iframe,object,embed,link,meta").forEach((node) => node.remove());
  container.querySelectorAll("*").forEach((node) => {
    [...node.attributes].forEach((attribute) => {
      const name = attribute.name.toLowerCase();
      if (name.startsWith("on") || ["style", "class", "id"].includes(name)) node.removeAttribute(attribute.name);
    });
  });
  return container.innerHTML.trim();
}

function syncGovernanceChairpersonMemberSelection(event) {
  const input = event?.currentTarget || document.getElementById("newMeetingChairSearch");
  const hiddenId = input?.dataset?.governanceChairHidden || "newMeetingChairUserId";
  const selectedId = resolveGovernanceChairpersonMemberId(false, input?.id || "newMeetingChairSearch", hiddenId);
  const hidden = document.getElementById(hiddenId);
  if (hidden) hidden.value = selectedId;
}

function resolveGovernanceChairpersonMemberId(requireExact = true, searchInputId = "newMeetingChairSearch", hiddenInputId = "newMeetingChairUserId") {
  const search = String(document.getElementById(searchInputId)?.value || "").trim();
  const hidden = document.getElementById(hiddenInputId);
  const members = typeof governanceChairpersonMemberOptions === "function"
    ? governanceChairpersonMemberOptions(dataRows("members"))
    : [];
  const normalizedSearch = search.toLowerCase();
  const selected = members.find((member) => member.label.toLowerCase() === normalizedSearch)
    || (!requireExact ? members.find((member) => member.searchText.includes(normalizedSearch)) : null);
  const selectedId = selected?.id || "";
  if (hidden) hidden.value = selectedId;
  return selectedId;
}
