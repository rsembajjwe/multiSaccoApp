package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberAuthService;
import com.methaltech.sacco.member.MemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PesapalMemberPurchaseController {
    private final PesapalMemberPurchaseService purchases;
    private final MemberRepository members;
    private final MemberAuthService memberAuth;
    private final AuthService staffAuth;
    private final BranchRepository branches;

    PesapalMemberPurchaseController(PesapalMemberPurchaseService purchases, MemberRepository members,
            MemberAuthService memberAuth, AuthService staffAuth, BranchRepository branches) {
        this.purchases = purchases;
        this.members = members;
        this.memberAuth = memberAuth;
        this.staffAuth = staffAuth;
        this.branches = branches;
    }

    @PostMapping("/api/v1/member-auth/pesapal-checkouts")
    ResponseEntity<?> memberCheckout(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody PesapalMemberPurchaseService.PurchaseRequest body) {
        var session = memberAuth.currentSession(authorization);
        if (session == null) return memberAuth.authRequired();
        if (!"member_subscription".equalsIgnoreCase(body.purchaseType())
                && !"member_sms".equalsIgnoreCase(body.purchaseType())) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "PESAPAL_PURCHASE_INVALID", "Members may purchase member subscriptions or personal SMS credits."));
        }
        Member purchaser = session.member();
        Member beneficiary = beneficiary(purchaser.getTenantId(), body.beneficiaryMembershipNo(), purchaser);
        if (beneficiary == null) return beneficiaryNotFound();
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(purchases.create(
                    beneficiary, purchaser.getTenantId(), body, key, "member", purchaser.getId(),
                    purchaser.getFullName(), purchaser.getEmail(), purchaser.getPhone())));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "PESAPAL_PURCHASE_INVALID", exception.getMessage()));
        } catch (IllegalStateException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "PESAPAL_PURCHASE_UNAVAILABLE", exception.getMessage()));
        } catch (PesapalGatewayException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ApiErrorResponse.of(502, "PESAPAL_UNAVAILABLE", exception.getMessage()));
        }
    }

    @PostMapping("/api/v1/members/pesapal-checkouts")
    ResponseEntity<?> staffCheckout(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody PesapalMemberPurchaseService.PurchaseRequest body) {
        var session = staffAuth.currentSession(authorization);
        if (session == null) return staffAuth.authRequired();
        String purchaseType = body.purchaseType() == null ? "" : body.purchaseType().trim();
        boolean saccoSms = "sacco_sms".equalsIgnoreCase(purchaseType);
        boolean memberSms = "member_sms".equalsIgnoreCase(purchaseType);
        boolean platform = staffAuth.isPlatform(session.user());
        if ((platform || (!saccoSms && !memberSms)) && !staffAuth.hasPermission(session.user(), "subscriptions:manage")) {
            return staffAuth.permissionRequired("subscriptions:manage");
        }
        String ownTenant = session.user().getTenantId();
        String selectedTenant = body.tenantId() == null ? "" : body.tenantId().trim();
        if (!platform && (saccoSms || memberSms) && !selectedTenant.isEmpty() && !selectedTenant.equals(ownTenant)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "TENANT_ACCESS_DENIED", "Staff can purchase SMS credits only for their own SACCO."));
        }
        String tenantId = platform && !selectedTenant.isEmpty() ? selectedTenant : ownTenant;
        Member beneficiary = saccoSms ? null : staffBeneficiary(tenantId, body);
        if (!saccoSms && beneficiary == null) return beneficiaryNotFound();
        if (memberSms && !platform && !staffAuth.hasPermission(session.user(), "tenants:manage")) {
            var managedBranches = branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, session.user().getId());
            if (!managedBranches.isEmpty() && managedBranches.stream()
                    .noneMatch(branch -> branch.getId().equals(beneficiary.getBranchId()))) {
                return beneficiaryNotFound();
            }
        }
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(purchases.create(
                    beneficiary, tenantId, body, key, "staff", session.user().getId(),
                    session.user().getFullName(), session.user().getEmail(), session.user().getPhone())));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "PESAPAL_PURCHASE_INVALID", exception.getMessage()));
        } catch (IllegalStateException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "PESAPAL_PURCHASE_UNAVAILABLE", exception.getMessage()));
        } catch (PesapalGatewayException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ApiErrorResponse.of(502, "PESAPAL_UNAVAILABLE", exception.getMessage()));
        }
    }

    @GetMapping("/api/v1/pesapal-member-orders/{orderId}")
    ResponseEntity<?> order(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String orderId) {
        var staff = staffAuth.currentSession(authorization);
        try {
            if (staff != null) {
                return ResponseEntity.ok(ApiResponse.of(purchases.refresh(orderId, staff.user().getTenantId(),
                        staff.user().getId(), staffAuth.isPlatform(staff.user()))));
            }
            var member = memberAuth.currentSession(authorization);
            if (member == null) return memberAuth.authRequired();
            return ResponseEntity.ok(ApiResponse.of(purchases.refresh(orderId, member.member().getTenantId(),
                    member.member().getId(), false)));
        } catch (SecurityException exception) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", exception.getMessage()));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiErrorResponse.of(404, "PESAPAL_ORDER_NOT_FOUND", exception.getMessage()));
        }
    }

    private Member beneficiary(String tenantId, String membershipNo, Member fallback) {
        if (membershipNo == null || membershipNo.isBlank()) return fallback;
        return members.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, membershipNo.trim())
                .filter(member -> "active".equals(member.getStatus()))
                .orElse(null);
    }

    private Member staffBeneficiary(String tenantId, PesapalMemberPurchaseService.PurchaseRequest body) {
        if (body.beneficiaryMemberId() != null && !body.beneficiaryMemberId().isBlank()) {
            return members.findById(body.beneficiaryMemberId().trim())
                    .filter(member -> tenantId.equals(member.getTenantId()) && "active".equals(member.getStatus()))
                    .orElse(null);
        }
        return beneficiary(tenantId, body.beneficiaryMembershipNo(), null);
    }

    private ResponseEntity<?> beneficiaryNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(404, "BENEFICIARY_NOT_FOUND", "No active member with that membership number exists in this SACCO."));
    }
}
