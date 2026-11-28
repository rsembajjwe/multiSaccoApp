package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.MemberSubscriptionResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/platform-billing/complimentary-access")
class ComplimentaryAccessController {

    private final ComplimentaryAccessService complimentaryAccessService;
    private final AuthService authService;
    private final AuditService auditService;

    ComplimentaryAccessController(
            ComplimentaryAccessService complimentaryAccessService,
            AuthService authService,
            AuditService auditService) {
        this.complimentaryAccessService = complimentaryAccessService;
        this.authService = authService;
        this.auditService = auditService;
    }

    @PostMapping("/saccos/{subscriptionId}")
    ResponseEntity<?> grantSacco(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String subscriptionId,
            @Valid @RequestBody GrantRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user()) || !authService.hasPermission(session.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        try {
            Subscription saved = complimentaryAccessService.grantSacco(subscriptionId, body.days());
            auditService.record(
                    saved.getTenantId(), session.user(),
                    "Granted " + body.days() + " complimentary SACCO access day(s): " + body.reason().trim(),
                    "subscription_complimentary_access", saved.getId(), request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(SubscriptionResponse.from(saved)));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", exception.getMessage()));
        }
    }

    @PostMapping("/members/{memberId}")
    ResponseEntity<?> grantMember(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody GrantRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user()) || !authService.hasPermission(session.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        try {
            ComplimentaryAccessService.MemberGrant grant = complimentaryAccessService.grantMember(
                    memberId, body.days(), body.reason().trim(), session.user().getId());
            auditService.record(
                    grant.member().getTenantId(), session.user(),
                    "Granted " + body.days() + " complimentary member-app access day(s) to "
                            + grant.member().getMembershipNo() + ": " + body.reason().trim(),
                    "member_subscription_complimentary_access", grant.subscription().getId(), request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(MemberSubscriptionResponse.from(grant.subscription())));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "ACTIVE_MEMBER_NOT_FOUND", exception.getMessage()));
        }
    }

    record GrantRequest(
            @Min(value = 1, message = "Grant duration must be at least one day.")
            @Max(value = 365, message = "Grant duration cannot exceed 365 days.")
            int days,
            @NotBlank(message = "A grant reason is required.")
            @Size(max = 240, message = "The grant reason cannot exceed 240 characters.")
            String reason) {
    }
}
