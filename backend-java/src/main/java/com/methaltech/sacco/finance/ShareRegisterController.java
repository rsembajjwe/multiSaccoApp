package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.MemberAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class ShareRegisterController {
    private final AuthService auth;
    private final MemberAuthService members;
    private final SharePurchaseService shares;
    private final PrepaidSharePostingJob prepaidSharePosting;
    private final AuditService audit;

    @GetMapping("/api/v1/financial-transactions/share-price")
    ResponseEntity<?> price(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user()) && !auth.hasPermission(session.user(), "transactions:create")) {
            return auth.permissionRequired("transactions:create");
        }
        return ResponseEntity.ok(ApiResponse.of(new Price(shares.price(session.user().getTenantId()))));
    }

    @PutMapping("/api/v1/financial-transactions/share-price")
    @Transactional
    ResponseEntity<?> setPrice(@RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody Price body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isChairperson(session.user())) return auth.permissionRequired("Chairperson");
        String tenantId = session.user().getTenantId();
        shares.setPrice(tenantId, body.unitPrice());
        audit.record(tenantId, session.user(), "Set single share price to " + body.unitPrice().toPlainString(),
                "share_settings", tenantId, request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(body));
    }

    @GetMapping("/api/v1/member-auth/share-register")
    ResponseEntity<?> register(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String product) {
        var session = members.currentSession(authorization);
        if (session == null) return members.authRequired();
        prepaidSharePosting.catchUpMember(session.member().getTenantId(), session.member().getId());
        return ResponseEntity.ok(ApiResponse.of(shares.register(session.member(), SharePurchaseService.registerPeriod(month), product)));
    }

    record Price(@NotNull @DecimalMin("0.01") @Digits(integer = 16, fraction = 2) BigDecimal unitPrice) {}
}
