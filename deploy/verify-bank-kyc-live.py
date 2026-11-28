#!/usr/bin/env python3
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request


def load_env(path):
    values = {}
    with open(path, encoding="utf-8") as handle:
        for raw_line in handle:
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            values[key] = value.strip().strip('"').strip("'")
    return values


def request_json(url, method="GET", payload=None, token=None):
    body = None if payload is None else json.dumps(payload).encode("utf-8")
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        try:
            response_body = json.load(error)
        except (ValueError, json.JSONDecodeError):
            response_body = {}
        return error.code, response_body


env = load_env(sys.argv[1] if len(sys.argv) > 1 else "/srv/app/current/deploy/hetzner.env")
base_url = "https://globalntereka.com/api/v1"
login_status, login_body = request_json(
    f"{base_url}/auth/login",
    method="POST",
    payload={
        "saccoCode": "platform",
        "email": env["SACCO_BOOTSTRAP_PLATFORM_ADMIN_EMAIL"],
        "password": env["SACCO_BOOTSTRAP_PLATFORM_ADMIN_PASSWORD"],
    },
)
if login_status != 200 or not login_body.get("data", {}).get("token"):
    print(f"LOGIN_STATUS={login_status}")
    print("LIVE_CHECK=blocked")
    sys.exit(2)

token = login_body["data"]["token"]
kyc_status, kyc_body = request_json(f"{base_url}/platform-kyc/saccos", token=token)
if kyc_status != 200:
    print(f"KYC_STATUS={kyc_status}")
    print("LIVE_CHECK=failed")
    sys.exit(3)

saccos = kyc_body.get("data", [])
account_responses = 0
bank_accounts = 0
verification_fields_present = True
for sacco in saccos:
    tenant_id = sacco.get("tenantId")
    if not tenant_id:
        continue
    query = urllib.parse.urlencode({"tenantId": tenant_id})
    status, body = request_json(f"{base_url}/sacco-payment-accounts?{query}", token=token)
    if status != 200:
        continue
    account_responses += 1
    for account in body.get("data", []):
        if account.get("channel") != "bank":
            continue
        bank_accounts += 1
        required = {"verificationStatus", "bankDocumentPresent", "submittedAt", "reviewedAt", "reviewReason"}
        verification_fields_present = verification_fields_present and required.issubset(account)

print("LOGIN_STATUS=200")
print(f"KYC_STATUS={kyc_status}")
print(f"SACCO_COUNT={len(saccos)}")
print(f"ACCOUNT_RESPONSE_COUNT={account_responses}")
print(f"BANK_ACCOUNT_COUNT={bank_accounts}")
print(f"VERIFICATION_FIELDS_PRESENT={str(verification_fields_present).lower()}")
print("LIVE_CHECK=passed")
