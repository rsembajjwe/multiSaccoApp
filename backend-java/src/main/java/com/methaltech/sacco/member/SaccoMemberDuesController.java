package com.methaltech.sacco.member;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class SaccoMemberDuesController {
    private final AuthService staffAuth;
    private final MemberAuthService memberAuth;
    private final MemberRepository members;
    private final BranchRepository branches;
    private final SaccoMemberDuesService dues;
    private final AuditService audit;

    @GetMapping("/api/v1/member-auth/sacco-dues")
    ResponseEntity<?> ownDues(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = memberAuth.currentSession(authorization);
        if (session == null) return memberAuth.authRequired();
        return ResponseEntity.ok(ApiResponse.of(dues.list(session.member())));
    }

    @GetMapping("/api/v1/members/{memberId}/sacco-dues")
    ResponseEntity<?> memberDuesHistory(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        var session = staffAuth.currentSession(authorization);
        if (session == null) return staffAuth.authRequired();
        if (!canManageDues(session.user())) return secretaryRequired();
        Member member = findScopedMember(session.user(), memberId);
        return member == null ? memberNotFound() : ResponseEntity.ok(ApiResponse.of(dues.list(member)));
    }

    @GetMapping("/api/v1/member-dues-overview")
    ResponseEntity<?> overview(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam int year) {
        var session = staffAuth.currentSession(authorization);
        if (session == null) return staffAuth.authRequired();
        User user = session.user();
        if (!canManageDues(user)) return secretaryRequired();
        if (year < 2000 || year > 9999) return ResponseEntity.badRequest().body(
                ApiErrorResponse.of(400, "INVALID_DUES_YEAR", "Enter a year between 2000 and 9999."));
        var scope = staffAuth.hasPermission(user, "tenants:manage") ? java.util.List.<String>of()
                : branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(user.getTenantId(), user.getId())
                        .stream().map(branch -> branch.getId()).toList();
        return ResponseEntity.ok(ApiResponse.of(dues.overview(user.getTenantId(), scope, year)));
    }

    @PostMapping("/api/v1/members/{memberId}/sacco-dues")
    @Transactional
    ResponseEntity<?> registerDues(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId, @Valid @RequestBody PaymentChoice body, HttpServletRequest request) {
        var session = staffAuth.currentSession(authorization);
        if (session == null) return staffAuth.authRequired();
        var user = session.user();
        if (!canManageDues(user)) return secretaryRequired();
        Member member = findScopedMember(user, memberId);
        if (member == null) return memberNotFound();
        if (!java.util.Set.of("active", "pending_approval").contains(member.getStatus())) {
            return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "MEMBER_NOT_ELIGIBLE",
                    "Dues can be recorded for new or active members."));
        }
        if ("cash".equals(body.method()) && body.cashAmount() == null) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "CASH_AMOUNT_REQUIRED", "Enter the amount of cash received."));
        }
        try {
            var record = dues.record(member, body.method(), body.cashAmount(), user, request.getRemoteAddr());
            audit.record(user.getTenantId(), user, "Recorded SACCO member dues choice: " + body.method(),
                    "sacco_member_dues", record.id(), request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(record));
        } catch (IllegalStateException error) {
            org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "DUES_UNAVAILABLE", error.getMessage()));
        }
    }

    private boolean canManageDues(User user) {
        return user.getTenantId() != null && staffAuth.isSecretary(user) && staffAuth.hasPermission(user, "members:create");
    }

    private Member findScopedMember(User user, String memberId) {
        String tenantId = user.getTenantId();
        Member member = members.findById(memberId)
                .filter(candidate -> tenantId.equals(candidate.getTenantId())).orElse(null);
        if (member == null || staffAuth.hasPermission(user, "tenants:manage")) return member;
        var scoped = branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, user.getId());
        return scoped.isEmpty() || scoped.stream().anyMatch(branch -> branch.getId().equals(member.getBranchId())) ? member : null;
    }

    private static ResponseEntity<ApiErrorResponse> secretaryRequired() {
        return ResponseEntity.status(403).body(ApiErrorResponse.of(403, "SECRETARY_REQUIRED",
                "Only the Secretary can manage member dues."));
    }

    private static ResponseEntity<ApiErrorResponse> memberNotFound() {
        return ResponseEntity.status(404).body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "The member was not found."));
    }

    record PaymentChoice(@NotNull @Pattern(regexp = "cash|mobile_money") String method,
            @Size(max = 80) String receipt, @Positive @Digits(integer = 16, fraction = 2) BigDecimal cashAmount) {}
}
