package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.config.ProviderCredentialService;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProprietorWalletSettingsServiceTest {

    private final Map<String, String> values = new HashMap<>();
    private ProviderCredentialService credentialService;
    private ProprietorWalletSettingsService service;

    @BeforeEach
    void setUp() {
        credentialService = mock(ProviderCredentialService.class);
        when(credentialService.value(anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> values.get(invocation.getArgument(2, String.class)));
        doAnswer(invocation -> {
            values.put(invocation.getArgument(2, String.class), invocation.getArgument(3, String.class));
            return null;
        }).when(credentialService).save(anyString(), anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyBoolean(), anyString());
        service = new ProprietorWalletSettingsService(credentialService);
    }

    @Test
    void reportsPesapalOnlyReadinessWithoutExposingSecrets() {
        values.put("environment", "live");
        values.put("consumer_key", "secret-key");
        values.put("consumer_secret", "secret-value");

        var settings = service.settings();

        assertThat(settings.provider()).isEqualTo("pesapal");
        assertThat(settings.collectionPolicy()).isEqualTo("PESAPAL_ONLY");
        assertThat(settings.baseUrl()).isEqualTo(ProprietorWalletSettingsService.LIVE_BASE_URL);
        assertThat(settings.consumerKeyConfigured()).isTrue();
        assertThat(settings.consumerSecretConfigured()).isTrue();
        assertThat(settings.missingSettings()).contains("merchant name", "IPN ID", "IPN URL", "callback URL");
    }

    @Test
    void refusesToEnableAnIncompleteWallet() {
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "live", "Tereka Online", null, null, null, null, null, true);

        assertThatThrownBy(() -> service.update(request, "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consumer key")
                .hasMessageContaining("IPN ID");
    }

    @Test
    void requiresHttpsUrlsInLiveMode() {
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "live",
                "Tereka Online",
                "key",
                "secret",
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "http://example.com/pesapal/ipn",
                "https://example.com/pesapal/callback",
                false);

        assertThatThrownBy(() -> service.update(request, "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("IPN URL must use HTTPS in live mode.");
    }

    @Test
    void rejectsLoopbackIpnUrlsThatPesapalCannotReach() {
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "sandbox",
                "Tereka Online",
                "key",
                "secret",
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "http://localhost:8080/pesapal/ipn",
                "https://api.example.com/pesapal/callback",
                false);

        assertThatThrownBy(() -> service.update(request, "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("IPN URL must be publicly reachable by Pesapal.");
    }

    @Test
    void savesSecretsAsEncryptedCredentialValues() {
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "sandbox",
                "Tereka Online",
                "key",
                "secret",
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "https://api.example.com/pesapal/ipn",
                "https://api.example.com/pesapal/callback",
                false);

        service.update(request, "user-1");

        verify(credentialService).save(
                ProviderCredentialService.PLATFORM_SCOPE,
                ProprietorWalletSettingsService.PROVIDER,
                "consumer_key",
                "key",
                true,
                "user-1");
        verify(credentialService).save(
                ProviderCredentialService.PLATFORM_SCOPE,
                ProprietorWalletSettingsService.PROVIDER,
                "consumer_secret",
                "secret",
                true,
                "user-1");
    }

    @Test
    void blocksLiveCollectionsUntilMerchantKycIsApproved() {
        completeConfiguration("live");
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "live", "Tereka Online", null, null,
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "https://api.example.com/pesapal/ipn",
                "https://app.example.com/pesapal/callback",
                true);

        assertThatThrownBy(() -> service.update(request, "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Pesapal merchant KYC approval");
    }

    @Test
    void allowsSandboxCollectionsWithoutLiveMerchantKyc() {
        completeConfiguration("sandbox");
        var request = new ProprietorWalletSettingsService.UpdateRequest(
                "sandbox", "Tereka Online", null, null,
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "https://api.example.com/pesapal/ipn",
                "https://app.example.com/pesapal/callback",
                true);

        assertThat(service.update(request, "user-1").enabled()).isTrue();
    }

    @Test
    void recordsApprovalEvidenceAndUnlocksLiveReadiness() {
        completeConfiguration("live");

        var settings = service.updateMerchantKyc(
                new ProprietorWalletSettingsService.KycUpdateRequest(
                        "approved", "PESAPAL-KYC-4281", "Approved in merchant portal."),
                "user-1");

        assertThat(settings.merchantKycApproved()).isTrue();
        assertThat(settings.merchantKycStatus()).isEqualTo("approved");
        assertThat(settings.merchantKycReference()).isEqualTo("PESAPAL-KYC-4281");
        assertThat(settings.merchantKycReviewedAt()).isNotBlank();
        assertThat(settings.ready()).isTrue();
    }

    @Test
    void requiresApprovalEvidenceForApprovedMerchantKyc() {
        values.put("merchant_name", "Tereka Online");

        assertThatThrownBy(() -> service.updateMerchantKyc(
                new ProprietorWalletSettingsService.KycUpdateRequest("approved", "", ""),
                "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Pesapal approval reference is required for approved merchant KYC.");
    }

    @Test
    void rejectsOversizedMerchantKycNotes() {
        values.put("merchant_name", "Tereka Online");

        assertThatThrownBy(() -> service.updateMerchantKyc(
                new ProprietorWalletSettingsService.KycUpdateRequest("pending", "CASE-1", "x".repeat(1001)),
                "user-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Merchant KYC review note must not exceed 1000 characters.");
    }

    @Test
    void merchantNameChangeInvalidatesPriorApproval() {
        completeConfiguration("live");
        values.put("merchant_kyc_status", "approved");
        values.put("merchant_kyc_reference", "PESAPAL-KYC-4281");

        var settings = service.update(new ProprietorWalletSettingsService.UpdateRequest(
                "live", "Tereka Online Uganda", null, null,
                "e32182ca-0983-4fa0-91bc-c3bb813ba750",
                "https://api.example.com/pesapal/ipn",
                "https://app.example.com/pesapal/callback",
                false), "user-1");

        assertThat(settings.merchantKycStatus()).isEqualTo("not_submitted");
        assertThat(settings.merchantKycApproved()).isFalse();
        assertThat(settings.ready()).isFalse();
    }

    private void completeConfiguration(String environment) {
        values.put("environment", environment);
        values.put("merchant_name", "Tereka Online");
        values.put("consumer_key", "key");
        values.put("consumer_secret", "secret");
        values.put("ipn_id", "e32182ca-0983-4fa0-91bc-c3bb813ba750");
        values.put("ipn_url", "https://api.example.com/pesapal/ipn");
        values.put("callback_url", "https://app.example.com/pesapal/callback");
    }
}
