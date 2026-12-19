package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class LoanDefaultChargeControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final SaccoSettingsService settings = mock(SaccoSettingsService.class);
    private final User user = mock(User.class);
    private final LoanDefaultChargeController controller = new LoanDefaultChargeController(auth, audit, settings);

    @BeforeEach
    void session() {
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getTenantId()).thenReturn("tenant");
    }

    @Test
    void treasurerCanReadButCannotSetTheCharge() {
        when(auth.isTreasurer(user)).thenReturn(true);
        when(settings.loanDefaultCharge("tenant")).thenReturn(BigDecimal.ZERO);
        assertEquals(200, controller.get("staff").getStatusCode().value());
        assertEquals(403, update("5000"));
        verify(settings).loanDefaultCharge("tenant");
        verifyNoInteractions(audit);
    }

    @Test
    void chairpersonSetsAnAuditedChargeForTheirSacco() {
        when(auth.isChairperson(user)).thenReturn(true);
        assertEquals(400, update("-1"));
        assertEquals(400, update("0.123"));
        assertEquals(200, update("5000"));
        verify(settings).updateLoanDefaultCharge("tenant", new BigDecimal("5000.00"));
        verify(audit).record("tenant", user, "Set default loan charge to 5000.00",
                "loan_credit_policy", "tenant", "127.0.0.1");
    }

    @Test
    void chairpersonCanExplicitlySaveZeroCharge() {
        when(auth.isChairperson(user)).thenReturn(true);
        assertEquals(200, update("0"));
        verify(settings).updateLoanDefaultCharge("tenant", new BigDecimal("0.00"));
    }

    private int update(String amount) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        return controller.update("staff", new LoanDefaultChargeController.Charge(new BigDecimal(amount)), request)
                .getStatusCode().value();
    }
}
