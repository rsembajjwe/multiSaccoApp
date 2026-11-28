package com.methaltech.sacco.subscription;

import com.methaltech.sacco.config.ProviderCredentialService;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProprietorWalletSettingsService {

    static final String PROVIDER = "pesapal_v3";
    static final String SANDBOX_BASE_URL = "https://cybqa.pesapal.com/pesapalv3";
    static final String LIVE_BASE_URL = "https://pay.pesapal.com/v3";

    private final ProviderCredentialService credentialService;

    public ProprietorWalletSettingsService(ProviderCredentialService credentialService) {
        this.credentialService = credentialService;
    }

    public Settings settings() {
        String environment = value("environment", "sandbox");
        String merchantName = value("merchant_name", "");
        String ipnId = value("ipn_id", "");
        String ipnUrl = value("ipn_url", "");
        String callbackUrl = value("callback_url", "");
        String merchantKycStatus = normalizeKycStatus(value("merchant_kyc_status", "not_submitted"));
        String merchantKycReference = value("merchant_kyc_reference", "");
        String merchantKycNote = value("merchant_kyc_note", "");
        String merchantKycReviewedAt = value("merchant_kyc_reviewed_at", "");
        boolean merchantKycApproved = "approved".equals(merchantKycStatus) && !merchantKycReference.isBlank();
        boolean consumerKeyConfigured = configured("consumer_key");
        boolean consumerSecretConfigured = configured("consumer_secret");
        boolean enabled = Boolean.parseBoolean(value("enabled", "false"));
        List<String> missingSettings = missingSettings(
                merchantName,
                consumerKeyConfigured,
                consumerSecretConfigured,
                ipnId,
                ipnUrl,
                callbackUrl,
                environment,
                merchantKycApproved);
        return new Settings(
                "pesapal",
                "PESAPAL_ONLY",
                environment,
                baseUrl(environment),
                "UGX",
                merchantName,
                consumerKeyConfigured,
                consumerSecretConfigured,
                ipnId,
                ipnUrl,
                callbackUrl,
                merchantKycStatus,
                merchantKycReference,
                merchantKycNote,
                merchantKycReviewedAt,
                merchantKycApproved,
                enabled,
                missingSettings.isEmpty(),
                missingSettings);
    }

    GatewayConfiguration gatewayConfiguration() {
        Settings settings = settings();
        if (!settings.enabled() || !settings.ready()) {
            throw new IllegalStateException("Pesapal proprietor collections are not enabled and ready.");
        }
        return new GatewayConfiguration(
                settings.baseUrl(),
                value("consumer_key", ""),
                value("consumer_secret", ""),
                settings.ipnId(),
                settings.callbackUrl(),
                settings.merchantName(),
                settings.currency());
    }

    @Transactional
    public Settings update(UpdateRequest request, String userId) {
        if (request == null) {
            throw new IllegalArgumentException("Wallet settings are required.");
        }
        String environment = normalizeEnvironment(request.environment(), value("environment", "sandbox"));
        String currentMerchantName = value("merchant_name", "");
        String merchantName = candidate(request.merchantName(), currentMerchantName);
        String consumerKey = candidate(request.consumerKey(), value("consumer_key", ""));
        String consumerSecret = candidate(request.consumerSecret(), value("consumer_secret", ""));
        String ipnId = candidate(request.ipnId(), value("ipn_id", ""));
        String ipnUrl = candidate(request.ipnUrl(), value("ipn_url", ""));
        String callbackUrl = candidate(request.callbackUrl(), value("callback_url", ""));
        boolean enabled = request.enabled() != null
                ? request.enabled()
                : Boolean.parseBoolean(value("enabled", "false"));
        boolean merchantIdentityChanged = !merchantName.equals(currentMerchantName);
        boolean merchantKycApproved = !merchantIdentityChanged
                && "approved".equals(normalizeKycStatus(value("merchant_kyc_status", "not_submitted")))
                && configured("merchant_kyc_reference");

        validateUrl("IPN URL", ipnUrl, environment);
        validateUrl("Callback URL", callbackUrl, environment);
        if (!ipnId.isBlank()) {
            try {
                UUID.fromString(ipnId);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Pesapal IPN ID must be a valid UUID.");
            }
        }
        List<String> missing = missingSettings(
                merchantName,
                !consumerKey.isBlank(),
                !consumerSecret.isBlank(),
                ipnId,
                ipnUrl,
                callbackUrl,
                environment,
                merchantKycApproved);
        if (enabled && !missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "Complete all Pesapal settings before enabling proprietor collections: " + String.join(", ", missing) + ".");
        }

        save("environment", environment, false, userId);
        save("merchant_name", merchantName, false, userId);
        saveIfProvided("consumer_key", request.consumerKey(), true, userId);
        saveIfProvided("consumer_secret", request.consumerSecret(), true, userId);
        save("ipn_id", ipnId, false, userId);
        save("ipn_url", ipnUrl, false, userId);
        save("callback_url", callbackUrl, false, userId);
        if (merchantIdentityChanged) {
            resetMerchantKyc(userId);
        }
        save("enabled", String.valueOf(enabled), false, userId);
        return settings();
    }

    @Transactional
    public Settings updateMerchantKyc(KycUpdateRequest request, String userId) {
        if (request == null) {
            throw new IllegalArgumentException("Merchant KYC decision is required.");
        }
        String status = normalizeKycStatus(request.status());
        String reference = candidate(request.reference(), "");
        String note = candidate(request.note(), "");
        if (reference.length() > 200) {
            throw new IllegalArgumentException("Pesapal approval reference must not exceed 200 characters.");
        }
        if (note.length() > 1000) {
            throw new IllegalArgumentException("Merchant KYC review note must not exceed 1000 characters.");
        }
        if ("approved".equals(status) && reference.isBlank()) {
            throw new IllegalArgumentException("Pesapal approval reference is required for approved merchant KYC.");
        }
        if (value("merchant_name", "").isBlank()) {
            throw new IllegalArgumentException("Configure the Pesapal merchant name before recording merchant KYC.");
        }

        save("merchant_kyc_status", status, false, userId);
        save("merchant_kyc_reference", reference, false, userId);
        save("merchant_kyc_note", note, false, userId);
        save("merchant_kyc_reviewed_at", Instant.now().toString(), false, userId);
        save("merchant_kyc_reviewed_by", userId, false, userId);
        if (!"approved".equals(status) && "live".equals(value("environment", "sandbox"))) {
            save("enabled", "false", false, userId);
        }
        return settings();
    }

    private List<String> missingSettings(
            String merchantName,
            boolean consumerKeyConfigured,
            boolean consumerSecretConfigured,
            String ipnId,
            String ipnUrl,
            String callbackUrl,
            String environment,
            boolean merchantKycApproved) {
        List<String> missing = new ArrayList<>();
        if (merchantName.isBlank()) missing.add("merchant name");
        if (!consumerKeyConfigured) missing.add("consumer key");
        if (!consumerSecretConfigured) missing.add("consumer secret");
        if (ipnId.isBlank()) missing.add("IPN ID");
        if (ipnUrl.isBlank()) missing.add("IPN URL");
        if (callbackUrl.isBlank()) missing.add("callback URL");
        if ("live".equals(environment) && !merchantKycApproved) missing.add("Pesapal merchant KYC approval");
        return List.copyOf(missing);
    }

    private String normalizeKycStatus(String requested) {
        String status = candidate(requested, "not_submitted").toLowerCase(Locale.ROOT);
        if (!List.of("not_submitted", "pending", "approved", "rejected").contains(status)) {
            throw new IllegalArgumentException("Merchant KYC status must be not_submitted, pending, approved, or rejected.");
        }
        return status;
    }

    private void resetMerchantKyc(String userId) {
        save("merchant_kyc_status", "not_submitted", false, userId);
        save("merchant_kyc_reference", "", false, userId);
        save("merchant_kyc_note", "", false, userId);
        save("merchant_kyc_reviewed_at", "", false, userId);
        save("merchant_kyc_reviewed_by", "", false, userId);
    }

    private void validateUrl(String label, String value, String environment) {
        if (value.isBlank()) return;
        try {
            URI uri = new URI(value);
            if (uri.getHost() == null || uri.getScheme() == null) {
                throw new IllegalArgumentException(label + " must be an absolute URL.");
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if ("localhost".equals(host) || "127.0.0.1".equals(host) || "::1".equals(host)) {
                throw new IllegalArgumentException(label + " must be publicly reachable by Pesapal.");
            }
            if ("live".equals(environment) && !"https".equalsIgnoreCase(uri.getScheme())) {
                throw new IllegalArgumentException(label + " must use HTTPS in live mode.");
            }
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
                throw new IllegalArgumentException(label + " must use HTTP or HTTPS.");
            }
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException(label + " is not a valid URL.");
        }
    }

    private String normalizeEnvironment(String requested, String fallback) {
        String environment = candidate(requested, fallback).toLowerCase(Locale.ROOT);
        if (!"sandbox".equals(environment) && !"live".equals(environment)) {
            throw new IllegalArgumentException("Pesapal environment must be sandbox or live.");
        }
        return environment;
    }

    private String baseUrl(String environment) {
        return "live".equals(environment) ? LIVE_BASE_URL : SANDBOX_BASE_URL;
    }

    private boolean configured(String key) {
        return !value(key, "").isBlank();
    }

    private String value(String key, String fallback) {
        String value = credentialService.value(ProviderCredentialService.PLATFORM_SCOPE, PROVIDER, key);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String candidate(String requested, String fallback) {
        return requested == null ? fallback : requested.trim();
    }

    private void saveIfProvided(String key, String value, boolean secret, String userId) {
        if (value != null && !value.isBlank()) {
            save(key, value.trim(), secret, userId);
        }
    }

    private void save(String key, String value, boolean secret, String userId) {
        credentialService.save(ProviderCredentialService.PLATFORM_SCOPE, PROVIDER, key, value, secret, userId);
    }

    public record UpdateRequest(
            String environment,
            String merchantName,
            String consumerKey,
            String consumerSecret,
            String ipnId,
            String ipnUrl,
            String callbackUrl,
            Boolean enabled) {
    }

    public record KycUpdateRequest(String status, String reference, String note) {
    }

    public record Settings(
            String provider,
            String collectionPolicy,
            String environment,
            String baseUrl,
            String currency,
            String merchantName,
            boolean consumerKeyConfigured,
            boolean consumerSecretConfigured,
            String ipnId,
            String ipnUrl,
            String callbackUrl,
            String merchantKycStatus,
            String merchantKycReference,
            String merchantKycNote,
            String merchantKycReviewedAt,
            boolean merchantKycApproved,
            boolean enabled,
            boolean ready,
            List<String> missingSettings) {
    }

    record GatewayConfiguration(
            String baseUrl,
            String consumerKey,
            String consumerSecret,
            String ipnId,
            String callbackUrl,
            String merchantName,
            String currency) {
    }
}
