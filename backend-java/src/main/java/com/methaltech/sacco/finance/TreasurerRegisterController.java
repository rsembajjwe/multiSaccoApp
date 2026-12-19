package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuthService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class TreasurerRegisterController {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private final NamedParameterJdbcTemplate jdbc;
    private final AuthService auth;
    private final BranchRepository branches;

    @GetMapping("/api/v1/treasury/cash-register")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ResponseEntity<?> cashRegister(@RequestHeader(name = "Authorization", required = false) String authorization,
            @ModelAttribute RegisterQuery query) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isTreasurer(session.user())) return auth.treasurerRequired();
        if (!auth.hasPermission(session.user(), "accounting:view")) return auth.permissionRequired("accounting:view");
        if (!managedBranches(session).isEmpty()) return ResponseEntity.status(403).body(ApiErrorResponse.of(
                403, "BRANCH_ACCESS_DENIED", "The SACCO-wide cash register requires a SACCO-wide Treasurer account."));
        if (!valid(query) || (present(query.direction()) && !List.of("in", "out").contains(query.direction()))) return invalidFilters();
        var paging = PageParams.toPageable(query.page(), query.size(), Sort.unsorted());
        var args = new MapSqlParameterSource("tenant", session.user().getTenantId())
                .addValue("limit", paging.getPageSize()).addValue("offset", paging.getOffset());
        String source = " FROM treasury_cash_entries e WHERE e.tenant_id = :tenant";
        String toWhere = query.to() == null ? "" : " AND e.entry_date <= :to";
        if (query.to() != null) args.addValue("to", query.to());
        String before = query.from() == null ? "1 = 0" : "e.entry_date < :from";
        if (query.from() != null) args.addValue("from", query.from());
        var totals = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN %1$s THEN
                    CASE WHEN e.direction = 'in' THEN e.amount ELSE -e.amount END ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN NOT (%1$s) AND e.direction = 'in' THEN e.amount ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN NOT (%1$s) AND e.direction = 'out' THEN e.amount ELSE 0 END), 0)
                """.formatted(before) + source + toWhere, args,
                (row, index) -> new CashTotals(row.getBigDecimal(1), row.getBigDecimal(2), row.getBigDecimal(3)));
        var filter = new StringBuilder("""
                 FROM treasury_cash_entries e
                 LEFT JOIN members m ON m.id = e.member_id AND m.tenant_id = e.tenant_id
                 WHERE e.tenant_id = :tenant
                """).append(toWhere);
        if (query.from() != null) filter.append(" AND e.entry_date >= :from");
        exact(filter, args, "e.direction", "direction", query.direction());
        exact(filter, args, "e.purpose", "type", query.type());
        search(filter, args, "e.reference", query.search());
        memberSearch(filter, args, query.member());
        long count = jdbc.queryForObject("SELECT COUNT(*)" + filter, args, Long.class);
        var rows = jdbc.query("""
                SELECT e.id, e.entry_date, e.direction, e.purpose, e.amount, e.reference, e.description,
                    m.full_name, m.membership_no, m.id
                """ + filter + " ORDER BY e.entry_date DESC, e.created_at DESC, e.id DESC LIMIT :limit OFFSET :offset",
                args, (row, index) -> new CashRow(row.getString(1), row.getObject(2, LocalDate.class),
                        row.getString(3), row.getString(4), row.getBigDecimal(5), row.getString(6),
                        row.getString(7), row.getString(8), row.getString(9), row.getString(10)));
        return ResponseEntity.ok(ApiResponse.of(new CashRegister(totals, page(rows, count, paging.getPageNumber(), paging.getPageSize()))));
    }

    @GetMapping("/api/v1/treasury/transaction-register")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ResponseEntity<?> transactionRegister(@RequestHeader(name = "Authorization", required = false) String authorization,
            @ModelAttribute RegisterQuery query) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isTreasurer(session.user())) return auth.treasurerRequired();
        if (!auth.hasPermission(session.user(), "transactions:view")) return auth.permissionRequired("transactions:view");
        if (!valid(query)) return invalidFilters();
        var paging = PageParams.toPageable(query.page(), query.size(), Sort.unsorted());
        var args = new MapSqlParameterSource("tenant", session.user().getTenantId())
                .addValue("limit", paging.getPageSize()).addValue("offset", paging.getOffset());
        String source = """
                WITH register_entries AS (
                    SELECT t.id,
                        COALESCE(t.posted_at, t.created_at) AS entry_date,
                        t.type,
                        t.channel,
                        t.amount,
                        t.status,
                        t.reference,
                        t.narration AS description,
                        t.original_transaction_id AS original_entry_id,
                        t.member_id,
                        t.branch_id,
                        'financial_transaction' AS entry_kind,
                        (SELECT MIN(r.reference)
                         FROM financial_transactions r
                         WHERE r.tenant_id = t.tenant_id AND r.original_transaction_id = t.id) AS reversal_reference,
                        t.reversal_reason AS own_reversal_reason,
                        (SELECT MIN(r.reversal_reason)
                         FROM financial_transactions r
                         WHERE r.tenant_id = t.tenant_id AND r.original_transaction_id = t.id) AS linked_reversal_reason,
                        CAST(NULL AS VARCHAR(64)) AS loan_id
                    FROM financial_transactions t
                    WHERE t.tenant_id = :tenant

                    UNION ALL

                    SELECT repayment.id,
                        COALESCE(repayment.received_at, repayment.created_at) AS entry_date,
                        'loan_repayment' AS type,
                        repayment.channel,
                        CASE WHEN repayment.original_repayment_id IS NOT NULL
                            THEN -repayment.amount ELSE repayment.amount END AS amount,
                        repayment.status,
                        repayment.reference,
                        repayment.narration AS description,
                        repayment.original_repayment_id AS original_entry_id,
                        repayment.member_id,
                        member.branch_id,
                        'loan_repayment' AS entry_kind,
                        (SELECT MIN(reversal.reference)
                         FROM loan_repayments reversal
                         WHERE reversal.tenant_id = repayment.tenant_id
                           AND reversal.original_repayment_id = repayment.id) AS reversal_reference,
                        repayment.reversal_reason AS own_reversal_reason,
                        (SELECT MIN(reversal.reversal_reason)
                         FROM loan_repayments reversal
                         WHERE reversal.tenant_id = repayment.tenant_id
                           AND reversal.original_repayment_id = repayment.id) AS linked_reversal_reason,
                        repayment.loan_id
                    FROM loan_repayments repayment
                    LEFT JOIN members member
                      ON member.id = repayment.member_id AND member.tenant_id = repayment.tenant_id
                    WHERE repayment.tenant_id = :tenant
                      AND repayment.source_financial_transaction_id IS NULL
                )
                """;
        var filter = new StringBuilder("""
                 FROM register_entries e
                 LEFT JOIN members m ON m.id = e.member_id
                 WHERE 1 = 1
                """);
        var scope = managedBranches(session);
        if (!scope.isEmpty()) {
            filter.append(" AND e.branch_id IN (:branches)");
            args.addValue("branches", scope);
        }
        if (query.from() != null) {
            filter.append(" AND e.entry_date >= :from");
            args.addValue("from", Timestamp.from(query.from().atStartOfDay(KAMPALA).toInstant()));
        }
        if (query.to() != null) {
            filter.append(" AND e.entry_date < :until");
            args.addValue("until", Timestamp.from(query.to().plusDays(1).atStartOfDay(KAMPALA).toInstant()));
        }
        exact(filter, args, "e.channel", "channel", query.channel());
        exact(filter, args, "e.type", "type", query.type());
        search(filter, args, "e.reference", query.search());
        memberSearch(filter, args, query.member());
        long count = jdbc.queryForObject(source + "SELECT COUNT(*)" + filter, args, Long.class);
        var rows = jdbc.query(source + """
                SELECT e.id, e.entry_date, e.type, e.channel, e.amount, e.status,
                    e.reference, e.description, m.full_name, m.membership_no, e.original_entry_id, m.id,
                    e.reversal_reference, e.entry_kind,
                    COALESCE(e.own_reversal_reason, e.linked_reversal_reason), e.loan_id
                """ + filter + " ORDER BY e.entry_date DESC, e.id DESC LIMIT :limit OFFSET :offset",
                args, (row, index) -> new TransactionRow(row.getString(1), row.getTimestamp(2).toInstant(),
                        row.getString(3), row.getString(4), row.getBigDecimal(5), row.getString(6),
                        row.getString(7), row.getString(8), row.getString(9), row.getString(10), row.getString(11),
                        row.getString(12), row.getString(13), row.getString(14), row.getString(15), row.getString(16)));
        return ResponseEntity.ok(page(rows, count, paging.getPageNumber(), paging.getPageSize()));
    }

    private List<String> managedBranches(AuthService.CurrentSession session) {
        var user = session.user();
        if (auth.hasPermission(user, "tenants:manage")) return List.of();
        return branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(user.getTenantId(), user.getId())
                .stream().map(Branch::getId).toList();
    }

    private static boolean valid(RegisterQuery query) {
        return (query.from() == null || query.to() == null || !query.from().isAfter(query.to()))
                && (query.from() == null || query.from().getYear() >= 1900 && query.from().getYear() <= 9999)
                && (query.to() == null || query.to().getYear() >= 1900 && query.to().getYear() <= 9999)
                && java.util.stream.Stream.of(query.search(), query.member(), query.type(), query.channel(), query.direction())
                        .allMatch(value -> value == null || value.length() <= 120);
    }

    private static ResponseEntity<ApiErrorResponse> invalidFilters() {
        return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_REGISTER_FILTERS", "Check the date range and filters."));
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static void exact(StringBuilder sql, MapSqlParameterSource args, String column, String key, String value) {
        if (!present(value)) return;
        sql.append(" AND ").append(column).append(" = :").append(key);
        args.addValue(key, value.trim());
    }

    private static void search(StringBuilder sql, MapSqlParameterSource args, String column, String value) {
        if (!present(value)) return;
        sql.append(" AND LOWER(").append(column).append(") LIKE :reference ESCAPE '!'");
        args.addValue("reference", pattern(value));
    }

    private static void memberSearch(StringBuilder sql, MapSqlParameterSource args, String value) {
        if (!present(value)) return;
        sql.append(" AND (LOWER(m.full_name) LIKE :member ESCAPE '!' OR LOWER(m.membership_no) LIKE :member ESCAPE '!')");
        args.addValue("member", pattern(value));
    }

    private static String pattern(String value) {
        return "%" + value.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static <T> PagedResponse<T> page(List<T> rows, long count, int page, int size) {
        return PagedResponse.of(rows, page, size, count, (int) Math.ceil((double) count / size));
    }

    record RegisterQuery(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, String direction,
            String member, String search, String type, String channel, Integer page, Integer size) {}
    record CashTotals(BigDecimal opening, BigDecimal received, BigDecimal paidOut) {
        public BigDecimal getClosing() { return opening.add(received).subtract(paidOut); }
    }
    record CashRegister(CashTotals totals, PagedResponse<CashRow> register) {}
    record CashRow(String id, LocalDate date, String direction, String type, BigDecimal amount, String reference,
            String description, String memberName, String membershipNo, String memberId) {}
    record TransactionRow(String id, Instant date, String type, String channel, BigDecimal amount, String status,
            String reference, String description, String memberName, String membershipNo, String originalTransactionId,
            String memberId, String reversalReference, String entryKind, String reversalReason, String loanId) {}
}
