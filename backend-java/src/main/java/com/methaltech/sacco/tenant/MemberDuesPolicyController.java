package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/member-dues-policy")
@RequiredArgsConstructor
class MemberDuesPolicyController {

    private final AuthService auth;
    private final AuditService audit;
    private final SaccoSettingsService settings;

    @GetMapping
    ResponseEntity<?> rates(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        var user = session.user();
        if (!auth.isChairperson(user) && !auth.isSecretary(user)) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(403, "SACCO_OFFICIAL_REQUIRED",
                    "The Chairperson and Secretary can view member dues rates."));
        }
        return ResponseEntity.ok(ApiResponse.of(settings.memberDuesRates(user.getTenantId())));
    }

    @PutMapping("/{year}")
    @Transactional
    ResponseEntity<?> save(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable int year, @Valid @RequestBody RateRequest body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        var user = session.user();
        if (!auth.isChairperson(user)) {
            return ResponseEntity.status(403).body(ApiErrorResponse.of(403, "CHAIRPERSON_REQUIRED",
                    "Only the Chairperson can set member dues rates."));
        }
        if (year < 2000 || year > 9999) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_BILLING_YEAR", "Enter a valid billing year."));
        }
        var rate = new SaccoSettingsService.MemberDuesRate(year, body.frequency(), body.newMemberAmount(), body.continuingMemberAmount());
        settings.saveMemberDuesRate(user.getTenantId(), rate);
        audit.record(user.getTenantId(), user,
                "Set %d member dues to %s, new %s, continuing %s".formatted(year, rate.frequency(),
                        rate.newMemberAmount(), rate.continuingMemberAmount()),
                "member_dues_policy", Integer.toString(year), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(rate));
    }

    record RateRequest(
            @NotNull @Pattern(regexp = "annual|once") String frequency,
            @NotNull @PositiveOrZero @Digits(integer = 16, fraction = 2) BigDecimal newMemberAmount,
            @NotNull @PositiveOrZero @Digits(integer = 16, fraction = 2) BigDecimal continuingMemberAmount) {}
}
