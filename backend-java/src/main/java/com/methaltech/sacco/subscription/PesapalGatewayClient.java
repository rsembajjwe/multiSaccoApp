package com.methaltech.sacco.subscription;

import com.methaltech.sacco.config.ProviderResilience;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Service
class PesapalGatewayClient {

    private static final String CIRCUIT = "pesapal_v3";

    private final RestClient.Builder restClientBuilder;
    private final ProviderResilience resilience;
    private final ProprietorWalletSettingsService settingsService;

    PesapalGatewayClient(
            RestClient.Builder restClientBuilder,
            ProviderResilience resilience,
            ProprietorWalletSettingsService settingsService) {
        this.restClientBuilder = restClientBuilder;
        this.resilience = resilience;
        this.settingsService = settingsService;
    }

    SubmitOrderResult submitOrder(SubmitOrder order) {
        var configuration = settingsService.gatewayConfiguration();
        RestClient client = restClientBuilder.baseUrl(configuration.baseUrl()).build();
        String token = token(client, configuration);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> response = resilience.protect(CIRCUIT, () -> client.post()
                    .uri("/api/Transactions/SubmitOrderRequest")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(token))
                    .body(new SubmitOrderPayload(
                            order.merchantReference(),
                            order.currency(),
                            order.amount(),
                            order.description(),
                            configuration.callbackUrl(),
                            "TOP_WINDOW",
                            configuration.ipnId(),
                            configuration.merchantName(),
                            new BillingAddress(
                                    order.email(),
                                    order.phone(),
                                    order.countryCode(),
                                    order.firstName(),
                                    order.lastName())))
                    .retrieve()
                    .body(Map.class));
            String trackingId = text(response, "order_tracking_id");
            String merchantReference = text(response, "merchant_reference");
            String redirectUrl = text(response, "redirect_url");
            if (trackingId.isBlank() || redirectUrl.isBlank() || !order.merchantReference().equals(merchantReference)) {
                throw new PesapalGatewayException("Pesapal returned an incomplete or mismatched checkout response.");
            }
            return new SubmitOrderResult(trackingId, merchantReference, redirectUrl);
        } catch (RestClientResponseException exception) {
            throw new PesapalGatewayException(
                    "Pesapal rejected the checkout request: HTTP " + exception.getStatusCode().value(), exception);
        } catch (RestClientException exception) {
            throw new PesapalGatewayException("Pesapal checkout could not be created.", exception);
        }
    }

    TransactionStatus transactionStatus(String orderTrackingId) {
        var configuration = settingsService.gatewayConfiguration();
        RestClient client = restClientBuilder.baseUrl(configuration.baseUrl()).build();
        String token = token(client, configuration);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> response = resilience.protectIdempotent(CIRCUIT, () -> client.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/Transactions/GetTransactionStatus")
                            .queryParam("orderTrackingId", orderTrackingId)
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(Map.class));
            String status = text(response, "payment_status_description").toUpperCase(Locale.ROOT);
            if (!java.util.Set.of("COMPLETED", "PENDING", "FAILED", "INVALID", "REVERSED").contains(status)) {
                throw new PesapalGatewayException("Pesapal returned an unsupported transaction status.");
            }
            BigDecimal amount = decimal(response, "amount");
            return new TransactionStatus(
                    status,
                    text(response, "merchant_reference"),
                    amount,
                    text(response, "currency").toUpperCase(Locale.ROOT),
                    text(response, "payment_method"),
                    text(response, "confirmation_code"),
                    text(response, "description"));
        } catch (RestClientResponseException exception) {
            throw new PesapalGatewayException(
                    "Pesapal transaction status failed: HTTP " + exception.getStatusCode().value(), exception);
        } catch (RestClientException | NumberFormatException exception) {
            throw new PesapalGatewayException("Pesapal transaction status could not be verified.", exception);
        }
    }

    private String token(RestClient client, ProprietorWalletSettingsService.GatewayConfiguration configuration) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> response = resilience.protectIdempotent(CIRCUIT, () -> client.post()
                    .uri("/api/Auth/RequestToken")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "consumer_key", configuration.consumerKey(),
                            "consumer_secret", configuration.consumerSecret()))
                    .retrieve()
                    .body(Map.class));
            String token = text(response, "token");
            if (token.isBlank()) throw new PesapalGatewayException("Pesapal did not return an access token.");
            return token;
        } catch (RestClientResponseException exception) {
            throw new PesapalGatewayException(
                    "Pesapal authentication failed: HTTP " + exception.getStatusCode().value(), exception);
        } catch (RestClientException exception) {
            throw new PesapalGatewayException("Pesapal authentication could not be completed.", exception);
        }
    }

    private String text(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        return value == null ? "" : value.toString().trim();
    }

    private BigDecimal decimal(Map<String, Object> body, String key) {
        String value = text(body, key);
        return value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value);
    }

    record SubmitOrder(
            String merchantReference,
            BigDecimal amount,
            String currency,
            String description,
            String email,
            String phone,
            String countryCode,
            String firstName,
            String lastName) {
    }

    record SubmitOrderResult(String orderTrackingId, String merchantReference, String redirectUrl) {
    }

    record TransactionStatus(
            String status,
            String merchantReference,
            BigDecimal amount,
            String currency,
            String paymentMethod,
            String confirmationCode,
            String description) {
    }

    private record SubmitOrderPayload(
            String id,
            String currency,
            BigDecimal amount,
            String description,
            String callback_url,
            String redirect_mode,
            String notification_id,
            String branch,
            BillingAddress billing_address) {
    }

    private record BillingAddress(
            String email_address,
            String phone_number,
            String country_code,
            String first_name,
            String last_name) {
    }
}
