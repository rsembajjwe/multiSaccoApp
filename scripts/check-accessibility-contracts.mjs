import { readFile } from "node:fs/promises";

const root = new URL("..", import.meta.url);
const auth = await readFile(new URL("app.auth.js", root), "utf8");
const core = await readFile(new URL("app.core.js", root), "utf8");
const shell = await readFile(new URL("app.shell.js", root), "utf8");
const styles = await readFile(new URL("styles.css", root), "utf8");
const portalIndex = await readFile(new URL("portal/index.html", root), "utf8");
const portalScript = await readFile(new URL("portal/portal.js", root), "utf8");
const portalAdmin = await readFile(new URL("portal/admin-workspace.js", root), "utf8");
const portalStyles = await readFile(new URL("portal/portal.css", root), "utf8");

const checks = [
  [auth, 'class="skip-link" href="#login-main"', "login skip link"],
  [auth, 'id="login-main" tabindex="-1"', "login main landmark target"],
  [auth, 'role="alert" aria-live="assertive"', "auth errors announce assertively"],
  [core, 'aria-describedby="${hintId}"', "field hints connect to inputs"],
  [core, '<small id="${hintId}">', "field hints expose stable ids"],
  [shell, 'class="skip-link" href="#main-content"', "authenticated skip link"],
  [shell, 'id="main-content" tabindex="-1"', "authenticated main landmark target"],
  [shell, 'aria-label="${escapeHtml(portal)} navigation"', "named sidebar navigation"],
  [shell, 'aria-current="page"', "active navigation current-page marker"],
  [shell, 'aria-label="Session menu, ${escapeHtml(sessionTimeLabel())}"', "session menu accessible label"],
  [shell, 'aria-label="Help menu"', "help menu accessible label"],
  [shell, 'aria-label="Account menu for ${escapeHtml(displayName())}"', "account menu accessible label"],
  [styles, "button:focus-visible", "visible button focus"],
  [styles, ".skip-link:focus", "visible skip link focus"],
  [styles, "@media (prefers-reduced-motion: reduce)", "reduced motion media query"],
  [styles, "@media (pointer: coarse)", "coarse pointer touch target media query"],
  [styles, "min-height: 44px", "44px coarse pointer controls"],
  [styles, "min-width: 24px", "coarse pointer checkbox target"],
  [portalIndex, 'aria-label="Portal navigation"', "consolidated portal named navigation"],
  [portalIndex, 'id="viewTitle" tabindex="-1"', "consolidated portal view heading focus target"],
  [portalStyles, ".button:focus-visible, .icon-button:focus-visible", "consolidated portal visible action focus"],
  [portalStyles, ".withdrawal-report-table-wrap:focus-visible", "withdrawal report scroll region focus"],
  [portalScript, 'aria-label="Withdrawal report summary"', "withdrawal report named summary"],
  [portalScript, 'role="region" aria-label="${escapeHtml(model.detailLabel)} withdrawal balances" tabindex="0"', "withdrawal report named scroll region"],
  [portalScript, 'aria-describedby="staff-account-${index}-name"', "SACCO staff actions identify their account"],
  [portalScript, 'id="staffSessionInspector" aria-live="polite"', "SACCO session updates announce politely"],
  [portalAdmin, 'aria-describedby="platform-account-${index}-name"', "platform staff actions identify their account"],
  [portalAdmin, 'data-platform-session-panel aria-live="polite"', "platform session updates announce politely"]
];

for (const [content, marker, label] of checks) {
  if (!content.includes(marker)) {
    throw new Error(`${label} missing marker: ${marker}`);
  }
}

console.log(`Accessibility contract check passed (${checks.length} markers).`);
