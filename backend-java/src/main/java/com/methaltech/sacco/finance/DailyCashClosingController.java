package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.money.Money;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/treasury/daily-closing")
class DailyCashClosingController {
    private static final ZoneId CASH_ZONE = ZoneId.of("Africa/Kampala");
    private final DailyCashClosingService service;
    private final AuthService auth;
    private final AuditService audit;
    private final BranchRepository branches;

    DailyCashClosingController(DailyCashClosingService service, AuthService auth,
            AuditService audit, BranchRepository branches) {
        this.service = service;
        this.auth = auth;
        this.audit = audit;
        this.branches = branches;
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ResponseEntity<?> view(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "date") LocalDate date) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!allowed(session)) return error(403, "CASH_CLOSING_ACCESS", "A SACCO-wide Treasurer or Chairperson is required.");
        if (!validDate(date)) return error(400, "CASH_CLOSING_DATE", "Select today or an earlier date.");
        return ResponseEntity.ok(ApiResponse.of(report(session.user().getTenantId(), date)));
    }

    @PostMapping
    @Transactional
    ResponseEntity<?> count(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody CountRequest body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!allowed(session) || !auth.isTreasurer(session.user())) {
            return error(403, "TREASURER_REQUIRED", "Only a SACCO-wide Treasurer can submit a cash count.");
        }
        String note = body.note() == null ? "" : body.note().trim();
        if (!validDate(body.date()) || !validAmount(body.actualCash()) || note.length() > 500) {
            return error(400, "INVALID_CASH_COUNT", "Enter a valid date and nonnegative cash count with at most two decimals.");
        }
        String tenantId = session.user().getTenantId();
        service.lockTenant(tenantId);
        var totals = service.totals(tenantId, body.date());
        if (!totals.marker().equals(body.ledgerMarker())) return ledgerChanged();
        BigDecimal actual = Money.normalize(body.actualCash());
        if (actual.compareTo(totals.expected()) != 0 && note.isBlank()) {
            return error(400, "CASH_VARIANCE_NOTE_REQUIRED", "Explain the difference between counted and expected cash.");
        }
        var latest = service.latest(tenantId, body.date());
        if (latest != null && latest.ledgerMarker().equals(totals.marker())
                && latest.actual().compareTo(actual) == 0 && latest.note().equals(note)) {
            return ResponseEntity.ok(ApiResponse.of(report(tenantId, body.date())));
        }
        String id = service.count(tenantId, body.date(), totals, actual, note, session.user().getId());
        audit.record(tenantId, session.user(), "Submitted cash closing for " + body.date(),
                "treasury_cash_closing", id, request.getRemoteAddr());
        return ResponseEntity.status(201).body(ApiResponse.of(report(tenantId, body.date())));
    }

    @PostMapping("/review")
    @Transactional
    ResponseEntity<?> review(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody ReviewRequest body, HttpServletRequest request) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!allowed(session) || !auth.isChairperson(session.user())) {
            return error(403, "CHAIRPERSON_REQUIRED", "Only a SACCO-wide Chairperson can review a cash count.");
        }
        if (!validDate(body.date())) return error(400, "CASH_CLOSING_DATE", "Select today or an earlier date.");
        String tenantId = session.user().getTenantId();
        service.lockTenant(tenantId);
        var latest = service.latest(tenantId, body.date());
        if (latest == null || !latest.id().equals(body.closingId())
                || !latest.ledgerMarker().equals(service.totals(tenantId, body.date()).marker())) {
            return ledgerChanged();
        }
        if (latest.countedBy().equals(session.user().getId())) {
            return error(409, "CASH_CLOSING_SELF_REVIEW", "A different officer must review the cash count.");
        }
        if (latest.reviewedAt() == null) {
            service.review(tenantId, latest.id(), session.user().getId());
            audit.record(tenantId, session.user(), "Reviewed cash closing for " + body.date(),
                    "treasury_cash_closing", latest.id(), request.getRemoteAddr());
        }
        return ResponseEntity.ok(ApiResponse.of(report(tenantId, body.date())));
    }

    private ClosingReport report(String tenantId, LocalDate date) {
        var totals = service.totals(tenantId, date);
        var closing = service.latest(tenantId, date);
        return new ClosingReport(date, totals.opening(), totals.receipts(), totals.payouts(), totals.expected(),
                totals.marker(), closing, closing != null && !closing.ledgerMarker().equals(totals.marker()),
                closing == null ? null : closing.actual().subtract(closing.opening().add(closing.receipts()).subtract(closing.payouts())));
    }

    private boolean allowed(AuthService.CurrentSession session) {
        var user = session.user();
        return user.getTenantId() != null
                && (auth.isTreasurer(user) || auth.isChairperson(user))
                && (auth.hasPermission(user, "tenants:manage") ||
                    branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(user.getTenantId(), user.getId()).isEmpty());
    }

    private static boolean validDate(LocalDate date) {
        return date != null && !date.isAfter(LocalDate.now(CASH_ZONE));
    }

    static boolean validAmount(BigDecimal amount) {
        return amount != null && amount.signum() >= 0 && amount.stripTrailingZeros().scale() <= 2
                && amount.compareTo(new BigDecimal("10000000000000000")) < 0;
    }

    private static ResponseEntity<ApiErrorResponse> ledgerChanged() {
        return error(409, "CASH_CLOSING_CHANGED", "The cash book or closing report changed. Refresh and review the latest figures.");
    }

    private static ResponseEntity<ApiErrorResponse> error(int status, String code, String message) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(status, code, message));
    }

    record CountRequest(LocalDate date, BigDecimal actualCash, String note, String ledgerMarker) {}
    record ReviewRequest(LocalDate date, String closingId) {}
    record ClosingReport(LocalDate date, BigDecimal opening, BigDecimal receipts, BigDecimal payouts,
            BigDecimal expected, String ledgerMarker, DailyCashClosingService.Closing closing,
            boolean stale, BigDecimal variance) {}
}
