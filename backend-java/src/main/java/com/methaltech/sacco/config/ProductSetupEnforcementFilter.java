package com.methaltech.sacco.config;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 45)
class ProductSetupEnforcementFilter extends OncePerRequestFilter {

    private static final Set<String> MUTATING = Set.of("POST", "PUT", "PATCH", "DELETE");
    private final AuthService authService;
    private final FinancialProductSetupService setupService;
    private final ObjectMapper objectMapper;

    ProductSetupEnforcementFilter(
            AuthService authService,
            FinancialProductSetupService setupService,
            ObjectMapper objectMapper) {
        this.authService = authService;
        this.setupService = setupService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !MUTATING.contains(request.getMethod()) || !isPostingPath(request.getRequestURI());
    }

    private boolean isPostingPath(String path) {
        if (path == null) return false;
        if (path.equals("/api/v1/financial-transactions/withdrawals/fees")
                || path.equals("/api/v1/loans/default-charge")) return false;
        return path.startsWith("/api/v1/financial-transactions")
                || path.startsWith("/api/v1/savings-transfers")
                || path.startsWith("/api/v1/expenses")
                || path.startsWith("/api/v1/loans")
                || path.startsWith("/api/v1/welfare")
                || path.startsWith("/api/v1/accounting");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        AuthService.CurrentSession session = authService.currentSession(request.getHeader("Authorization"));
        if (session != null
                && !authService.isPlatform(session.user())
                && !setupService.isConfirmed(session.user().getTenantId())) {
            response.setStatus(409);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(ApiErrorResponse.of(
                    409,
                    "FINANCIAL_PRODUCT_SETUP_REQUIRED",
                    "The Chairperson must complete SACCO setup in the Staff Portal before financial posting.")));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
