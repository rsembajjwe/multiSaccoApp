package com.methaltech.sacco.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class MemberDuesPolicyControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final SaccoSettingsService settings = mock(SaccoSettingsService.class);
    private final MemberDuesPolicyController controller = new MemberDuesPolicyController(auth, audit, settings);
    private final User official = mock(User.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @Test
    void chairpersonCanSetDistinctRatesForTheYearAndTenant() {
        when(auth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, official));
        when(auth.isChairperson(official)).thenReturn(true);
        when(official.getTenantId()).thenReturn("tenant-hoim");
        var body = new MemberDuesPolicyController.RateRequest("once", new BigDecimal("15000"), new BigDecimal("8000"));
        assertThat(controller.save("Bearer staff", 2027, body, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(settings).saveMemberDuesRate(eq("tenant-hoim"),
                eq(new SaccoSettingsService.MemberDuesRate(2027, "once", body.newMemberAmount(), body.continuingMemberAmount())));
    }

    @Test
    void secretaryCannotSetRates() {
        when(auth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, official));
        var body = new MemberDuesPolicyController.RateRequest("annual", BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(controller.save("Bearer staff", 2027, body, request).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(settings, audit);
    }
}
