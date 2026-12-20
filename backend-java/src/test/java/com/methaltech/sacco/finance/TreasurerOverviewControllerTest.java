package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TreasurerOverviewControllerTest {

    @Test
    void usesOnlyTheAuthenticatedOfficialsTenant() {
        assertOfficialCanViewOverview();
    }

    @Test
    void rejectsStaffWhoAreNotOneOfTheThreeFinancialOfficials() {
        AuthService auth = mock(AuthService.class);
        TreasurerOverviewService service = mock(TreasurerOverviewService.class);
        User user = mock(User.class);
        when(auth.currentSession("Bearer token"))
                .thenReturn(new AuthService.CurrentSession(null, user));

        var response = new TreasurerOverviewController(auth, service).getOverview("Bearer token");

        assertEquals(403, response.getStatusCode().value());
        verifyNoInteractions(service);
    }

    private void assertOfficialCanViewOverview() {
        AuthService auth = mock(AuthService.class);
        TreasurerOverviewService service = mock(TreasurerOverviewService.class);
        User user = mock(User.class);
        AuthService.CurrentSession session = new AuthService.CurrentSession(null, user);
        TreasurerOverviewResponse summary = new TreasurerOverviewResponse(
                BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO,
                4, 2, 2, 0, BigDecimal.ZERO, new BigDecimal("20000"));
        when(auth.currentSession("Bearer token")).thenReturn(session);
        when(auth.canViewSaccoFinancialSummary(user)).thenReturn(true);
        when(user.getTenantId()).thenReturn("tenant-a");
        when(service.summarize("tenant-a")).thenReturn(summary);

        var response = new TreasurerOverviewController(auth, service).getOverview("Bearer token");

        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        verify(service).summarize("tenant-a");
    }
}
