package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.methaltech.sacco.config.ProviderResilience;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PesapalGatewayClientTest {

    @Test
    void submitsHostedCheckoutWithConfiguredIpnAndCallback() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PesapalGatewayClient client = client(builder);

        expectToken(server);
        server.expect(once(), requestTo("https://pesapal.test/api/Transactions/SubmitOrderRequest"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer token-123"))
                .andExpect(jsonPath("$.id").value("TPS-123"))
                .andExpect(jsonPath("$.currency").value("UGX"))
                .andExpect(jsonPath("$.amount").value(35000))
                .andExpect(jsonPath("$.callback_url").value("https://app.test/pesapal/complete"))
                .andExpect(jsonPath("$.notification_id").value("ipn-123"))
                .andExpect(jsonPath("$.billing_address.email_address").value("payer@example.com"))
                .andRespond(withSuccess("""
                        {"order_tracking_id":"track-123","merchant_reference":"TPS-123","redirect_url":"https://pay.test/checkout"}
                        """, MediaType.APPLICATION_JSON));

        var result = client.submitOrder(new PesapalGatewayClient.SubmitOrder(
                "TPS-123", BigDecimal.valueOf(35000), "UGX", "Subscription",
                "payer@example.com", "+256700000001", "UG", "Amina", "Kato"));

        assertThat(result.orderTrackingId()).isEqualTo("track-123");
        assertThat(result.redirectUrl()).isEqualTo("https://pay.test/checkout");
        server.verify();
    }

    @Test
    void readsCompletedStatusForServerSideVerification() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PesapalGatewayClient client = client(builder);

        expectToken(server);
        server.expect(once(), requestTo("https://pesapal.test/api/Transactions/GetTransactionStatus?orderTrackingId=track-123"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer token-123"))
                .andRespond(withSuccess("""
                        {"payment_status_description":"Completed","merchant_reference":"TPS-123","amount":35000,
                         "currency":"UGX","payment_method":"Mobile Money","confirmation_code":"CONF-1","description":"Paid"}
                        """, MediaType.APPLICATION_JSON));

        var result = client.transactionStatus("track-123");

        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.amount()).isEqualByComparingTo("35000");
        assertThat(result.merchantReference()).isEqualTo("TPS-123");
        assertThat(result.confirmationCode()).isEqualTo("CONF-1");
        server.verify();
    }

    private PesapalGatewayClient client(RestClient.Builder builder) {
        ProprietorWalletSettingsService settings = mock(ProprietorWalletSettingsService.class);
        when(settings.gatewayConfiguration()).thenReturn(new ProprietorWalletSettingsService.GatewayConfiguration(
                "https://pesapal.test", "key", "secret", "ipn-123",
                "https://app.test/pesapal/complete", "Tereka Online", "UGX"));
        return new PesapalGatewayClient(builder, new ProviderResilience(), settings);
    }

    private void expectToken(MockRestServiceServer server) {
        server.expect(once(), requestTo("https://pesapal.test/api/Auth/RequestToken"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.consumer_key").value("key"))
                .andExpect(jsonPath("$.consumer_secret").value("secret"))
                .andRespond(withSuccess("{\"token\":\"token-123\"}", MediaType.APPLICATION_JSON));
    }
}
