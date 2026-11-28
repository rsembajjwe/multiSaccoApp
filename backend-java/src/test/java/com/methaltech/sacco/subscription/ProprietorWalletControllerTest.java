package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ProprietorWalletControllerTest {

    private final ProprietorWalletSettingsService settingsService = mock(ProprietorWalletSettingsService.class);
    private final AuthService authService = mock(AuthService.class);
    private final AuditService auditService = mock(AuditService.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final User platformUser = mock(User.class);
    private final User tenantUser = mock(User.class);
    private final ProprietorWalletController controller =
            new ProprietorWalletController(settingsService, authService, auditService);

    @BeforeEach
    void setUp() {
        when(authService.currentSession("Bearer platform"))
                .thenReturn(new AuthService.CurrentSession(null, platformUser));
        when(authService.currentSession("Bearer tenant"))
                .thenReturn(new AuthService.CurrentSession(null, tenantUser));
        when(authService.isPlatform(platformUser)).thenReturn(true);
        when(authService.isPlatform(tenantUser)).thenReturn(false);
        when(platformUser.getId()).thenReturn("platform-user-1");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(authService.authRequired()).thenReturn(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
        when(authService.permissionRequired(anyString()))
                .thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
    }

    @Test
    void settingsRequireAuthenticationAndPlatformScope() {
        assertThat(controller.settings(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.settings("Bearer tenant").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(settingsService, never()).settings();
    }

    @Test
    void merchantKycUpdateRequiresManagePermission() {
        var body = new ProprietorWalletSettingsService.KycUpdateRequest("pending", "CASE-1", "Under review");

        assertThat(controller.updateMerchantKyc("Bearer platform", body, request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verify(settingsService, never()).updateMerchantKyc(any(), anyString());
    }

    @Test
    void merchantKycUpdateIsAudited() {
        var body = new ProprietorWalletSettingsService.KycUpdateRequest(
                "approved", "PESAPAL-KYC-4281", "Approved in merchant portal.");
        var settings = mock(ProprietorWalletSettingsService.Settings.class);
        when(settings.merchantKycStatus()).thenReturn("approved");
        when(authService.hasPermission(platformUser, "subscriptions:manage")).thenReturn(true);
        when(settingsService.updateMerchantKyc(body, "platform-user-1")).thenReturn(settings);

        assertThat(controller.updateMerchantKyc("Bearer platform", body, request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(settingsService).updateMerchantKyc(body, "platform-user-1");
        verify(auditService).record(
                eq("tenant_platform"),
                eq(platformUser),
                eq("Recorded Pesapal merchant KYC status approved"),
                eq("proprietor_wallet_merchant_kyc"),
                eq("pesapal"),
                eq("127.0.0.1"));
    }

    @Test
    void invalidMerchantKycEvidenceReturnsStableErrorCode() {
        var body = new ProprietorWalletSettingsService.KycUpdateRequest("approved", "", "");
        when(authService.hasPermission(platformUser, "subscriptions:manage")).thenReturn(true);
        when(settingsService.updateMerchantKyc(body, "platform-user-1"))
                .thenThrow(new IllegalArgumentException("Pesapal approval reference is required."));

        ResponseEntity<?> response = controller.updateMerchantKyc("Bearer platform", body, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isInstanceOf(ApiErrorResponse.class);
        assertThat(((ApiErrorResponse) response.getBody()).error().code())
                .isEqualTo("INVALID_PROPRIETOR_WALLET_KYC");
        verify(auditService, never()).record(anyString(), any(), anyString(), anyString(), anyString(), anyString());
    }
}
