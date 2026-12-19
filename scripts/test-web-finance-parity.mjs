import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";

const fields = {
  newTransactionType: "withdrawal", newTransactionAmount: "5000",
  newTransactionMemberId: "member-test", newTransactionChannel: "cash",
  withdrawalAuthorizationReference: "FORM-001",
};
const state = {};
const requests = [];
let confirmed = false;
const context = vm.createContext({
  state,
  value: (key) => fields[key] ?? "",
  hasPermission: () => true,
  renderShell() {},
  refreshAll: async () => {},
  normal: (value) => String(value).toLowerCase(),
  money: new Intl.NumberFormat("en-UG"),
  confirm: () => confirmed,
  api: async (path, options) => {
    requests.push({ path, body: options?.body && JSON.parse(options.body) });
    if (path.includes("/quote")) return { fee: 100 };
    return { reference: "TEST-WITHDRAWAL", status: "pending_approval" };
  },
});
vm.runInContext(await readFile("app.finance-actions.js", "utf8"), context);
const submitter = { disabled: false };
const event = { preventDefault() {}, submitter };
await context.createTransactionFromForm(event);
assert.equal(requests.length, 1);
assert.equal(submitter.disabled, false);
confirmed = true;
await context.createTransactionFromForm(event);
assert.deepEqual(requests.at(-1).body.expectedFee, 100);
assert.equal(requests.at(-1).body.authorizationReference, "FORM-001");
assert.match(state.transactionFormMessage, /Chairperson review/);
fields.withdrawalAuthorizationReference = "";
const callsBefore = requests.length;
await context.createTransactionFromForm(event);
assert.equal(requests.length, callsBefore);
assert.match(state.transactionFormError, /signed withdrawal authorization/);
console.log("Web withdrawal authorization, quote and cancellation checks passed.");
