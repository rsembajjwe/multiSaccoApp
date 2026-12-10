package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/member-kyc-policy")
class MemberKycPolicyController {
    private final AuthService authService;
    private final AuditService auditService;
    private final SaccoSettingsService settings;

    MemberKycPolicyController(AuthService authService, AuditService auditService, SaccoSettingsService settings) {
        this.authService = authService;
        this.auditService = auditService;
        this.settings = settings;
    }

    @GetMapping
    ResponseEntity<?> get(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        var user = session.user();
        if (authService.isPlatform(user)) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(
                    403, "SACCO_SCOPE_REQUIRED", "Select a SACCO staff account to view its member KYC policy."));
        }
        var policy = settings.memberKycPolicy(user.getTenantId());
        return ResponseEntity.ok(ApiResponse.of(new Policy(policy.kycRequired(), policy.ninRequired(),
                authService.isChairperson(user))));
    }

    @PatchMapping
    @Transactional
    ResponseEntity<?> update(@RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody UpdatePolicy body, HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        var user = session.user();
        if (!authService.isChairperson(user)) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(
                    403, "CHAIRPERSON_REQUIRED", "Only the Chairperson can change the member KYC policy."));
        }
        String tenantId = user.getTenantId();
        var policy = new SaccoSettingsService.MemberKycPolicy(body.kycRequired(), body.ninRequired());
        if (settings.updateMemberKycPolicy(tenantId, policy)) {
            auditService.record(tenantId, user,
                    "Set member KYC required=%s and NIN required=%s".formatted(policy.kycRequired(), policy.ninRequired()),
                    "member_kyc_policy", tenantId, request.getRemoteAddr());
        }
        return ResponseEntity.ok(ApiResponse.of(new Policy(policy.kycRequired(), policy.ninRequired(), true)));
    }

    record UpdatePolicy(@NotNull Boolean kycRequired, @NotNull Boolean ninRequired) {}
    record Policy(boolean kycRequired, boolean ninRequired, boolean canManage) {}
}
