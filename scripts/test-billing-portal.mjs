import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const [html, css, js, server, build, caddy] = await Promise.all([
  readFile("portal/index.html", "utf8"),
  readFile("portal/portal.css", "utf8"),
  readFile("portal/portal.js", "utf8"),
  readFile("server.mjs", "utf8"),
  readFile("scripts/build-frontend.mjs", "utf8"),
  readFile("deploy/Caddyfile", "utf8")
]);

assert.match(html, /data-account-type="staff"/);
assert.match(html, /data-account-type="member"/);
assert.match(html, /SACCO workspace/);
for (const view of ["balances", "loans", "subscriptions", "sms"]) {
  assert.match(html, new RegExp(`data-view="${view}"`));
}
assert.match(css, /color-scheme: dark/);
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
assert.match(server, /\/portal\/index\.html/);
assert.match(caddy, /@portal path \/portal \/portal\//);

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

console.log("Billing portal contract checks passed.");
