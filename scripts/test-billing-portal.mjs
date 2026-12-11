import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { readFile } from "node:fs/promises";

const [html, css, js, server, build, vite, caddy] = await Promise.all([
  readFile("portal/index.html", "utf8"),
  readFile("portal/portal.css", "utf8"),
  readFile("portal/portal.js", "utf8"),
  readFile("server.mjs", "utf8"),
  readFile("scripts/build-frontend.mjs", "utf8"),
  readFile("vite.config.mjs", "utf8"),
  readFile("deploy/Caddyfile", "utf8")
]);

assert.match(html, /data-account-type="staff"/);
assert.match(html, /data-account-type="member"/);
assert.match(html, /data-view="subscriptions"/);
assert.match(html, /data-view="sms"/);
assert.match(css, /--navy: #0b1739/);
assert.match(css, /@media \(max-width: 620px\)/);
assert.match(js, /\/auth\/login/);
assert.match(js, /\/member-auth\/login/);
assert.match(js, /\/subscriptions\/\$\{encodeURIComponent\(targetId\)\}\/pesapal-checkout/);
assert.match(js, /\/member-auth\/pesapal-checkouts/);
assert.match(js, /\/members\/pesapal-checkouts/);
assert.match(js, /"Idempotency-Key": crypto\.randomUUID\(\)/);
assert.match(js, /sessionStorage\.setItem/);
assert.match(build, /portal\/index\.html/);
assert.match(build, /portal\/admin-workspace\.js/);
assert.match(server, /\/portal\/index\.html/);
assert.match(server, /"\/AdminPortal"/);
assert.match(server, /retiredRootPaths\.has\(url\.pathname\)/);
assert.match(vite, /"\/AdminPortal"/);
assert.match(vite, /retiredRootEntries\.has\(url\.pathname\)/);
assert.match(caddy, /@portal path \/portal \/portal\/ \/AdminPortal \/AdminPortal\//);
assert.match(caddy, /@retired_root path \/ \/index\.html/);
assert.match(caddy, /handle @retired_root \{\s+respond 404/);
assert.doesNotMatch(caddy, /try_files \{path\} \/index\.html/);

for (const file of [
  "mobile/staff_app/lib/features/subscription/subscription_screen.dart",
  "mobile/staff_app/lib/features/subscription/subscriptions_hub_screen.dart",
  "mobile/staff_app/lib/features/subscription/member_subscriptions_screen.dart",
  "mobile/member_app/lib/features/subscription/subscription_screen.dart",
  "mobile/member_app/lib/features/sms/sms_screen.dart",
  "mobile/proprietor_app/lib/src/screens/billing_screen.dart"
]) {
  const source = await readFile(file, "utf8");
  assert.doesNotMatch(source, /launchUrl\(|Open Pesapal|Continue to Pesapal|Pay with Pesapal/, `${file} still starts a mobile checkout`);
}

await verifyPortalEntryRoutes();

console.log("Billing portal contract checks passed.");

async function verifyPortalEntryRoutes() {
  const port = Number(process.env.PORTAL_ROUTE_TEST_PORT || 5299);
  const origin = `http://127.0.0.1:${port}`;
  const child = spawn(process.execPath, ["server.mjs"], {
    cwd: process.cwd(),
    env: {
      ...process.env,
      PORT: String(port),
      SACCO_NODE_API_ENABLED: "true",
      SACCO_SERVE_BUNDLE: "true"
    },
    stdio: ["ignore", "pipe", "pipe"]
  });
  let output = "";
  child.stdout.on("data", (chunk) => { output += chunk.toString(); });
  child.stderr.on("data", (chunk) => { output += chunk.toString(); });

  try {
    await waitForPortal(origin, child, () => output);
    assert.equal((await fetch(`${origin}/`)).status, 404, "The retired root page must not be served");
    assert.equal((await fetch(`${origin}/index.html`)).status, 404, "The retired index page must not be served directly");
    for (const path of ["/portal", "/portal/", "/AdminPortal", "/AdminPortal/"]) {
      const response = await fetch(`${origin}${path}`);
      assert.equal(response.status, 200, `${path} should serve the portal`);
      assert.match(await response.text(), /<title>Tereka Online Portal<\/title>/);
    }
    assert.equal((await fetch(`${origin}/portal/admin-workspace.js`)).status, 200, "Admin portal runtime should be served");
  } finally {
    child.kill();
  }
}

async function waitForPortal(origin, child, output) {
  const deadline = Date.now() + 8000;
  while (Date.now() < deadline) {
    if (child.exitCode !== null) throw new Error(`Portal server exited early.\n${output()}`);
    try {
      const response = await fetch(`${origin}/portal`);
      if (response.ok) return;
    } catch {
      // The server may still be binding its local port.
    }
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
  throw new Error(`Portal server did not start.\n${output()}`);
}
