package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuthService;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class DepositReportController {

    private final DepositReportService reportService;
    private final AuthService authService;
    private final BranchRepository branchRepository;

    @GetMapping("/reports/fund-deposits")
    ResponseEntity<?> fundDeposits(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "from", required = false) LocalDate from,
            @RequestParam(name = "to", required = false) LocalDate to) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "reports:view")) {
            return authService.permissionRequired("reports:view");
        }
        if (authService.isPlatform(session.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "SACCO_REPORT_REQUIRED", "Use the platform SACCO-funds report for cross-SACCO reporting."));
        }
        String tenantId = session.user().getTenantId();
        List<String> branches = authService.hasPermission(session.user(), "tenants:manage")
                ? List.of()
                : branchRepository.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, session.user().getId())
                        .stream().map(Branch::getId).toList();
        try {
            return ResponseEntity.ok(ApiResponse.of(reportService.fundDeposits(tenantId, branches, from, to)));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_REPORT_PERIOD", exception.getMessage()));
        }
    }

    @GetMapping("/platform-reports/sacco-fund-deposits")
    ResponseEntity<?> platformFundDeposits(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "from", required = false) LocalDate from,
            @RequestParam(name = "to", required = false) LocalDate to) {
        ResponseEntity<?> guard = platformReportGuard(authorization);
        if (guard != null) return guard;
        try {
            return ResponseEntity.ok(ApiResponse.of(reportService.platformFundDeposits(from, to)));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_REPORT_PERIOD", exception.getMessage()));
        }
    }

    @GetMapping("/platform-reports/revenue-deposits")
    ResponseEntity<?> platformRevenue(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "from", required = false) LocalDate from,
            @RequestParam(name = "to", required = false) LocalDate to) {
        ResponseEntity<?> guard = platformReportGuard(authorization);
        if (guard != null) return guard;
        try {
            return ResponseEntity.ok(ApiResponse.of(reportService.platformRevenue(from, to)));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_REPORT_PERIOD", exception.getMessage()));
        }
    }

    private ResponseEntity<?> platformReportGuard(String authorization) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "PLATFORM_ONLY", "Only proprietor accounts can view platform revenue."));
        }
        if (!authService.hasPermission(session.user(), "reports:view")
                && !authService.hasPermission(session.user(), "subscriptions:view")) {
            return authService.permissionRequired("reports:view");
        }
        return null;
    }
}
