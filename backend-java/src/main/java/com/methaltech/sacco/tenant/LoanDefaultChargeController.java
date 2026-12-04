package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.money.Money;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/loans/default-charge")
class LoanDefaultChargeController {
    private final AuthService auth;
    private final AuditService audit;
    private final SaccoSettingsService settings;

    LoanDefaultChargeController(AuthService auth, AuditService audit, SaccoSettingsService settings) {
        this.auth = auth;
        this.audit = audit;
        this.settings = settings;
    }

    @GetMapping
    ResponseEntity<?> get(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user()) && !auth.isTreasurer(session.user())) {
            return auth.permissionRequired("loans:create");
        }
        return ResponseEntity.ok(ApiResponse.of(new Charge(settings.loanDefaultCharge(session.user().getTenantId()))));
    }

    @PutMapping
    @Transactional
    ResponseEntity<?> update(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody Charge body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user())) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(
                    403, "CHAIRPERSON_REQUIRED", "Only the Chairperson can set the default loan charge."));
        }
        BigDecimal amount = body.amount();
        if (amount == null || amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2
                || amount.compareTo(new BigDecimal("10000000000000000")) >= 0) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_CHARGE_FEE", "Enter a nonnegative charge with at most two decimal places."));
        }
        String tenantId = session.user().getTenantId();
        BigDecimal charge = Money.normalize(amount);
        settings.updateLoanDefaultCharge(tenantId, charge);
        audit.record(tenantId, session.user(), "Set default loan charge to " + charge.toPlainString(),
                "loan_credit_policy", tenantId, request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(new Charge(charge)));
    }

    record Charge(BigDecimal amount) {}
}
