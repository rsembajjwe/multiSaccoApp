package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuthService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenants/membership-metrics")
@RequiredArgsConstructor
class ProprietorMembershipMetricsController {
    private static final String METRICS_SOURCE = """
            FROM tenants t
            LEFT JOIN LATERAL (
                SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE status = 'active') AS active
                FROM members WHERE tenant_id = t.id
            ) m ON true
            LEFT JOIN sms_wallets sw ON sw.tenant_id = t.id
            LEFT JOIN LATERAL (
                SELECT COALESCE(SUM(balance), 0) AS balance
                FROM member_sms_wallets WHERE tenant_id = t.id
            ) mw ON true
            WHERE t.id <> 'tenant_platform'
            """;
    private static final String METRICS = """
            SELECT COUNT(*) AS groups,
                   COALESCE(SUM(m.total), 0) AS members,
                   COALESCE(SUM(m.active), 0) AS active_members,
                   COALESCE(SUM(sw.balance), 0) AS sacco_credits,
                   COALESCE(SUM(mw.balance), 0) AS member_credits
            """ + METRICS_SOURCE;
    private static final String GROUPS = """
            SELECT t.id, t.name, t.abbreviation AS sacco_code, 1 AS groups,
                   m.total AS members, m.active AS active_members,
                   COALESCE(sw.balance, 0) AS sacco_credits, mw.balance AS member_credits
            """ + METRICS_SOURCE + " ORDER BY LOWER(t.name), t.id";

    private final AuthService auth;
    private final JdbcTemplate jdbc;

    @GetMapping
    ResponseEntity<?> fleet(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        var denial = checkAccess(session);
        if (denial != null) return denial;
        return ResponseEntity.ok(ApiResponse.of(query(null, null)));
    }

    @GetMapping("/{tenantId}")
    ResponseEntity<?> sacco(@RequestHeader(name = "Authorization", required = false) String authorization,
                           @PathVariable String tenantId) {
        var session = auth.currentSession(authorization);
        var denial = checkAccess(session);
        if (denial != null) return denial;
        var expiry = jdbc.query("""
                SELECT expiry FROM subscriptions WHERE tenant_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 1
                """, (rs, row) -> rs.getObject("expiry", LocalDate.class), tenantId);
        Metrics metrics = query(tenantId, expiry.isEmpty() ? null : expiry.get(0));
        if (metrics == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SACCO_NOT_FOUND", "SACCO not found."));
        }
        return ResponseEntity.ok(ApiResponse.of(metrics));
    }

    @GetMapping("/groups")
    ResponseEntity<?> groups(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        var denial = checkAccess(session);
        if (denial != null) return denial;
        return ResponseEntity.ok(ApiResponse.of(jdbc.query(GROUPS, (rs, row) -> new GroupMetrics(
                rs.getString("id"), rs.getString("name"), rs.getString("sacco_code"), readMetrics(rs, null)))));
    }

    private ResponseEntity<?> checkAccess(AuthService.CurrentSession session) {
        if (session == null) return auth.authRequired();
        if (!auth.isPlatform(session.user()) || !auth.hasPermission(session.user(), "tenants:view")) {
            return auth.permissionRequired("tenants:view");
        }
        return null;
    }

    private Metrics query(String tenantId, LocalDate expiry) {
        String sql = tenantId == null ? METRICS : METRICS + " AND t.id = ?";
        Object[] args = tenantId == null ? new Object[0] : new Object[]{tenantId};
        return jdbc.queryForObject(sql, (rs, row) -> {
            if (tenantId != null && rs.getLong("groups") == 0) return null;
            return readMetrics(rs, expiry);
        }, args);
    }

    private static Metrics readMetrics(ResultSet rs, LocalDate expiry) throws SQLException {
        long total = rs.getLong("members");
        long active = rs.getLong("active_members");
        long saccoCredits = rs.getLong("sacco_credits");
        long memberCredits = rs.getLong("member_credits");
        return new Metrics(rs.getLong("groups"), total, active, total - active,
                saccoCredits, memberCredits, saccoCredits + memberCredits, expiry);
    }

    record GroupMetrics(String id, String name, String saccoCode, Metrics metrics) {}

    record Metrics(long totalGroups, long totalMembers, long activeMembers, long inactiveMembers,
                   long saccoSmsCredits, long memberSmsCredits, long totalSmsCredits, LocalDate subscriptionExpiry) {}
}
