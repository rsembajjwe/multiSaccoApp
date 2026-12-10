"use strict";

window.createTerekaAdminWorkspace = function ({ api, can, escapeHtml: esc, number, integer, money, date, label, empty, showMessage, bindSettingsForm, downloadEvidence, sessionUserId, canEditPlatformRoles }) {
  const message = '<p class="message" role="status" hidden></p>';
  const loading = '<p class="loading">Loading…</p>';
  const phases = {
    "fund-sources": "Review fund sources", "fund-products": "Add an active fund product",
    "loan-products": "Add an active loan product", "withdrawal-fees": "Set withdrawal fees",
    "withdrawal-window": "Set the withdrawal window", "loan-charge": "Set the loan administration charge",
  };
  const route = (path, params) => `${path}?${new URLSearchParams(params)}`;
  const text = (value) => esc(value ?? "–");
  const titleCase = (value) => esc(label(value));
  const count = (value) => integer.format(number(value));
  const time = (value) => value && !Number.isNaN(Date.parse(value))
    ? new Intl.DateTimeFormat("en-UG", { dateStyle: "medium", timeStyle: "short", timeZone: "Africa/Kampala" }).format(new Date(value))
    : "–";
  const badge = (label, good = false) => `<span class="pill ${good ? "active" : ""}">${esc(label)}</span>`;
  const fields = (items) => `<dl class="admin-fields">${items.map(([name, value]) =>
    `<div><dt>${esc(name)}</dt><dd>${value}</dd></div>`).join("")}</dl>`;
  const button = (label, type = "button", primary = false) => `<button type="${type}" class="button ${primary ? "primary" : "ghost"} compact">${esc(label)}</button>`;
  const metric = (label, value) => `<article class="metric-card"><span>${esc(label)}</span><strong>${value}</strong></article>`;

  async function load(host, fetchData, draw) {
    host.innerHTML = loading;
    try {
      const data = await fetchData();
      if (host.isConnected) draw(data);
    } catch (error) {
      if (!host.isConnected) return;
      host.innerHTML = empty(error.message) + button("Retry");
      host.lastElementChild.addEventListener("click", () => void load(host, fetchData, draw));
    }
  }
  function paged(host, { endpoint, searchLabel, placeholder, renderRow, select, pageSize = 20, emptyLabel = "No results found." }) {
    host.innerHTML = `<form class="admin-search" role="search">
      <label><span>${esc(searchLabel)}</span><input type="search" maxlength="120" placeholder="${esc(placeholder)}"></label>
      ${button("Search", "submit")}</form>
      <div data-results></div>
      <nav class="fleet-pages" aria-label="${esc(searchLabel)} pages"><p data-page-status class="muted" role="status"></p>
      <div>${button("Previous")}${button("Next")}</div></nav>`;
    const input = host.querySelector("input");
    const results = host.querySelector("[data-results]");
    const pageStatus = host.querySelector("[data-page-status]");
    const [previous, next] = host.querySelectorAll("nav button");
    let page = 0;
    let term = "";
    let revision = 0;
    async function fetchPage() {
      const request = ++revision;
      previous.disabled = next.disabled = true;
      results.innerHTML = loading;
      results.setAttribute("aria-busy", "true");
      pageStatus.textContent = "";
      try {
        const { data, page: metadata } = await api(endpoint({ page, size: pageSize, search: term }), { keepEnvelope: true });
        if (request !== revision || !results.isConnected) return;
        if (!data.length && page > 0) {
          page = Math.max(0, metadata.totalPages - 1);
          void fetchPage();
          return;
        }
        page = metadata.number;
        results.innerHTML = data.length
          ? `<ul class="admin-result-list">${data.map((row, index) => `<li>${renderRow(row)}
              ${select ? `<button class="button ghost compact" type="button" data-select="${index}">${esc(select.label)}</button>` : ""}</li>`).join("")}</ul>`
          : empty(emptyLabel);
        if (select) results.querySelectorAll("[data-select]").forEach((control) => {
          control.addEventListener("click", () => select.action(data[Number(control.dataset.select)]));
        });
        pageStatus.textContent = data.length
          ? `${count(page * metadata.size + 1)}–${count(page * metadata.size + data.length)} of ${count(metadata.totalElements)}`
          : "0 results";
        previous.disabled = page <= 0;
        next.disabled = page + 1 >= metadata.totalPages;
      } catch (error) {
        if (request !== revision || !results.isConnected) return;
        results.innerHTML = empty(error.message) + button("Retry");
        results.lastElementChild.addEventListener("click", fetchPage);
      } finally {
        if (request === revision) results.removeAttribute("aria-busy");
      }
    }
    input.form.addEventListener("submit", (event) => {
      event.preventDefault();
      term = input.value.trim();
      page = 0;
      void fetchPage();
    });
    previous.addEventListener("click", () => { page -= 1; void fetchPage(); });
    next.addEventListener("click", () => { page += 1; void fetchPage(); });
    void fetchPage();
    return fetchPage;
  }

  function directory(host, onOpen, picker = false) {
    paged(host, {
      endpoint: (params) => route("/tenants/fleet", { ...params, sort: "name", direction: "asc" }),
      searchLabel: "Search SACCOs", placeholder: "Name, SACCO code or district",
      emptyLabel: "No SACCOs match this search.",
      renderRow: (row) => `<div class="admin-result-body"><strong>${text(row.name)}</strong>
        <small class="muted">${text(row.saccoCode || row.id)}${row.district ? ` · ${text(row.district)}` : ""}</small>
        <div class="admin-result-status">${badge(label(row.status), row.status === "active")}
          ${!picker ? badge(`Subscription: ${label(row.subscriptionStatus)}`) : ""}</div></div>`,
      select: { label: picker ? "Select SACCO" : "Open SACCO", action: onOpen },
    });
  }

  function chooser(host, onSelect, selected) {
    host.innerHTML = '<div data-sacco-picker></div><div data-selected-sacco></div>';
    const picker = host.querySelector("[data-sacco-picker]");
    const panel = host.querySelector("[data-selected-sacco]");
    function choose(sacco) {
      picker.hidden = true;
      panel.innerHTML = `<div class="card-heading"><div><h2>${text(sacco.name)}</h2><p class="muted">${text(sacco.saccoCode || sacco.id)}</p></div>
        ${button("Change SACCO")}</div><div data-sacco-panel></div>`;
      panel.querySelector("button").addEventListener("click", () => {
        panel.replaceChildren();
        picker.hidden = false;
        if (!picker.firstChild) directory(picker, choose, true);
        picker.querySelector("input").focus();
      });
      onSelect(panel.querySelector("[data-sacco-panel]"), sacco);
    }
    if (selected) choose(selected);
    else directory(picker, choose, true);
  }

  function metricGrid(data) {
    return `<div class="metric-grid admin-metrics">${[
      ["SACCOs", data.totalGroups], ["Members", data.totalMembers],
      ["Active members", data.activeMembers], ["Inactive members", data.inactiveMembers],
      ["SACCO SMS credits", data.saccoSmsCredits], ["Member SMS credits", data.memberSmsCredits],
      ["Total SMS credits", data.totalSmsCredits],
    ].map(([name, value]) => metric(name, count(value))).join("")}
    ${data.subscriptionExpiry ? metric("Subscription expiry", date(data.subscriptionExpiry)) : ""}</div>`;
  }

  function membershipMetrics(host, sacco) {
    const path = "/tenants/membership-metrics" + (sacco ? "/" + encodeURIComponent(sacco.id) : "");
    return load(host, () => api(path), (data) => { host.innerHTML = metricGrid(data); });
  }

  function profile(host, sacco) {
    const path = "/tenants/" + encodeURIComponent(sacco.id);
    const editable = can("tenants:manage");
    load(host, () => Promise.all([api(path), api(path + "/profile").catch((error) => {
      if (error.status !== 404) throw error;
      return null;
    }), api(path + "/officials")]), ([tenant, contact, officials]) => {
      host.innerHTML = `<div class="content-grid"><article class="content-card"><h3>Profile</h3>
        ${fields([["Legal name", text(contact?.legalName || tenant.name)], ["SACCO code", text(tenant.abbreviation)],
          ["Registration number", text(tenant.registrationNo)], ["District", text(tenant.district)],
          ["Status", badge(label(tenant.status), tenant.status === "active")],
          ["Phone", text(contact?.phone)], ["Email", text(contact?.email)]])}
        ${editable ? `<div data-lifecycle-form><form class="form-stack">
          <label><span>Lifecycle status</span><select name="status">
          ${["pending_review", "approved", "active", "inactive", "suspended", "terminated"].map((option) =>
            `<option value="${option}"${option === tenant.status ? " selected" : ""}>${titleCase(option)}</option>`).join("")}
          </select></label>${message}${button("Save lifecycle status", "submit", true)}</form></div>` : ""}
        </article><article class="content-card"><h3>Officials</h3>
        ${officials.length ? officials.map((official, index) => `<section class="admin-official">
          <h4>${titleCase(official.office)}</h4>
          ${fields([["Name", text(official.fullName)], ["Membership number", text(official.membershipNo)],
            ["Phone", text(official.phone)], ["Email", text(official.email)],
            ["Staff access", badge(official.staffAccessGranted ? "Granted" : "Pending", official.staffAccessGranted)]])}
          ${can("users:create") && official.staffAccessGranted && (official.email || official.phone) ? `<div data-official="${index}"><form class="form-stack">
            <label><span>Invitation channel</span><select name="deliveryChannel">
            ${official.email ? '<option value="email">Email</option>' : ""}${official.phone ? '<option value="sms">SMS</option>' : ""}
            </select></label>${message}${button("Resend staff invitation", "submit")}</form></div>` : ""}
          ${can("users:create") && !official.staffAccessGranted && official.email ? `<div data-grant-official="${index}"><form class="form-stack">
            ${message}${button("Grant staff access", "submit")}</form></div>` : ""}
        </section>`).join("") : empty("No officials assigned.")}
        ${editable ? '<details class="admin-official"><summary>Assign an official</summary><div data-assign-official></div></details>' : ""}
        </article></div>`;
      const lifecycle = host.querySelector("[data-lifecycle-form]");
      if (lifecycle) bindSettingsForm(lifecycle, () => lifecycle.isConnected, (form) => {
        const status = form.elements.status.value;
        if (status === tenant.status) return null;
        if (!window.confirm(`Change ${sacco.name} to ${label(status)}?`)) return null;
        return api(path + "/status", { method: "PATCH", body: { status } });
      }, (saved, _form, feedback) => {
        if (saved) {
          tenant.status = saved.status;
          host.querySelector(".admin-fields .pill").textContent = label(saved.status);
          host.querySelector(".admin-fields .pill").classList.toggle("active", saved.status === "active");
          showMessage(feedback, "Lifecycle status updated.", "success");
        }
      });
      host.querySelectorAll("[data-official]").forEach((section) => {
        const official = officials[Number(section.dataset.official)];
        bindSettingsForm(section, () => section.isConnected, (form) => {
          const deliveryChannel = form.elements.deliveryChannel.value;
          if (!window.confirm(`Resend ${official.fullName}’s staff invitation by ${deliveryChannel}?`)) return null;
          return api("/users/official-staff-access/resend", { method: "POST", body: {
            memberId: official.memberId, office: official.office, deliveryChannel,
          } });
        }, (result, _form, feedback) => {
          if (result) showMessage(feedback,
            `Invitation delivery: ${label(result.deliveryStatus || "pending")}${result.recipient ? ` to ${result.recipient}` : ""}.`,
            ["failed", "delivery_failed"].includes(result.deliveryStatus) ? "error" : "success");
        });
      });
      host.querySelectorAll("[data-grant-official]").forEach((section) => {
        const official = officials[Number(section.dataset.grantOfficial)];
        bindSettingsForm(section, () => section.isConnected, () => {
          if (!window.confirm(`Grant ${official.fullName} staff access for the ${label(official.office)} office?`)) return null;
          return api("/users/official-staff-access", { method: "POST", body: { memberId: official.memberId, office: official.office } });
        }, (saved) => {
          if (saved) profile(host, sacco);
        });
      });
      const assign = host.querySelector("[data-assign-official]");
      assign?.parentElement.addEventListener("toggle", () => {
        if (!assign.parentElement.open || assign.hasChildNodes()) return;
        assign.innerHTML = `<label><span>Office</span><select name="office">${["chairperson", "vice_chairperson", "secretary", "treasurer"].map((office) =>
          `<option value="${office}">${titleCase(office)}</option>`).join("")}</select></label><div data-official-members></div>${message}`;
        const feedback = assign.querySelector('[role="status"]');
        paged(assign.querySelector("[data-official-members]"), {
          endpoint: (params) => route("/members", { ...params, tenantId: sacco.id }),
          searchLabel: "Find official by member name or number", placeholder: "Name or membership number",
          renderRow: (member) => `<div class="admin-result-body"><strong>${text(member.fullName)}</strong><small>${text(member.membershipNo)} · ${titleCase(member.status)}</small></div>`,
          select: { label: "Assign member", action: async (member) => {
            const office = assign.querySelector("select").value;
            if (member.status !== "active") {
              showMessage(feedback, "Select an active member for this office.", "error");
              return;
            }
            if (!window.confirm(`Assign ${member.fullName} as ${label(office)} for ${sacco.name}?`)) return;
            const controls = [...assign.querySelectorAll("button:not(:disabled), select:not(:disabled)")];
            controls.forEach((control) => { control.disabled = true; });
            try {
              await api(path + "/officials/" + encodeURIComponent(office), { method: "PATCH", body: { memberId: member.id } });
              if (assign.isConnected) profile(host, sacco);
            } catch (error) {
              if (assign.isConnected) showMessage(feedback, error.message, "error");
            } finally {
              controls.forEach((control) => { control.disabled = false; });
            }
          } },
        });
      });
    });
  }

  function readiness(host, sacco, decisionMessage = "") {
    const tenantId = sacco.id;
    const endpoint = "/tenant-kyc-documents";
    load(host, () => Promise.all([
      api(route("/financial-products/confirm-setup", { tenantId })),
      api(route(endpoint + "/readiness", { tenantId })),
      api(route(endpoint, { tenantId })),
    ]), ([setup, kyc, documents]) => {
      host.innerHTML = `${decisionMessage ? `<p class="message success" role="status">${esc(decisionMessage)}</p>` : ""}<div class="content-grid">
        <article class="content-card"><h3>Chairperson setup</h3><p>${badge(setup.confirmed ? "Confirmed" : "Incomplete", setup.confirmed)}</p>
          ${!setup.confirmed && setup.missingSteps.length ? `<ul>${setup.missingSteps.map((key) => `<li>${text(phases[key] || label(key))}</li>`).join("")}</ul>` : ""}
        </article><article class="content-card"><h3>Organization KYC</h3><p>${badge(kyc.ready ? "Ready" : "Needs attention", kyc.ready)}</p>
          ${kyc.missingRequirements.length ? `<ul>${kyc.missingRequirements.map((item) => `<li>${text(item)}</li>`).join("")}</ul>` : ""}
        </article><article class="content-card wide"><h3>Organization evidence</h3>
        ${documents.length ? `<ul class="admin-result-list">${documents.map((doc, index) => `<li><div class="admin-result-body">
          <strong>${titleCase(doc.documentType)}</strong><small class="muted">${text(doc.originalName)}</small>
          ${fields([["Status", badge(doc.expired ? "Expired" : label(doc.verificationStatus), !doc.expired && doc.verificationStatus === "verified")],
            ["Submitted", time(doc.submittedAt)], ["Reviewed", time(doc.reviewedAt)],
            ["Expiry", date(doc.expiryDate)], ["Review reason", text(doc.reviewReason)]])}
          <div class="action-row"><button type="button" class="button ghost compact" data-doc="${index}">Download evidence</button></div>
          ${can("tenants:manage") && doc.verificationStatus === "pending_review" && doc.submittedByUserId !== sessionUserId()
            ? `<div data-review="${index}"><form class="form-stack"><label><span>Decision</span><select name="status" required>
                <option value="">Choose a decision</option>
                ${doc.expired ? "" : '<option value="verified">Verify</option>'}<option value="rejected">Reject</option></select></label>
                <label><span>Review reason</span><input name="reason" maxlength="500"></label>${message}${button("Record decision", "submit", true)}</form></div>` : ""}
        </div></li>`).join("")}</ul>` : empty("No documents submitted.")}
        <p class="message" role="status" data-file-status hidden></p></article>
        <article class="content-card wide"><h3>Bank account evidence</h3><div data-bank-evidence></div></article></div>`;
      const feedback = host.querySelector("[data-file-status]");
      host.querySelectorAll("[data-doc]").forEach((control) => control.addEventListener("click", async () => {
        const doc = documents[Number(control.dataset.doc)];
        control.disabled = true;
        showMessage(feedback, "");
        try {
          await downloadEvidence(route(endpoint + "/" + encodeURIComponent(doc.id) + "/content", { tenantId }), doc.originalName);
        } catch (error) {
          showMessage(feedback, error.message, "error");
        } finally {
          control.disabled = false;
        }
      }));
      host.querySelectorAll("[data-review]").forEach((section) => bindSettingsForm(section, () => section.isConnected,
        async (form) => {
          const doc = documents[Number(section.dataset.review)];
          const body = Object.fromEntries(new FormData(form));
          if (body.status === "rejected" && !body.reason.trim()) throw new Error("Enter a rejection reason.");
          const saved = await api(route(endpoint + "/" + encodeURIComponent(doc.id) + "/verification", { tenantId }), { method: "PATCH", body });
          if (saved?.id !== doc.id || saved.verificationStatus !== body.status || !saved.reviewedAt) {
            throw new Error("The portal could not confirm the saved decision. Refresh to check its recorded status.");
          }
          return saved;
        }, (saved) => readiness(host, sacco,
          `${label(saved.documentType)} ${saved.verificationStatus} on ${time(saved.reviewedAt)}.`)));
      bankEvidence(host.querySelector("[data-bank-evidence]"), tenantId, () => readiness(host, sacco));
    });
  }

  function bankEvidence(host, tenantId, reload) {
    const base = "/sacco-payment-accounts";
    load(host, () => api(route(base, { tenantId })), (accounts) => {
      const bank = accounts.filter((account) => account.channel === "bank");
      host.innerHTML = bank.length ? `<ul class="admin-result-list">${bank.map((account, index) =>
        `<li><div class="admin-result-body"><strong>${text(account.bankName)}</strong>
          ${fields([["Account name", text(account.accountName)], ["Account number", text(account.accountNumber)],
            ["Status", badge(label(account.verificationStatus), account.verificationStatus === "confirmed")]])}
          ${account.bankDocumentPresent ? `<button type="button" class="button ghost compact" data-bank-doc="${index}">Download bank evidence</button>` : ""}
          ${account.bankDocumentPresent && account.verificationStatus === "pending_review" && can("tenants:manage")
            ? `<div data-bank-decision="${index}"><form class="form-stack">
                <label><span>Bank evidence decision</span><select name="status"><option value="confirmed">Confirm</option><option value="rejected">Reject</option></select></label>
                <label><span>Reason</span><input name="reason" maxlength="500"></label>${message}${button("Record bank decision", "submit", true)}
              </form></div>` : ""}</div></li>`).join("")}</ul><p class="message" data-bank-feedback role="status" hidden></p>`
        : empty("No bank account submitted.");
      host.querySelectorAll("[data-bank-doc]").forEach((control) => control.addEventListener("click", async () => {
        const account = bank[Number(control.dataset.bankDoc)];
        const feedback = host.querySelector("[data-bank-feedback]");
        control.disabled = true;
        try {
          await downloadEvidence(route(base + "/" + encodeURIComponent(account.id) + "/bank-document", { tenantId }), account.bankDocumentOriginalName);
        } catch (error) {
          if (feedback.isConnected) showMessage(feedback, error.message, "error");
        } finally {
          control.disabled = false;
        }
      }));
      host.querySelectorAll("[data-bank-decision]").forEach((section) => bindSettingsForm(section,
        () => section.isConnected, (form) => {
          const account = bank[Number(section.dataset.bankDecision)];
          const body = Object.fromEntries(new FormData(form));
          if (body.status === "rejected" && !body.reason.trim()) throw new Error("Enter a rejection reason.");
          return api(route(base + "/" + encodeURIComponent(account.id) + "/verification", { tenantId }), { method: "PATCH", body });
        }, reload));
    });
  }

  function billing(host, sacco) {
    const tenantId = encodeURIComponent(sacco.id);
    const base = "/subscriptions/fleet/" + tenantId;
    host.innerHTML = '<p class="message" role="status" data-receipt-message hidden></p><div data-subscription-records></div><div class="content-grid admin-section-grid"><article class="content-card"><h3>Posted subscription payments</h3><div data-payments></div></article><article class="content-card"><h3>Pesapal checkout history</h3><div data-orders></div><p class="message" role="status" data-order-message hidden></p></article></div>';
    const subscription = host.querySelector("[data-subscription-records]");
    const refreshSubscription = () => load(subscription, () => api(route("/subscriptions", { tenantId: sacco.id })), (records) => {
      const row = records[0];
      const due = row ? Math.max(0, number(row.amount) - number(row.paid)) : 0;
      subscription.innerHTML = row ? `<article class="content-card"><h3>Current subscription</h3>
        ${fields([["Status", badge(label(row.lifecycleState || row.status), ["active", "trial"].includes(row.status))],
          ["Invoice", text(row.invoice)], ["Expiry", date(row.expiry)], ["Invoiced amount", money.format(row.amount)],
          ["Amount paid", money.format(row.paid)], ["Balance due", money.format(Math.max(0, number(row.amount) - number(row.paid)))]])}
        ${can("subscriptions:manage") ? `<div class="action-row"><button type="button" class="button primary compact" data-action="sacco-subscription" data-id="${esc(row.id)}">Open subscription checkout</button></div>` : ""}
        ${can("subscriptions:manage") && due > 0 ? `<details class="admin-official"><summary>Record subscription cash receipt</summary>
          <form class="form-stack">
            <label><span>Amount received (UGX)</span><input name="amount" type="number" min="1" max="${due}" step="1" required></label>
            <label><span>Receipt reference</span><input name="reference" maxlength="120" required></label>
            ${message}${button("Record subscription receipt", "submit", true)}
          </form></details>` : ""}
        ${records.length > 1 ? `<details class="admin-official"><summary>Previous invoices</summary>
          <ul class="admin-result-list">${records.slice(1).map((record) => `<li><div class="admin-result-body"><strong>${text(record.invoice)}</strong>
            ${fields([["Status", titleCase(record.lifecycleState || record.status)], ["Amount", money.format(record.amount)],
              ["Paid", money.format(record.paid)], ["Expiry", date(record.expiry)]])}</div></li>`).join("")}</ul></details>` : ""}
      </article>` : empty("This SACCO has no subscription.");
      const cash = subscription.querySelector("details:has(form)");
      if (cash) bindSettingsForm(cash, () => cash.isConnected, (form) => {
        const externalReference = form.elements.reference.value.trim();
        const amount = form.elements.amount.value;
        if (!externalReference) throw new Error("Enter the cash receipt reference.");
        if (!window.confirm(`Record ${money.format(amount)} received in cash for ${sacco.name}, receipt ${externalReference}?`)) return null;
        return api("/subscriptions/" + encodeURIComponent(row.id) + "/payments", {
          method: "POST", body: { channel: "cash", amount, externalReference },
        });
      }, (saved) => {
        if (!saved) return;
        showMessage(host.querySelector("[data-receipt-message]"), `Cash receipt ${saved.payment.externalReference} recorded.`, "success");
        void refreshReceipts();
        void refreshSubscription();
      });
    });
    void refreshSubscription();
    const receipts = host.querySelector("[data-payments]");
    const refreshReceipts = paged(receipts, {
      endpoint: (params) => route(base + "/payments", params), searchLabel: "Find payment receipt", placeholder: "Payment reference",
      emptyLabel: "No posted subscription payments match.",
      renderRow: (row) => `<div class="admin-result-body"><strong>${text(row.externalReference)}</strong>
        ${fields([["Paid", money.format(row.amount)], ["Channel", titleCase(row.channel)], ["Received", time(row.receivedAt)]])}</div>`,
    });
    const orders = host.querySelector("[data-orders]");
    const orderMessage = host.querySelector("[data-order-message]");
    const refreshOrders = paged(orders, {
      endpoint: (params) => route(base + "/orders", params), searchLabel: "Find Pesapal order", placeholder: "Merchant, tracking or confirmation reference",
      emptyLabel: "No Pesapal orders match.",
      renderRow: (row) => `<div class="admin-result-body"><strong>${text(row.merchantReference)}</strong>
        ${fields([["Status", badge(label(row.status), row.status === "completed")], ["Amount", money.format(row.amount)],
          ["Tracking reference", text(row.trackingId)], ["Confirmation code", text(row.confirmationCode)], ["Created", time(row.createdAt)]])}
        ${!["completed", "paid"].includes(row.status) && row.trackingId
          ? `<button class="button ghost compact" type="button" data-check-order="${esc(row.id)}">Check Pesapal status</button>` : ""}</div>`,
    });
    orders.addEventListener("click", async (event) => {
      const control = event.target.closest("[data-check-order]");
      if (!control || control.disabled) return;
      control.disabled = true;
      showMessage(orderMessage, "");
      try {
        const result = await api("/pesapal-orders/" + encodeURIComponent(control.dataset.checkOrder));
        if (orders.isConnected) {
          showMessage(orderMessage, `Pesapal status: ${label(result.status)}.`, "success");
          void refreshOrders();
          if (["completed", "paid"].includes(result.status)) {
            void refreshReceipts();
            void refreshSubscription();
          }
        }
      } catch (error) {
        if (orders.isConnected) showMessage(orderMessage, error.message, "error");
      } finally {
        control.disabled = false;
      }
    });
  }

  function inventory(host) {
    const path = "/platform-billing/sms-inventory";
    load(host, () => api(path), (data) => {
      host.innerHTML = `<article class="content-card"><h3>SMS inventory</h3><p data-inventory-alert class="message" hidden></p><div data-inventory-metrics></div>
        ${can("subscriptions:manage") ? `<div data-inventory-form><form class="form-stack">
          <label><span>Supply cost per SMS (UGX)</span><input name="providerUnitCost" type="number" min="0.01" step="0.01" required value="${esc(data.providerUnitCost)}"></label>
          <label><span>SACCO selling rate (UGX)</span><input name="saccoSellingRate" type="number" min="0.01" step="0.01" required value="${esc(data.saccoSellingRate)}"></label>
          <label><span>Low stock warning threshold</span><input name="lowStockThreshold" type="number" min="0" step="1" required value="${esc(data.lowStockThreshold)}"></label>
          ${message}${button("Save inventory settings", "submit", true)}</form></div>` : ""}</article>`;
      const alert = host.querySelector("[data-inventory-alert]");
      const metrics = host.querySelector("[data-inventory-metrics]");
      const draw = (value) => {
        showMessage(alert, value.alertMessage, ["warning", "critical"].includes(value.alertLevel) ? "error" : "");
        metrics.innerHTML = fields([["Provider", text(value.provider)], ["Provider status", titleCase(value.providerStatus)],
          ["Provider balance", value.providerBalance == null ? "Unavailable" : money.format(value.providerBalance)],
          ["Provider credits available", count(value.providerAvailableCredits)], ["Credits outstanding", count(value.totalCreditsOutstanding)],
          ["Reserve credits", count(value.reserveCredits)], ["Supply cost per SMS", money.format(value.providerUnitCost)],
          ["SACCO selling rate", money.format(value.saccoSellingRate)], ["Low stock threshold", count(value.lowStockThreshold)],
          ["Credits sold", count(value.totalCreditsSold)], ["Sales revenue", money.format(number(value.totalSalesRevenue))],
          ["Gross margin per SMS", money.format(number(value.grossMarginPerSms))]]);
      };
      draw(data);
      const formHost = host.querySelector("[data-inventory-form]");
      if (formHost) bindSettingsForm(formHost, () => formHost.isConnected,
        (form) => api(path + "/settings", { method: "PATCH", body: Object.fromEntries(new FormData(form)) }),
        (saved, _form, feedback) => {
          draw(saved);
          showMessage(feedback, "Inventory settings saved.", "success");
        });
    });
  }

  function sms(host, sacco) {
    const tenantId = encodeURIComponent(sacco.id);
    host.innerHTML = `<div class="content-grid">
      <article class="content-card" data-balances><h3>SMS balances</h3><div></div>
        ${can("subscriptions:manage") ? `<div class="action-row">
          <button type="button" class="button primary compact" data-action="sacco-sms" data-id="${esc(sacco.id)}">Buy SACCO credits</button>
          <button type="button" class="button ghost compact" data-action="staff-member-sms" data-id="${esc(sacco.id)}">Buy member credits</button>
        </div>` : ""}</article>
      <article class="content-card"><h3>Recent SMS sales</h3><div data-sms-sales></div></article>
      ${can("subscriptions:manage") ? `<article class="content-card wide"><h3>Record SMS cash receipt</h3>
        <label><span>Credit wallet</span><select data-credit-wallet><option value="sacco">SACCO wallet</option><option value="member">Member wallet</option></select></label>
        <div data-sms-cash></div></article>` : ""}
      </div>`;
    const balances = host.querySelector("[data-balances] > div");
    const sales = host.querySelector("[data-sms-sales]");
    function refreshSms() {
      void load(balances, () => api("/tenants/membership-metrics/" + tenantId), (data) => {
        balances.innerHTML = fields([["SACCO wallet", count(data.saccoSmsCredits)], ["Member wallets", count(data.memberSmsCredits)],
          ["Combined credits", count(data.totalSmsCredits)]]);
      });
      void load(sales, () => api(route("/platform-billing/sms-wallet-sales", { tenantId: sacco.id })), (data) => {
        sales.innerHTML = data.length ? `<ul class="admin-result-list">${data.map((row) => `<li><div class="admin-result-body">
          <strong>${text(row.reference)}</strong>${fields([["Wallet", row.wallet === "sacco" ? "SACCO" : "Member"], ["Credits", count(row.quantity)], ["Amount", money.format(row.amount)],
            ["Description", text(row.description)], ["Recorded", time(row.createdAt)]])}</div></li>`).join("")}</ul>` : empty("No SMS sales recorded.");
      });
    }
    refreshSms();
    const wallet = host.querySelector("[data-credit-wallet]");
    if (!wallet) return;
    const cash = host.querySelector("[data-sms-cash]");
    function cashForm(target, member) {
      target.innerHTML = `<form class="form-stack">${member ? `<p>Member: <strong>${text(member.fullName)}</strong> · ${text(member.membershipNo)}</p>` : ""}
        <label><span>SMS credits received in cash</span><input type="number" min="1" max="2147483647" step="1" name="smsCount" required></label>
        <label><span>Receipt reference</span><input name="reference" maxlength="120" required></label>
        ${message}${button("Record cash receipt", "submit", true)}</form>`;
      bindSettingsForm(target, () => target.isConnected, (form) => {
        const reference = form.elements.reference.value.trim();
        const smsCount = Number(form.elements.smsCount.value);
        if (!reference) throw new Error("Enter a receipt reference.");
        const who = member ? member.fullName : sacco.name;
        if (!window.confirm(`Record receipt ${reference} and credit ${count(smsCount)} SMS to ${who}?`)) return null;
        const payment = member ? "/member-sms-wallets/" + tenantId + "/" + encodeURIComponent(member.id) : "/sms-wallets/" + tenantId;
        return api("/platform-billing" + payment + "/cash-payments", { method: "POST", body: { smsCount, reference } });
      }, (saved, form, feedback) => {
        if (!saved) return;
        form.reset();
        showMessage(feedback, saved.smsBalance == null ? "Cash receipt recorded and credits applied."
          : `Cash receipt recorded. Wallet balance: ${count(saved.smsBalance)} SMS credits.`, "success");
        refreshSms();
      });
    }
    function chooseWallet() {
      cash.replaceChildren();
      if (wallet.value === "sacco") {
        cashForm(cash);
        return;
      }
      cash.innerHTML = '<div data-member-pick></div><div data-member-receipt></div>';
      const pick = cash.querySelector("[data-member-pick]");
      const receipt = cash.querySelector("[data-member-receipt]");
      paged(pick, {
        endpoint: (params) => route("/members", { ...params, tenantId: sacco.id }),
        searchLabel: "Find member", placeholder: "Name or membership number",
        renderRow: (member) => `<div class="admin-result-body"><strong>${text(member.fullName)}</strong>
          <small>${text(member.membershipNo)} · ${titleCase(member.status)}</small></div>`,
        select: { label: "Select member", action: (member) => {
          if (member.status !== "active") {
            receipt.innerHTML = empty("Select an active member for the SMS purchase.");
            return;
          }
          cashForm(receipt, member);
        } },
      });
    }
    wallet.addEventListener("change", chooseWallet);
    chooseWallet();
  }

  function security(host) {
    host.innerHTML = `<div class="content-grid">
      ${can("audit:view") ? '<article class="content-card wide"><h2>Audit history</h2><div data-admin-audit></div></article>' : ""}
      ${can("users:view") ? '<article class="content-card wide"><h2>Platform staff</h2><div data-admin-users></div></article>' : ""}
      ${can("roles:view") ? '<article class="content-card"><h2>Password and lockout policy</h2><div data-admin-policy></div></article><article class="content-card"><h2>Platform roles</h2><div data-admin-roles></div></article>' : ""}
    </div>`;
    const audit = host.querySelector("[data-admin-audit]");
    if (audit) {
      paged(audit, {
        endpoint: (params) => route("/audit-events", { ...params, sort: "createdAt", direction: "desc" }),
        searchLabel: "Search audit history", placeholder: "Actor, action, resource or SACCO ID",
        emptyLabel: "No audit events match.",
        renderRow: (event) => `<div class="admin-result-body"><strong>${text(event.action)}</strong>
           ${fields([["Actor", text(event.actorName)], ["SACCO ID", text(event.tenantId)], ["Resource", text(event.resourceId)],
             ["Type", titleCase(event.resourceType)], ["Time", time(event.createdAt)]])}</div>`,
      });
    }
    const usersPanel = host.querySelector("[data-admin-users]");
    if (usersPanel) load(usersPanel, () => api("/users/platform-accounts"), (users) => {
      const editable = canEditPlatformRoles();
      const draw = (feedback = "") => {
        usersPanel.innerHTML = `<p class="message${feedback ? " success" : ""}" data-platform-users-feedback role="status" ${feedback ? "" : "hidden"}>${text(feedback)}</p>
          ${editable ? `<details class="admin-official"><summary>Invite platform staff</summary><form class="form-stack" data-platform-user-form>
            <label><span>Platform staff full name</span><input name="fullName" maxlength="160" required></label>
            <label><span>Platform staff email</span><input name="email" type="email" maxlength="254" required></label>
            <label><span>Platform staff telephone (optional)</span><input name="phone" type="tel" maxlength="32" inputmode="tel"></label>
            ${message}${button("Invite platform staff", "submit", true)}</form></details>` : ""}
          ${users.length ? `<ul class="admin-result-list">${users.map((user, index) => `<li>
            <div class="admin-result-body"><strong id="platform-account-${index}-name">${text(user.fullName)}</strong><small>${text(user.email || user.phone)}</small>
            <small>${titleCase(user.status)} · ${count(user.activeSessionCount)} active session(s) · MFA ${user.mfaEnabled ? "enabled" : "not enabled"}</small></div>
            ${editable ? `<div class="action-row"><button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-edit="${index}">Edit profile</button>
              ${user.id !== sessionUserId() ? `<button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-status="${index}">${user.status === "suspended" ? "Reactivate" : "Suspend"}</button>
              ${count(user.activeSessionCount) > 0 ? `<button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-sessions="${index}">Inspect sessions</button>
              <button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-revoke="${index}">Revoke sessions</button>` : ""}
              ${user.mfaEnabled ? `<button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-mfa="${index}">Reset MFA</button>` : ""}
              ${user.email ? `<button class="button ghost compact" type="button" aria-describedby="platform-account-${index}-name" data-platform-user-password="${index}">Send password reset</button>` : ""}` : ""}</div>` : ""}
          </li>`).join("")}</ul>` : empty("No platform staff accounts found.")}`;
        usersPanel.insertAdjacentHTML("beforeend", '<div data-platform-session-panel aria-live="polite"></div><div data-platform-user-editor aria-live="polite"></div>');
        const form = usersPanel.querySelector("[data-platform-user-form]");
        if (form) bindSettingsForm(form, () => usersPanel.isConnected, (value) => api("/users", { method: "POST", body: {
          tenantId: "tenant_platform",
          fullName: value.elements.fullName.value.trim(),
          email: value.elements.email.value.trim(),
          phone: value.elements.phone.value.trim(),
          deliveryChannel: "email",
        } }), (saved) => {
          users.push(saved);
          draw(`Invitation created for ${saved.fullName}.`);
        });
        usersPanel.querySelectorAll("[data-platform-user-edit]").forEach((control) => control.addEventListener("click", () => {
          const user = users[Number(control.dataset.platformUserEdit)];
          const editor = usersPanel.querySelector("[data-platform-user-editor]");
          editor.innerHTML = `<form class="form-stack"><fieldset><legend>Edit ${text(user.fullName)}</legend>
            <label><span>Platform profile full name</span><input name="fullName" maxlength="160" value="${esc(user.fullName)}" required></label>
            <label><span>Platform profile email</span><input name="email" type="email" maxlength="254" value="${esc(user.email || "")}" required></label>
            <label><span>Platform profile telephone</span><input name="phone" type="tel" maxlength="32" inputmode="tel" value="${esc(user.phone || "")}"></label>
            </fieldset>${message}<div class="action-row">${button("Save platform profile", "submit", true)}
            <button class="button ghost" type="button" data-cancel-platform-edit>Cancel</button></div></form>`;
          editor.querySelector("[data-cancel-platform-edit]").addEventListener("click", () => editor.replaceChildren());
          bindSettingsForm(editor, () => editor.isConnected, (value) => api("/users/" + encodeURIComponent(user.id), {
            method: "PUT", body: {
              fullName: value.elements.fullName.value.trim(),
              email: value.elements.email.value.trim(),
              phone: value.elements.phone.value.trim(),
            },
          }), (saved) => {
            Object.assign(user, saved);
            draw(`Profile updated for ${saved.fullName}.`);
          });
          editor.querySelector("input").focus();
        }));
        usersPanel.querySelectorAll("[data-platform-user-status]").forEach((control) => control.addEventListener("click", async () => {
          const user = users[Number(control.dataset.platformUserStatus)];
          const nextStatus = user.status === "suspended" ? "active" : "suspended";
          if (!window.confirm(`${nextStatus === "active" ? "Reactivate" : "Suspend"} ${user.fullName}?`)) return;
          control.disabled = true;
          try {
            const saved = await api("/users/" + encodeURIComponent(user.id) + "/status", {
              method: "PATCH", body: { status: nextStatus },
            });
            Object.assign(user, saved);
            draw(`${user.fullName} is now ${nextStatus}.`);
          } catch (error) {
            control.disabled = false;
            showMessage(usersPanel.querySelector("[data-platform-users-feedback]"), error.message, "error");
          }
        }));
        usersPanel.querySelectorAll("[data-platform-user-revoke]").forEach((control) => control.addEventListener("click", async () => {
          const user = users[Number(control.dataset.platformUserRevoke)];
          if (!window.confirm(`Sign ${user.fullName} out of all active sessions?`)) return;
          control.disabled = true;
          try {
            const result = await api("/users/" + encodeURIComponent(user.id) + "/sessions/revoke", { method: "POST" });
            user.activeSessionCount = Math.max(0, count(user.activeSessionCount) - count(result.revokedSessions));
            draw(`${count(result.revokedSessions)} session(s) revoked for ${user.fullName}.`);
          } catch (error) {
            control.disabled = false;
            showMessage(usersPanel.querySelector("[data-platform-users-feedback]"), error.message, "error");
          }
        }));
        usersPanel.querySelectorAll("[data-platform-user-sessions]").forEach((control) => control.addEventListener("click", async () => {
          const user = users[Number(control.dataset.platformUserSessions)];
          const panel = usersPanel.querySelector("[data-platform-session-panel]");
          panel.innerHTML = loading;
          try {
            const sessions = await api("/users/" + encodeURIComponent(user.id) + "/sessions");
            const renderSessions = (feedback = "") => {
              panel.innerHTML = `<section class="admin-official"><h3>Active sessions for ${text(user.fullName)}</h3>
                <p class="message success" role="status" ${feedback ? "" : "hidden"}>${text(feedback)}</p>
                ${sessions.length ? `<ul class="admin-result-list">${sessions.map((session, index) => `<li>
                  <div class="admin-result-body"><strong id="platform-session-${index}-name">${text(session.userAgent || "Browser session")}</strong>
                  <small>IP address: ${text(session.ipAddress)}</small><small>Created ${time(session.createdAt)} · Expires ${time(session.expiresAt)}</small></div>
                  <button class="button ghost compact" type="button" aria-describedby="platform-session-${index}-name" data-revoke-platform-session="${index}">Revoke session</button>
                </li>`).join("")}</ul>` : empty("No active sessions found.")}</section>`;
              panel.querySelectorAll("[data-revoke-platform-session]").forEach((button) => button.addEventListener("click", async () => {
                const session = sessions[Number(button.dataset.revokePlatformSession)];
                if (!window.confirm(`Revoke this session for ${user.fullName}?`)) return;
                button.disabled = true;
                try {
                  await api("/users/" + encodeURIComponent(user.id) + "/sessions/" + encodeURIComponent(session.id) + "/revoke", { method: "POST" });
                  sessions.splice(sessions.indexOf(session), 1);
                  user.activeSessionCount = Math.max(0, number(user.activeSessionCount) - 1);
                  renderSessions("Session revoked.");
                } catch (error) {
                  button.disabled = false;
                  showMessage(panel.querySelector('[role="status"]'), error.message, "error");
                }
              }));
            };
            renderSessions();
          } catch (error) {
            panel.innerHTML = `<p class="message error">${text(error.message)}</p>`;
          }
        }));
        usersPanel.querySelectorAll("[data-platform-user-mfa]").forEach((control) => control.addEventListener("click", async () => {
          const user = users[Number(control.dataset.platformUserMfa)];
          if (!window.confirm(`Disable MFA for ${user.fullName}? They should enable it again after signing in.`)) return;
          control.disabled = true;
          try {
            const saved = await api("/users/" + encodeURIComponent(user.id) + "/mfa", {
              method: "PATCH", body: { enabled: false },
            });
            Object.assign(user, saved);
            draw(`MFA reset for ${user.fullName}.`);
          } catch (error) {
            control.disabled = false;
            showMessage(usersPanel.querySelector("[data-platform-users-feedback]"), error.message, "error");
          }
        }));
        usersPanel.querySelectorAll("[data-platform-user-password]").forEach((control) => control.addEventListener("click", async () => {
          const user = users[Number(control.dataset.platformUserPassword)];
          if (!window.confirm(`Email a password-reset code to ${user.fullName}?`)) return;
          control.disabled = true;
          try {
            const result = await api("/users/" + encodeURIComponent(user.id) + "/password-reset", { method: "POST" });
            draw(`Password-reset code sent to ${result.destination || "the registered email address"}.`);
          } catch (error) {
            control.disabled = false;
            showMessage(usersPanel.querySelector("[data-platform-users-feedback]"), error.message, "error");
          }
        }));
      };
      draw();
    });
    const policy = host.querySelector("[data-admin-policy]");
    if (!policy) return;
    const policyPath = "/platform-security-policy";
    const limits = [["minimumPasswordLength", "Minimum password length", 8, 64],
      ["passwordExpiryDays", "Password expiry days (0 disables)", 0, 365],
      ["lockoutFailedAttempts", "Failed attempts before lockout", 3, 20], ["lockoutMinutes", "Lockout minutes", 1, 1440]];
    const requirements = [["requireUppercase", "Uppercase letter"], ["requireLowercase", "Lowercase letter"],
      ["requireNumber", "Number"], ["requireSymbol", "Symbol"]];
    load(policy, () => api(policyPath), (value) => {
      if (!can("roles:create")) {
        policy.innerHTML = fields([...limits.map(([key, name]) => [name, count(value[key])]),
          ...requirements.map(([key, name]) => [name, value[key] ? "Required" : "Optional"])]);
        return;
      }
      policy.innerHTML = `<form class="form-stack">${limits.map(([key, name, min, max]) => `<label><span>${esc(name)}</span>
        <input name="${key}" type="number" required min="${min}" max="${max}" step="1" value="${esc(value[key])}"></label>`).join("")}
        <fieldset class="admin-checks"><legend>Required characters</legend>${requirements.map(([key, name]) =>
          `<label><input type="checkbox" name="${key}"${value[key] ? " checked" : ""}>${esc(name)}</label>`).join("")}</fieldset>
        ${message}${button("Save platform policy", "submit", true)}</form>`;
      bindSettingsForm(policy, () => policy.isConnected, (form) => {
        if (!window.confirm("Save this password and lockout policy for the platform?")) return null;
        const body = Object.fromEntries([
          ...limits.map(([key]) => [key, Number(form.elements[key].value)]),
          ...requirements.map(([key]) => [key, form.elements[key].checked]),
        ]);
        return api(policyPath, { method: "PUT", body });
      }, (saved, _form, feedback) => {
        if (saved) showMessage(feedback, "Platform security policy saved.", "success");
      });
    });
    const roles = host.querySelector("[data-admin-roles]");
    load(roles, () => Promise.all([api("/roles?tenantId=tenant_platform"),
      can("users:view") ? api("/users/platform-accounts") : Promise.resolve([]),
      can("roles:create") && canEditPlatformRoles() ? api("/permissions") : Promise.resolve([])]), ([definitions, users, permissionCatalog]) => {
      const canManageRoles = permissionCatalog.length > 0;
      roles.innerHTML = `${definitions.map((role, index) => `<section class="admin-official" data-platform-role="${index}"><details><summary>${text(role.name)}</summary>
        <ul>${role.permissionIds.map((permission) => `<li>${text(permission)}</li>`).join("")}</ul></details>
        ${canManageRoles && !role.protectedRole ? `<button class="button ghost compact" type="button" data-edit-platform-role="${index}">Edit role</button>` : ""}</section>`).join("")}
        ${!definitions.length ? empty("No platform roles found.") : ""}
        ${permissionCatalog.length ? `<details class="admin-official" data-platform-role-create><summary>Create platform role</summary>
          <form class="form-stack"><label><span>Platform role name</span><input name="name" maxlength="120" required></label>
          <fieldset class="admin-checks"><legend>Platform permissions</legend>${permissionCatalog.map((permission) => `<label>
            <input type="checkbox" name="permissionIds" value="${esc(permission.id)}"><span>${text(permission.id)}${permission.description ? ` — ${text(permission.description)}` : ""}</span>
          </label>`).join("")}</fieldset>${message}${button("Create platform role", "submit", true)}</form></details>` : ""}
        ${canManageRoles ? '<div data-platform-role-editor></div>' : ""}
        ${users.length ? `<label class="admin-role-picker"><span>Platform account</span><select>
          <option value="">Select an account</option>${users.map((user, index) =>
            `<option value="${index}">${text(user.fullName)} (${text(user.email)})</option>`).join("")}</select></label><div data-role-assignment></div>` : ""}`;
      const creator = roles.querySelector("[data-platform-role-create]");
      if (creator) bindSettingsForm(creator, () => creator.isConnected, (form) => {
        const permissionIds = new FormData(form).getAll("permissionIds");
        if (!permissionIds.length) throw new Error("Select at least one permission.");
        return api("/roles", { method: "POST", body: {
          tenantId: "tenant_platform", name: form.elements.name.value.trim(), permissionIds,
        } });
      }, (saved, _form, feedback) => {
        if (!saved) return;
        definitions.push(saved);
        creator.insertAdjacentHTML("beforebegin", `<details class="admin-official"><summary>${text(saved.name)}</summary>
          <ul>${saved.permissionIds.map((permission) => `<li>${text(permission)}</li>`).join("")}</ul></details>`);
        showMessage(feedback, `${saved.name} role created.`, "success");
      });
      roles.querySelectorAll("[data-edit-platform-role]").forEach((control) => control.addEventListener("click", () => {
        const role = definitions[Number(control.dataset.editPlatformRole)];
        const editor = roles.querySelector("[data-platform-role-editor]");
        const assigned = new Set(role.permissionIds);
        editor.innerHTML = `<form class="form-stack"><label><span>Edit platform role name</span>
          <input name="name" maxlength="120" value="${esc(role.name)}" required></label>
          <fieldset class="admin-checks"><legend>Edit platform permissions</legend>${permissionCatalog.map((permission) => `<label>
            <input type="checkbox" name="permissionIds" value="${esc(permission.id)}" ${assigned.has(permission.id) ? "checked" : ""}>
            <span>${text(permission.id)}${permission.description ? ` — ${text(permission.description)}` : ""}</span></label>`).join("")}</fieldset>
          ${message}<div class="action-row">${button("Save platform role", "submit", true)}
          <button class="button ghost" type="button" data-cancel-platform-role>Cancel</button></div></form>`;
        editor.querySelector("[data-cancel-platform-role]").addEventListener("click", () => editor.replaceChildren());
        bindSettingsForm(editor, () => editor.isConnected, (form) => {
          const permissionIds = new FormData(form).getAll("permissionIds");
          if (!permissionIds.length) throw new Error("Select at least one permission.");
          if (!window.confirm(`Update the ${role.name} platform role?`)) return null;
          return api("/roles/" + encodeURIComponent(role.id), { method: "PATCH", body: {
            name: form.elements.name.value.trim(), permissionIds,
          } });
        }, (saved, _form, feedback) => {
          if (!saved) return;
          Object.assign(role, saved);
          const section = roles.querySelector(`[data-platform-role="${control.dataset.editPlatformRole}"]`);
          section.querySelector("summary").textContent = saved.name;
          section.querySelector("ul").innerHTML = saved.permissionIds.map((permission) => `<li>${text(permission)}</li>`).join("");
          showMessage(feedback, `${saved.name} role updated.`, "success");
        });
        editor.querySelector("input").focus();
      }));
      const select = roles.querySelector("select");
      if (!select) return;
      select.addEventListener("change", () => {
        const panel = roles.querySelector("[data-role-assignment]");
        const user = select.value === "" ? null : users[Number(select.value)];
        panel.replaceChildren();
        if (!user) return;
        const assignment = document.createElement("div");
        panel.append(assignment);
        const path = "/users/" + encodeURIComponent(user.id) + "/roles";
        load(assignment, () => api(path), (result) => {
          const assigned = new Set(result.roleIds);
          const editable = canEditPlatformRoles() && user.id !== sessionUserId();
          assignment.innerHTML = `<form class="form-stack"><fieldset class="admin-checks"><legend>Assigned roles</legend>
            ${definitions.map((role) => `<label><input type="checkbox" name="roleIds" value="${esc(role.id)}"
              ${assigned.has(role.id) ? "checked" : ""} ${editable ? "" : "disabled"}>${text(role.name)}</label>`).join("")}
            </fieldset>${message}${editable ? button("Save role assignments", "submit", true) : ""}</form>`;
          if (!editable) return;
          bindSettingsForm(assignment, () => assignment.isConnected, (form) => {
            const roleIds = new FormData(form).getAll("roleIds");
            if (!roleIds.length) throw new Error("Assign at least one role.");
            if (!window.confirm(`Update platform roles for ${user.fullName}?`)) return null;
            return api(path, { method: "PUT", body: { roleIds } });
          }, (saved, _form, feedback) => {
            if (saved) showMessage(feedback, "Role assignments saved.", "success");
          });
        });
      });
    });
  }

  function saccoWorkspace(host, sacco, initialSection, { onBack, onSection, onRelworx }) {
    const sections = [["profile", "Profile and officials", profile], ["readiness", "Setup and KYC", readiness]];
    if (can("subscriptions:view")) sections.push(["billing", "Billing and payments", billing], ["sms", "SMS wallets", sms]);
    host.innerHTML = `<div class="card-heading"><div><h2>${text(sacco.name)}</h2><p class="muted">${text(sacco.saccoCode || sacco.id)}</p></div>
      <div class="action-row"><button type="button" class="button ghost compact" data-back>Back to SACCOs</button>
        ${can("tenants:manage") ? '<button type="button" class="button ghost compact" data-relworx>Relworx settings</button>' : ""}
      </div></div><div data-membership></div><nav class="settings-tabs" aria-label="SACCO details">${sections.map(([id, name]) =>
        `<button type="button" class="settings-tab" data-sacco-section="${id}">${esc(name)}</button>`).join("")}</nav><div data-sacco-section-panel></div>`;
    host.querySelector("[data-back]").addEventListener("click", onBack);
    host.querySelector("[data-relworx]")?.addEventListener("click", () => onRelworx(sacco));
    void membershipMetrics(host.querySelector("[data-membership]"), sacco);
    const sectionPanel = host.querySelector("[data-sacco-section-panel]");
    const controls = [...host.querySelectorAll("[data-sacco-section]")];
    function select(id) {
      const [selected, , draw] = sections.find(([key]) => key === id) || sections[0];
      controls.forEach((control) => control.setAttribute("aria-current", control.dataset.saccoSection === selected ? "true" : "false"));
      onSection(selected);
      const mounted = document.createElement("div");
      sectionPanel.replaceChildren(mounted);
      draw(mounted, sacco);
    }
    controls.forEach((control) => control.addEventListener("click", () => select(control.dataset.saccoSection)));
    select(initialSection);
  }

  function depositChannels(host) {
    const kampalaDate = new Intl.DateTimeFormat("sv-SE", { timeZone: "Africa/Kampala", dateStyle: "short" });
    const today = new Date();
    const ugx = (amount) => money.format(number(amount));
    const paymentCount = (total) => `${count(total)} ${total === 1 ? "deposit" : "deposits"}`;
    host.innerHTML = `<article class="content-card">
      <h2>Posted cash and mobile money deposits</h2>
      <p class="muted">Member fund deposits by SACCO. Dates use Kampala time.</p>
      <form class="admin-search payment-report-filters">
        <label><span>From</span><input type="date" name="from" required value="${kampalaDate.format(new Date(today.getTime() - 29 * 86400000))}"></label>
        <label><span>To</span><input type="date" name="to" required value="${kampalaDate.format(today)}"></label>
        <label><span>Fund product</span><select name="product"><option value="">All fund products</option></select></label>
        ${button("Apply filters", "submit", true)}
      </form>
      <button type="button" class="button ghost compact" data-deposit-back hidden>Back to all SACCOs</button>
      <div data-payment-results aria-live="polite"></div>
      <nav class="fleet-pages" aria-label="Deposit report pages"><p data-deposit-page class="muted" role="status"></p>
        <div>${button("Previous")}${button("Next")}</div></nav>
    </article>`;
    const form = host.querySelector("form");
    const product = form.elements.product;
    const results = host.querySelector("[data-payment-results]");
    const back = host.querySelector("[data-deposit-back]");
    const pageStatus = host.querySelector("[data-deposit-page]");
    const [previous, next] = host.querySelectorAll("nav button");
    let sacco = null;
    let summaryPage = 0;
    let page = 0;
    let revision = 0;
    let filters = Object.fromEntries(new FormData(form));

    function summary(row) {
      return fields([
        ["Cash", `${ugx(row.cashAmount)} · ${paymentCount(row.cashCount)}`],
        ["Mobile money", `${ugx(row.mobileAmount)} · ${paymentCount(row.mobileCount)}`],
      ]);
    }

    async function refresh() {
      const request = ++revision;
      previous.disabled = next.disabled = true;
      pageStatus.textContent = "";
      results.innerHTML = loading;
      results.setAttribute("aria-busy", "true");
      try {
        const report = await api(route("/platform-reports/sacco-deposit-channels", {
          ...filters, tenantId: sacco?.tenantId || "", page,
        }));
        if (request !== revision || !results.isConnected) return;
        const options = new Map(report.products.map((row) => [row.key,
          `${row.fundName} · ${row.productName} (${row.productCode})`]));
        if (filters.product && !options.has(filters.product)) options.set(filters.product, "Selected fund product (no matching deposits)");
        product.replaceChildren(new Option("All fund products", ""), ...Array.from(options, ([key, name]) => new Option(name, key)));
        product.value = filters.product;
        back.hidden = !sacco;
        if (sacco) {
          results.innerHTML = `<h3>${text(sacco.tenantName)} · ${text(sacco.saccoCode)}</h3>
            ${report.saccos.length ? summary(report.saccos[0]) : ""}
            ${report.deposits.length ? `<ul class="admin-result-list">${report.deposits.map((row) =>
              `<li><div class="admin-result-body"><strong>${text(row.fundName)} · ${text(row.productName)}</strong>
                ${fields([["Amount", ugx(row.amount)], ["Channel", titleCase(row.channel)],
                ["Deposit reference", text(row.reference)], ["Provider reference", text(row.providerReference)],
                ["Posted", text(time(row.postedAt))]])}</div></li>`).join("")}</ul>`
              : empty("No posted deposits match these filters.")}`;
        } else {
          results.innerHTML = report.saccos.length ? `<ul class="admin-result-list">${report.saccos.map((row, index) =>
            `<li><div class="admin-result-body"><strong>${text(row.tenantName)} · ${text(row.saccoCode)}</strong>${summary(row)}</div>
              <button type="button" class="button ghost compact" data-deposit-sacco="${index}"
                aria-label="View deposits for ${text(row.tenantName)}">View deposits</button></li>`).join("")}</ul>`
            : empty("No SACCO deposits match these filters.");
          results.querySelectorAll("[data-deposit-sacco]").forEach((control) => control.addEventListener("click", () => {
            summaryPage = page;
            page = 0;
            sacco = report.saccos[Number(control.dataset.depositSacco)];
            void refresh();
          }));
        }
        const length = sacco ? report.deposits.length : report.saccos.length;
        const unit = sacco ? "deposits" : "SACCOs";
        pageStatus.textContent = length
          ? `${count(report.page * report.size + 1)}–${count(report.page * report.size + length)} of ${count(report.totalRows)} ${unit}`
          : `0 ${unit}`;
        previous.disabled = page === 0;
        next.disabled = (page + 1) * report.size >= report.totalRows;
      } catch (error) {
        if (request !== revision || !results.isConnected) return;
        results.innerHTML = empty(error.message) + button("Retry");
        results.lastElementChild.addEventListener("click", refresh);
      } finally {
        if (request === revision) results.removeAttribute("aria-busy");
      }
    }

    form.addEventListener("submit", (event) => {
      event.preventDefault();
      filters = Object.fromEntries(new FormData(form));
      page = summaryPage = 0;
      void refresh();
    });
    back.addEventListener("click", () => { sacco = null; page = summaryPage; void refresh(); });
    previous.addEventListener("click", () => { page -= 1; void refresh(); });
    next.addEventListener("click", () => { page += 1; void refresh(); });
    void refresh();
  }

  function paymentMethods(host) {
    const kampalaDate = new Intl.DateTimeFormat("sv-SE", { timeZone: "Africa/Kampala", dateStyle: "short" });
    const today = new Date();
    const labels = { cash: "Cash", mobile_money: "Mobile money", other: "Other or unclassified" };
    const products = { sacco_subscription: "SACCO subscription", member_subscription: "Member app subscription",
      sacco_sms: "SACCO SMS credits", member_sms: "Member SMS credits" };
    host.innerHTML = `<article class="content-card">
      <h2>Tereka subscriptions and SMS purchases</h2>
      <p class="muted">Compare payments received across SACCOs. Dates use Kampala time.</p>
      <form class="admin-search payment-report-filters">
        <label><span>From</span><input type="date" name="from" required
          value="${kampalaDate.format(new Date(today.getTime() - 29 * 86400000))}"></label>
        <label><span>To</span><input type="date" name="to" required value="${kampalaDate.format(today)}"></label>
        <label><span>Records</span><select name="attempts"><option value="false">Collected</option>
          <option value="true">Uncollected attempts</option></select></label>
        ${button("Apply filters", "submit", true)}
      </form>
      <p data-payment-scope class="muted">All SACCOs</p>
      ${can("tenants:view") ? `<details><summary>Filter by SACCO</summary><div data-directory></div></details>
        <button type="button" class="button ghost compact" data-clear-sacco hidden>Clear SACCO filter</button>` : ""}
      <div data-payment-results aria-live="polite"></div>
      <nav class="fleet-pages" aria-label="Payment report pages"><p data-payment-page class="muted" role="status"></p>
        <div>${button("Previous")}${button("Next")}</div></nav>
    </article>`;
    const form = host.querySelector("form");
    const results = host.querySelector("[data-payment-results]");
    const scope = host.querySelector("[data-payment-scope]");
    const pageStatus = host.querySelector("[data-payment-page]");
    const [previous, next] = host.querySelectorAll("nav button");
    const picker = host.querySelector("details");
    const clear = host.querySelector("[data-clear-sacco]");
    let sacco = null;
    let page = 0;
    let revision = 0;
    let filters = Object.fromEntries(new FormData(form));

    async function refresh() {
      const request = ++revision;
      previous.disabled = next.disabled = true;
      pageStatus.textContent = "";
      results.innerHTML = loading;
      results.setAttribute("aria-busy", "true");
      try {
        const report = await api(route("/platform-billing/payment-methods", {
          ...filters, page, tenantId: sacco?.id || "",
        }));
        if (request !== revision || !results.isConnected) return;
        const collected = report.totals.filter((total) => total.collected);
        const attempts = report.totals.filter((total) => !total.collected);
        const received = collected.reduce((sum, total) => sum + number(total.amount), 0);
        const cards = Object.entries(labels).map(([method, name]) => {
          const matching = collected.filter((total) => total.method === method);
          const amount = matching.reduce((sum, total) => sum + number(total.amount), 0);
          const transactions = matching.reduce((sum, total) => sum + number(total.transactions), 0);
          const share = received ? (amount / received * 100).toLocaleString("en-UG", { maximumFractionDigits: 1 }) : "0";
          return `<article class="metric-card"><span>${name}</span><strong>${money.format(amount)}</strong>
            <small>${count(transactions)} ${transactions === 1 ? "payment" : "payments"} · ${share}% of amount collected</small></article>`;
        }).join("");
        const rows = report.rows.length ? `<ul class="admin-result-list">${report.rows.map((row) =>
          `<li><div class="admin-result-body"><strong>${text(row.saccoName)} · ${text(products[row.product] || label(row.product))}</strong>
          ${fields([["SACCO code", text(row.saccoCode)], ["Amount", money.format(number(row.amount))],
            ["Method", text(labels[row.method])], ["Recorded channel", text(row.recordedChannel)],
            ["Status", titleCase(row.status)], ["Payment reference", text(row.reference)],
            ["Provider reference", text(row.providerReference)], ["Date", text(time(row.occurredAt))]])}</div></li>`).join("")}</ul>`
          : empty("No payment records match these filters.");
        const attemptCount = attempts.reduce((sum, total) => sum + number(total.transactions), 0);
        results.innerHTML = `<h3>Amount collected · ${money.format(received)}</h3><div class="metric-grid payment-report-metrics">${cards}</div>
          <h3>Uncollected attempts · ${count(attemptCount)}</h3>
          ${attempts.length ? fields(attempts.map((total) => [
            `${labels[total.method]} · ${label(total.status)}`, count(total.transactions),
          ])) : '<p class="muted">No uncollected attempts in this period.</p>'}
          <h3>${filters.attempts === "true" ? "Uncollected payment attempts" : "Collected payments"}</h3>${rows}`;
        pageStatus.textContent = report.rows.length
          ? `${count(report.page * report.size + 1)}–${count(report.page * report.size + report.rows.length)} of ${count(report.totalRows)}`
          : "0 records";
        previous.disabled = page === 0;
        next.disabled = (page + 1) * report.size >= report.totalRows;
      } catch (error) {
        if (request !== revision || !results.isConnected) return;
        results.innerHTML = empty(error.message) + button("Retry");
        results.lastElementChild.addEventListener("click", refresh);
      } finally {
        if (request === revision) results.removeAttribute("aria-busy");
      }
    }

    function selectSacco(selected) {
      sacco = selected;
      picker.open = false;
      clear.hidden = !selected;
      scope.textContent = selected ? `${selected.name} · ${selected.saccoCode || selected.id}` : "All SACCOs";
      page = 0;
      void refresh();
    }
    if (picker) {
      picker.addEventListener("toggle", () => {
        const directoryHost = picker.querySelector("[data-directory]");
        if (picker.open && !directoryHost.hasChildNodes()) directory(directoryHost, selectSacco, true);
      });
      clear.addEventListener("click", () => selectSacco(null));
    }
    form.addEventListener("submit", (event) => {
      event.preventDefault();
      filters = Object.fromEntries(new FormData(form));
      page = 0;
      void refresh();
    });
    previous.addEventListener("click", () => { page -= 1; void refresh(); });
    next.addEventListener("click", () => { page += 1; void refresh(); });
    void refresh();
  }

  return { chooser, depositChannels, directory, inventory, membershipMetrics, paymentMethods, saccoWorkspace, security, sms };
};
