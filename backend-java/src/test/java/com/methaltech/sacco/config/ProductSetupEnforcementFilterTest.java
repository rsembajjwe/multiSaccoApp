package com.methaltech.sacco.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

class ProductSetupEnforcementFilterTest {
    private final AuthService auth = mock(AuthService.class);
    private final FinancialProductSetupService setup = mock(FinancialProductSetupService.class);
    private final ProductSetupEnforcementFilter filter = new ProductSetupEnforcementFilter(auth, setup, new ObjectMapper());

    @Test
    void blocksPostingUntilSetupIsConfirmed() throws Exception {
        var user = mock(User.class);
        when(user.getTenantId()).thenReturn("tenant_one");
        when(auth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, user));
        var request = new MockHttpServletRequest("POST", "/api/v1/financial-transactions");
        request.addHeader("Authorization", "Bearer staff");
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(409, response.getStatus());
        assertTrue(response.getContentAsString().contains("FINANCIAL_PRODUCT_SETUP_REQUIRED"));
        verifyNoInteractions(chain);

        when(setup.isConfirmed("tenant_one")).thenReturn(true);
        var allowedResponse = new MockHttpServletResponse();
        filter.doFilter(request, allowedResponse, chain);
        verify(chain).doFilter(request, allowedResponse);
    }

    @Test
    void allowsSetupPolicyWritesBeforeConfirmation() {
        assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("PUT", "/api/v1/financial-transactions/withdrawals/fees")));
        assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("PUT", "/api/v1/loans/default-charge")));
        assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("PATCH", "/api/v1/tenants/tenant_one/profile")));
    }
}
