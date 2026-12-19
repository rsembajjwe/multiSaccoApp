package com.methaltech.sacco.accounting;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.methaltech.sacco.config.ProviderCredentialService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class RelworxSaccoSettingsControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final ProviderCredentialService credentials = mock(ProviderCredentialService.class);
    private final RelworxMobileMoneyProvider relworx = mock(RelworxMobileMoneyProvider.class);
    private final RelworxSaccoSettingsController controller = new RelworxSaccoSettingsController(
            auth, mock(AuditService.class), tenants, credentials, relworx,
            mock(MobileMoneyPaymentRequestRepository.class));

    @Test
    void platformAdminCanViewMaskedCredentialState() {
        admin();
        Tenant tenant = mock(Tenant.class);
        when(tenant.getId()).thenReturn("tenant_hoima");
        when(tenants.findById("tenant_hoima")).thenReturn(Optional.of(tenant));
        when(relworx.settings("tenant_hoima")).thenReturn(Map.of(
                "account_no", "REL12345", "api_key", "fixture-api", "webhook_key", "fixture-webhook"));
        var response = controller.settings("platform-token", "tenant_hoima");
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().toString().contains("REL12345"));
        assertFalse(response.getBody().toString().contains("fixture-api"));
        assertFalse(response.getBody().toString().contains("fixture-webhook"));
    }

    @Test
    void requiresBothVerificationsBeforeActivatingCollections() {
        admin();
        when(tenants.lockById("tenant_hoima")).thenReturn(Optional.of(mock(Tenant.class)));
        when(relworx.settings("tenant_hoima")).thenReturn(Map.of());
        var error = assertThrows(ResponseStatusException.class, () -> controller.activate(
                "platform-token", "tenant_hoima", new RelworxSaccoSettingsController.Activation(true),
                new MockHttpServletRequest()));
        assertEquals(409, error.getStatusCode().value());
        verifyNoInteractions(credentials);
    }

    @Test
    void chairpersonCannotManageRelworxEvenForTheirOwnSacco() {
        User chairperson = mock(User.class);
        when(chairperson.getTenantId()).thenReturn("tenant_hoima");
        when(auth.currentSession("chair-token")).thenReturn(new AuthService.CurrentSession(null, chairperson));
        when(auth.permissionRequired("tenants:manage")).thenReturn(
                org.springframework.http.ResponseEntity.status(403).build());
        var request = new MockHttpServletRequest();
        var setup = new RelworxSaccoSettingsController.Setup("REL12345", "new-fixture-api", null);

        assertEquals(403, controller.settings("chair-token", "tenant_other").getStatusCode().value());
        assertEquals(403, controller.save("chair-token", "tenant_other", setup, request).getStatusCode().value());
        assertEquals(403, controller.verify("chair-token", "tenant_other").getStatusCode().value());
        assertEquals(403, controller.activate("chair-token", "tenant_hoima",
                new RelworxSaccoSettingsController.Activation(true), request).getStatusCode().value());
        assertEquals(403, controller.settings("chair-token", "tenant_hoima").getStatusCode().value());
        assertEquals(403, controller.save("chair-token", "tenant_hoima", setup, request).getStatusCode().value());
        assertEquals(403, controller.verify("chair-token", "tenant_hoima").getStatusCode().value());
        verifyNoInteractions(tenants, relworx, credentials);
    }

    private void admin() {
        ReflectionTestUtils.setField(controller, "callbackOrigin", "https://example.test");
        User admin = mock(User.class);
        when(auth.currentSession("platform-token")).thenReturn(new AuthService.CurrentSession(null, admin));
        when(auth.isPlatform(admin)).thenReturn(true);
        when(auth.hasPermission(admin, "tenants:manage")).thenReturn(true);
    }
}
