package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/platform-billing/proprietor-wallet/settings")
class ProprietorWalletController {

    private final ProprietorWalletSettingsService walletSettingsService;
    private final AuthService authService;
    private final AuditService auditService;

    ProprietorWalletController(
            ProprietorWalletSettingsService walletSettingsService,
            AuthService authService,
            AuditService auditService) {
        this.walletSettingsService = walletSettingsService;
        this.authService = authService;
        this.auditService = auditService;
    }

    @GetMapping
    ResponseEntity<?> settings(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user())) return platformOnly();
        if (!authService.hasPermission(session.user(), "subscriptions:view")) {
            return authService.permissionRequired("subscriptions:view");
        }
        return ResponseEntity.ok(ApiResponse.of(walletSettingsService.settings()));
    }

    @PutMapping
    ResponseEntity<?> update(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody ProprietorWalletSettingsService.UpdateRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user())) return platformOnly();
        if (!authService.hasPermission(session.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        try {
            var settings = walletSettingsService.update(body, session.user().getId());
            auditService.record(
                    "tenant_platform",
                    session.user(),
                    "Updated Pesapal proprietor wallet settings (enabled=" + settings.enabled() + ", environment="
                            + settings.environment() + ")",
                    "proprietor_wallet_settings",
                    "pesapal",
                    request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(settings));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400,
                    "INVALID_PROPRIETOR_WALLET_SETTINGS",
                    exception.getMessage()));
        }
    }

    @PatchMapping("/merchant-kyc")
    ResponseEntity<?> updateMerchantKyc(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody ProprietorWalletSettingsService.KycUpdateRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user())) return platformOnly();
        if (!authService.hasPermission(session.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        try {
            var settings = walletSettingsService.updateMerchantKyc(body, session.user().getId());
            auditService.record(
                    "tenant_platform",
                    session.user(),
                    "Recorded Pesapal merchant KYC status " + settings.merchantKycStatus(),
                    "proprietor_wallet_merchant_kyc",
                    "pesapal",
                    request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(settings));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400,
                    "INVALID_PROPRIETOR_WALLET_KYC",
                    exception.getMessage()));
        }
    }

    private ResponseEntity<ApiErrorResponse> platformOnly() {
        return ResponseEntity.status(403).body(ApiErrorResponse.of(
                403,
                "PLATFORM_ONLY",
                "Only platform administrators can manage the proprietor wallet."));
    }
}
