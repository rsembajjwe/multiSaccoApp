package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuthService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class PlatformPaymentMethodsController {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private static final int PAGE_SIZE = 20;
    private static final String REPORT = """
            WITH payments AS (
                SELECT p.id, p.tenant_id,
                       CASE WHEN p.channel LIKE 'mobile_money:member_platform_fee:%'
                           THEN 'member_subscription' ELSE 'sacco_subscription' END AS product, p.amount,
                       p.external_reference AS reference, lower(p.channel) AS channel,
                       p.received_at AS occurred_at, 'posted' AS status, true AS collected,
                       coalesce(nullif(o.confirmation_code, ''), o.order_tracking_id, r.provider_reference) AS provider_reference
                FROM subscription_payments p
                LEFT JOIN pesapal_payment_orders o ON o.tenant_id = p.tenant_id
                    AND o.merchant_reference = p.external_reference AND p.channel LIKE 'pesapal:%'
                LEFT JOIN mobile_money_payment_requests r ON r.tenant_id = p.tenant_id
                    AND r.external_reference = p.external_reference AND p.channel LIKE 'mobile_money:%'
                WHERE o.currency IS NULL OR o.currency = 'UGX'
                UNION ALL
                SELECT o.id, o.tenant_id, 'sacco_subscription', o.amount, o.merchant_reference,
                       'pesapal:' || lower(coalesce(o.payment_method, '')), o.created_at, o.status, false,
                       coalesce(nullif(o.confirmation_code, ''), o.order_tracking_id)
                FROM pesapal_payment_orders o
                WHERE o.currency = 'UGX' AND NOT EXISTS (SELECT 1 FROM subscription_payments p
                    WHERE p.tenant_id = o.tenant_id AND p.external_reference = o.merchant_reference)
                UNION ALL
                SELECT o.id, o.tenant_id, o.purchase_type, o.amount, o.merchant_reference,
                       'pesapal:' || lower(coalesce(o.payment_method, '')),
                       CASE WHEN o.status = 'completed' THEN coalesce(o.completed_at, o.updated_at) ELSE o.created_at END,
                       o.status, o.status = 'completed', coalesce(nullif(o.confirmation_code, ''), o.order_tracking_id)
                FROM pesapal_member_purchase_orders o WHERE o.currency = 'UGX'
                UNION ALL
                SELECT id, tenant_id, 'sacco_sms', amount, reference, 'cash', created_at, 'posted', true, NULL
                FROM sms_wallet_ledger WHERE direction = 'credit' AND description = 'Cash SMS credit purchase'
                UNION ALL
                SELECT id, tenant_id, 'member_sms', amount, reference, 'cash',
                       created_at AT TIME ZONE 'UTC', 'posted', true, NULL
                FROM member_sms_wallet_ledger WHERE direction = 'credit' AND description LIKE 'Cash SMS credit purchase for %'
                UNION ALL
                SELECT c.id, c.tenant_id,
                       CASE c.purpose WHEN 'sms_topup' THEN 'sacco_sms' WHEN 'member_sms_topup' THEN 'member_sms'
                           ELSE 'member_subscription' END,
                       c.amount, c.external_reference, 'mobile_money:' || c.provider, c.received_at, c.status, true,
                       r.provider_reference
                FROM mobile_money_callbacks c
                LEFT JOIN mobile_money_payment_requests r ON r.tenant_id = c.tenant_id
                    AND r.external_reference = c.external_reference
                WHERE c.status = 'posted'
                    AND c.purpose IN ('sms_topup', 'member_sms_topup', 'personal_app_fee', 'membership_dues')
                UNION ALL
                SELECT r.id, r.tenant_id,
                       CASE r.purpose WHEN 'sms_topup' THEN 'sacco_sms' WHEN 'member_sms_topup' THEN 'member_sms'
                           ELSE 'member_subscription' END,
                       r.amount, r.external_reference, 'mobile_money:' || r.provider, r.requested_at, r.status, false,
                       r.provider_reference
                FROM mobile_money_payment_requests r
                WHERE r.currency_code = 'UGX'
                    AND r.purpose IN ('sms_topup', 'member_sms_topup', 'personal_app_fee', 'membership_dues', 'platform_fee')
                    AND r.status <> 'posted'
                    AND NOT EXISTS (SELECT 1 FROM mobile_money_callbacks c WHERE c.tenant_id = r.tenant_id
                        AND c.external_reference = r.external_reference AND c.status = 'posted')
            ), scoped AS (
                SELECT p.*, t.name AS sacco_name, t.abbreviation AS sacco_code,
                    CASE WHEN channel = 'cash' THEN 'cash'
                         WHEN channel = 'mobile_money' OR channel LIKE 'mobile_money:%'
                             OR channel ~ '^pesapal:.*(mobile[ _-]*money|mtn|airtel|m[ _-]*pesa)'
                             THEN 'mobile_money'
                         ELSE 'other' END AS method
                FROM payments p JOIN tenants t ON t.id = p.tenant_id
                WHERE occurred_at >= :fromTime AND occurred_at < :untilTime
                    AND (:tenant = '' OR p.tenant_id = :tenant)
            )
            """;

    private final AuthService auth;
    private final NamedParameterJdbcTemplate jdbc;

    @GetMapping("/api/v1/platform-billing/payment-methods")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ResponseEntity<?> report(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "") String tenantId,
            @RequestParam(defaultValue = "false") boolean attempts,
            @RequestParam(defaultValue = "0") int page) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!auth.isPlatform(session.user()) || !auth.hasPermission(session.user(), "subscriptions:view")) {
            return auth.permissionRequired("subscriptions:view");
        }
        if (to.isBefore(from) || to.isAfter(from.plusDays(365)) || page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_PAYMENT_REPORT_RANGE", "Choose a valid page and a date range of up to 366 days."));
        }
        var params = new MapSqlParameterSource()
                .addValue("fromTime", from.atStartOfDay(KAMPALA).toOffsetDateTime())
                .addValue("untilTime", to.plusDays(1).atStartOfDay(KAMPALA).toOffsetDateTime())
                .addValue("tenant", tenantId.strip())
                .addValue("collected", !attempts).addValue("offset", (long) page * PAGE_SIZE);
        var totals = jdbc.query(REPORT + """
                SELECT method, status, collected, count(*) AS transactions, sum(amount) AS amount
                FROM scoped GROUP BY method, status, collected ORDER BY collected DESC, method, status
                """, params, (row, i) -> new Total(row.getString("method"), row.getString("status"),
                row.getBoolean("collected"), row.getLong("transactions"), row.getBigDecimal("amount")));
        var rows = jdbc.query(REPORT + """
                SELECT sacco_name, sacco_code, product, method, channel, status, amount, reference,
                       provider_reference, occurred_at
                FROM scoped WHERE collected = :collected
                ORDER BY occurred_at DESC, id DESC LIMIT 20 OFFSET :offset
                """, params, (row, i) -> new Entry(row.getString("sacco_name"), row.getString("sacco_code"),
                row.getString("product"), row.getString("method"), row.getString("channel"), row.getString("status"),
                row.getBigDecimal("amount"), row.getString("reference"), row.getString("provider_reference"),
                row.getTimestamp("occurred_at").toInstant()));
        long totalRows = totals.stream().filter(total -> total.collected() != attempts).mapToLong(Total::transactions).sum();
        return ResponseEntity.ok(ApiResponse.of(new Report(totals, rows, page, PAGE_SIZE, totalRows)));
    }

    record Total(String method, String status, boolean collected, long transactions, BigDecimal amount) {}
    record Entry(String saccoName, String saccoCode, String product, String method, String recordedChannel,
                 String status, BigDecimal amount, String reference, String providerReference, Instant occurredAt) {}
    record Report(List<Total> totals, List<Entry> rows, int page, int size, long totalRows) {}
}
