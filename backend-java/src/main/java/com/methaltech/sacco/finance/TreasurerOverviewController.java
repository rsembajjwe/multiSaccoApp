package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class TreasurerOverviewController {
    private final AuthService auth;
    private final TreasurerOverviewService overview;

    @GetMapping("/api/v1/treasurer-overview")
    ResponseEntity<?> getOverview(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.canViewSaccoFinancialSummary(session.user())) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(
                    403,
                    "OFFICIAL_FINANCE_VIEW_REQUIRED",
                    "Only the Chairperson, Secretary or Treasurer can view the SACCO financial overview."));
        }
        String tenantId = session.user().getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(
                    403, "TENANT_ACCESS_DENIED", "A SACCO account is required to view the financial overview."));
        }
        return ResponseEntity.ok(ApiResponse.of(overview.summarize(tenantId)));
    }
}
