package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
class AnnualDepositPolicyController {
    private final AuthService auth;
    private final AuditService audit;
    private final AnnualDepositPolicyService policies;

    @GetMapping("/api/v1/financial-transactions/annual-deposit-policy/{year}")
    @Transactional(readOnly = true)
    ResponseEntity<?> read(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable int year) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user()) && !auth.isTreasurer(session.user())) return auth.permissionRequired("Treasurer or Chairperson");
        return ResponseEntity.ok(ApiResponse.of(policies.view(session.user().getTenantId(), year)));
    }

    @PutMapping("/api/v1/financial-transactions/annual-deposit-policy/{year}")
    @Transactional
    ResponseEntity<?> save(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable int year, @RequestBody @Valid AnnualDepositPolicyService.Policy body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user())) return auth.permissionRequired("Chairperson");
        if (year < SharePurchaseService.today().getYear() || year > 9998) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the current year or a future year.");
        }
        String tenantId = session.user().getTenantId();
        policies.save(tenantId, year, body);
        audit.record(tenantId, session.user(), "Saved annual deposit allocation for " + year,
                "annual_deposit_policy", Integer.toString(year), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(policies.view(tenantId, year)));
    }
}
