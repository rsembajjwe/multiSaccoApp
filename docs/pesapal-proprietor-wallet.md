# Pesapal proprietor wallet

All money paid to the platform proprietor is designated for Pesapal API 3.0. SACCO-owned collection methods remain tenant-specific and are not selected by this configuration.

## Settings

The Proprietor app exposes **More → Wallet settings** for platform administrators with subscription-management permission.

- Environment: `sandbox` or `live`.
- Merchant name.
- Pesapal consumer key and consumer secret, encrypted at rest and never returned to the app.
- Public IPN URL registered with Pesapal.
- Pesapal-issued IPN ID used as the order `notification_id`.
- Customer callback URL.
- Activation switch, blocked until every required setting is present.
- Merchant KYC status, Pesapal approval/case reference, review note, and review timestamp.
- Currency fixed to `UGX` and provider policy fixed to `PESAPAL_ONLY`.

Live IPN and callback URLs must use HTTPS. Loopback and localhost URLs are rejected because Pesapal must reach the IPN endpoint. Sandbox collections can be enabled while merchant onboarding is in progress, but live collections require an explicitly recorded `approved` merchant KYC status and approval reference.

Merchant KYC is performed by Pesapal, not by saccoApp. The proprietor app records Pesapal's outcome for activation control and auditability; it does not collect or store directors' identity documents. Changing the configured merchant name automatically invalidates the recorded approval. Recording a non-approved status while live mode is selected also disables collections.

## Pesapal setup sequence

1. Open a Pesapal business/merchant account and obtain the live consumer key and consumer secret.
2. Save sandbox credentials first and keep collections disabled.
3. Deploy the public IPN handler and customer callback page.
4. Register the IPN URL through Pesapal API 3.0 and save the returned IPN ID.
5. Complete an end-to-end sandbox payment and status-query test.
6. Complete Pesapal's merchant KYC/onboarding process.
7. In the proprietor app, record the approved status and Pesapal approval or case reference.
8. Enter live credentials and HTTPS URLs, then enable proprietor collections.

Official references:

- Authentication: https://developer.pesapal.com/how-to-integrate/e-commerce/api-30-json/authentication
- Register IPN URL: https://developer.pesapal.com/how-to-integrate/e-commerce/api-30-json/registeripnurl
- Transaction status: https://developer.pesapal.com/how-to-integrate/e-commerce/api-30-json/gettransactionstatus

## Payment flow

1. Authorized SACCO staff creates a checkout with an idempotency key.
2. The backend creates a unique merchant reference and submits the order to Pesapal.
3. The staff app opens Pesapal's hosted checkout URL in the device browser.
4. The public IPN endpoint acknowledges the notification, then queries Pesapal's transaction-status API. Callback parameters are never trusted as proof of payment.
5. A completed transaction is posted once after amount, currency, tracking ID, and merchant reference match the stored order.
6. Repeated IPNs and status checks are idempotent and cannot duplicate the subscription payment.

Pesapal also supports three prepaid purchase types:

- Member-app annual subscription for the purchaser or another active member in the same SACCO.
- Personal member SMS credits for the purchaser or another active member in the same SACCO.
- SACCO SMS credits purchased by authorized staff.

The proprietor app continues to support audited cash sales of SACCO and member SMS credits. Online purchases use Pesapal and are credited only after server-side verification.

The legacy SACCO self-payment and platform-fee mobile-money routes are no longer exposed. Platform subscription payments use Pesapal checkout only. Platform administrators retain the existing reconciliation endpoint for exceptional support cases; it is not available in the SACCO staff app.

## Payment descriptions

New orders use short ASCII descriptions with the SACCO ID and, for member purchases, the beneficiary's membership number. For example, `Tereka HOIM HOIM-0002 SMS 10` identifies the member receiving the credits. SACCO-level orders use the SACCO ID alone.

Merchant references include the SACCO ID and include the membership number when it fits Pesapal's 50-character limit. The full membership number remains in the order description. Pesapal and the bank decide what appears in their SMS messages and statement narrations, including which fields they show or truncate.
