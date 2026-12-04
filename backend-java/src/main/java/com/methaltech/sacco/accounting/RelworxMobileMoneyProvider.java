package com.methaltech.sacco.accounting;

import com.methaltech.sacco.config.ProviderCredentialService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

@Component
class RelworxMobileMoneyProvider implements MobileMoneyProvider {
    static final String ID = "relworx";
    static final String ACCOUNT = "account_no";
    static final String API_KEY = "api_key";
    static final String WEBHOOK_KEY = "webhook_key";
    static final String API_VERIFIED = "api_verified";
    static final String WEBHOOK_VERIFIED = "webhook_verified";
    static final String ENABLED = "enabled";

    private final RestClient client;
    private final ProviderCredentialService credentials;

    RelworxMobileMoneyProvider(RestClient.Builder builder, ProviderCredentialService credentials) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(12_000);
        this.client = builder.clone().requestFactory(factory).baseUrl("https://payments.relworx.com/api")
                .defaultHeader("Accept", "application/vnd.relworx.v2").build();
        this.credentials = credentials;
    }

    @Override
    public String providerId() {
        return ID;
    }

    @Override
    public boolean isConfigured() {
        // Never select Relworx as a platform or cross-tenant fallback.
        return false;
    }

    Map<String, String> settings(String tenantId) {
        return credentials.storedValues(tenantId, ID);
    }

    boolean enabled(String tenantId) {
        Map<String, String> settings = settings(tenantId);
        return flag(settings, ENABLED) && flag(settings, API_VERIFIED) && flag(settings, WEBHOOK_VERIFIED);
    }

    static boolean flag(Map<String, String> settings, String key) {
        return "true".equals(settings.get(key));
    }

    void verifyAccount(Map<String, String> settings) {
        try {
            JsonNode response = client.get()
                    .uri("/mobile-money/check-wallet-balance?account_no={account}&currency=UGX", settings.get(ACCOUNT))
                    .headers(headers -> headers.setBearerAuth(settings.get(API_KEY)))
                    .retrieve().body(JsonNode.class);
            if (response == null || !response.path("success").asBoolean(false)
                    || response.path("balance").isMissingNode()) {
                throw new MobileMoneyProviderException("Relworx did not verify the UGX wallet.");
            }
        } catch (RestClientException exception) {
            throw new MobileMoneyProviderException("Relworx could not verify the business account and API key.");
        }
    }

    @Override
    public MobileMoneyPaymentResult requestPayment(MobileMoneyPaymentRequest request) {
        if (!"UGX".equals(request.currencyCode()) || request.amount().compareTo(BigDecimal.valueOf(500)) < 0
                || request.amount().compareTo(BigDecimal.valueOf(5_000_000)) > 0) {
            throw new MobileMoneyProviderException("Relworx supports UGX payments from 500 to 5,000,000.");
        }
        String phone = ugandanPhone(request.payerPhone());
        if (phone == null || !request.externalReference().matches("[a-zA-Z0-9_-]{8,36}")) {
            throw new MobileMoneyProviderException("Relworx requires a Ugandan mobile number and a valid payment reference.");
        }
        String prefix = phone.substring(4, 6);
        if (("mtn".equals(request.provider()) && java.util.Set.of("70", "74", "75").contains(prefix))
                || ("airtel".equals(request.provider()) && java.util.Set.of("76", "77", "78").contains(prefix))) {
            throw new MobileMoneyProviderException("The payer's phone number does not match the selected network.");
        }
        Map<String, String> settings = settings(request.tenantId());
        if (!flag(settings, ENABLED) || !flag(settings, API_VERIFIED) || !flag(settings, WEBHOOK_VERIFIED)) {
            throw new MobileMoneyProviderException("Relworx collections are disabled for this SACCO.");
        }
        try {
            JsonNode response = client.post().uri("/mobile-money/request-payment")
                    .headers(headers -> headers.setBearerAuth(settings.get(API_KEY)))
                    .body(Map.of("account_no", settings.get(ACCOUNT), "reference", request.externalReference(),
                            "msisdn", phone, "amount", request.amount(), "currency", request.currencyCode()))
                    .retrieve().body(JsonNode.class);
            if (response == null || !response.path("success").asBoolean(false)
                    || response.path("internal_reference").asText("").isBlank()) {
                throw new MobileMoneyProviderException("Relworx did not accept the payment request.");
            }
            return new MobileMoneyPaymentResult("payment_request_" + UUID.randomUUID(), request.tenantId(),
                    request.memberId(), request.purpose(), request.amount(), request.currencyCode(), ID,
                    request.externalReference(), response.path("internal_reference").asText(),
                    "pending_provider_callback", "Waiting for payment confirmation.",
                    "Approve the payment prompt on the payer’s phone.", true, Instant.now());
        } catch (RestClientException exception) {
            throw new MobileMoneyProviderException("Relworx payment initiation could not be confirmed.");
        }
    }

    @Override
    public MobileMoneyProviderStatusResult queryPaymentStatus(MobileMoneyPaymentRequestEntity request) {
        Map<String, String> settings = settings(request.getTenantId());
        try {
            JsonNode response = lookup(settings, request.getProviderReference());
            if (response == null || !response.path("success").asBoolean(false)) {
                throw new MobileMoneyProviderException("Relworx could not confirm the request status.");
            }
            String status = response.path("request_status").asText(response.path("status").asText())
                    .toLowerCase(Locale.ROOT);
            if ("success".equals(status) && !matchesPayment(response, request)) {
                throw new MobileMoneyProviderException("Relworx confirmation does not match the stored payment.");
            }
            String state = switch (status) {
                case "success" -> "paid_pending_callback";
                case "failed" -> "failed";
                default -> "pending_provider_callback";
            };
            return new MobileMoneyProviderStatusResult(state, "Relworx status: " + state,
                    request.getProviderReference(), status, true, Instant.now());
        } catch (RestClientException | NumberFormatException exception) {
            throw new MobileMoneyProviderException("Relworx could not confirm the request status.");
        }
    }

    boolean webhookMatchesAccount(Map<String, String> settings, String customerReference, String internalReference) {
        try {
            JsonNode response = lookup(settings, internalReference);
            return response != null && response.path("success").asBoolean(false)
                    && customerReference.equals(response.path("customer_reference").asText())
                    && internalReference.equals(response.path("internal_reference").asText())
                    && "UGX".equals(response.path("currency").asText());
        } catch (RestClientException error) {
            return false;
        }
    }

    private JsonNode lookup(Map<String, String> settings, String reference) {
        return client.get()
                .uri("/mobile-money/check-request-status?internal_reference={reference}&account_no={account}",
                        reference, settings.get(ACCOUNT))
                .headers(headers -> headers.setBearerAuth(settings.get(API_KEY)))
                .retrieve().body(JsonNode.class);
    }

    static boolean matchesPayment(JsonNode response, MobileMoneyPaymentRequestEntity request) {
        String phone = ugandanPhone(response.path("msisdn").asText());
        return request.getExternalReference().equals(response.path("customer_reference").asText())
                && request.getProviderReference().equals(response.path("internal_reference").asText())
                && request.getCurrencyCode().equals(response.path("currency").asText())
                && phone != null && phone.equals(ugandanPhone(request.getPayerPhone()))
                && request.getAmount().compareTo(new BigDecimal(response.path("amount").asText())) == 0;
    }

    static String ugandanPhone(String phone) {
        if (phone == null) return null;
        String digits = phone.replaceAll("[\\s()-]", "");
        if (digits.matches("07[0-9]{8}")) return "+256" + digits.substring(1);
        if (digits.matches("2567[0-9]{8}")) return "+" + digits;
        return digits.matches("\\+2567[0-9]{8}") ? digits : null;
    }
}
