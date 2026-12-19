package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DepositReportService {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private static final int CHANNEL_PAGE_SIZE = 20;
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DepositChannelsReport depositChannels(LocalDate from, LocalDate to, String tenantId, String product, int page) {
        var parameters = new MapSqlParameterSource()
                .addValue("from", from.atStartOfDay(KAMPALA).toOffsetDateTime())
                .addValue("toExclusive", to.plusDays(1).atStartOfDay(KAMPALA).toOffsetDateTime())
                .addValue("tenantId", tenantId).addValue("product", product)
                .addValue("limit", CHANNEL_PAGE_SIZE).addValue("offset", (long) page * CHANNEL_PAGE_SIZE)
                .addValue("summaryOffset", tenantId.isBlank() ? (long) page * CHANNEL_PAGE_SIZE : 0L);
        var products = jdbcTemplate.query(CHANNEL_ROWS + """
                SELECT DISTINCT product_key, fund_name, product_code, product_name FROM channel_rows
                ORDER BY fund_name, product_name, product_code, product_key
                """, parameters, (row, i) -> new DepositProduct(row.getString("product_key"), row.getString("fund_name"),
                row.getString("product_code"), row.getString("product_name")));
        var summary = jdbcTemplate.query(CHANNEL_ROWS + """
                SELECT tenant_id, tenant_name, sacco_code,
                    count(*) FILTER (WHERE payment_mode = 'cash') AS cash_count,
                    coalesce(sum(amount) FILTER (WHERE payment_mode = 'cash'), 0) AS cash_amount,
                    count(*) FILTER (WHERE payment_mode = 'mobile_money') AS mobile_count,
                    coalesce(sum(amount) FILTER (WHERE payment_mode = 'mobile_money'), 0) AS mobile_amount
                FROM channel_rows WHERE (:product = '' OR product_key = :product)
                GROUP BY tenant_id, tenant_name, sacco_code
                ORDER BY lower(tenant_name), tenant_id LIMIT :limit OFFSET :summaryOffset
                """, parameters, (row, i) -> new DepositChannelSummary(row.getString("tenant_id"), row.getString("tenant_name"),
                row.getString("sacco_code"), row.getLong("cash_count"), row.getBigDecimal("cash_amount"),
                row.getLong("mobile_count"), row.getBigDecimal("mobile_amount")));
        if (tenantId.isBlank()) {
            long total = jdbcTemplate.queryForObject(CHANNEL_ROWS + """
                    SELECT count(DISTINCT tenant_id) FROM channel_rows WHERE (:product = '' OR product_key = :product)
                    """, parameters, Long.class);
            return new DepositChannelsReport(products, summary, List.of(), total, page, CHANNEL_PAGE_SIZE);
        }
        return depositDetails(parameters, products, summary, page);
    }

    private DepositChannelsReport depositDetails(MapSqlParameterSource parameters, List<DepositProduct> products,
            List<DepositChannelSummary> summary, int page) {
        var deposits = jdbcTemplate.query(CHANNEL_ROWS + """
                SELECT tenant_name, sacco_code, fund_name, product_name, payment_mode, reference, provider_reference,
                       amount, posted_at
                FROM channel_rows WHERE (:product = '' OR product_key = :product)
                ORDER BY posted_at DESC, transaction_id DESC LIMIT :limit OFFSET :offset
                """, parameters, (row, i) -> new PostedDeposit(row.getString("fund_name"), row.getString("product_name"),
                row.getString("payment_mode"), row.getString("reference"), row.getString("provider_reference"),
                row.getBigDecimal("amount"), row.getTimestamp("posted_at").toInstant()));
        long total = jdbcTemplate.queryForObject(CHANNEL_ROWS + """
                SELECT count(*) FROM channel_rows WHERE (:product = '' OR product_key = :product)
                """, parameters, Long.class);
        return new DepositChannelsReport(products, summary, deposits, total, page, CHANNEL_PAGE_SIZE);
    }

    public FundDepositReport fundDeposits(
            String tenantId,
            List<String> branchIds,
            LocalDate from,
            LocalDate to) {
        ReportPeriod period = period(from, to);
        MapSqlParameterSource parameters = dateParameters(period)
                .addValue("tenantId", tenantId)
                .addValue("branchScoped", branchIds != null && !branchIds.isEmpty())
                .addValue("branchIds", branchIds == null || branchIds.isEmpty() ? List.of("") : branchIds);
        List<FundDepositLine> lines = jdbcTemplate.query(FUND_DEPOSITS_SQL, parameters, (resultSet, rowNumber) ->
                new FundDepositLine(
                        resultSet.getString("tenant_id"),
                        resultSet.getString("tenant_name"),
                        resultSet.getString("fund_code"),
                        resultSet.getString("fund_name"),
                        resultSet.getString("product_code"),
                        resultSet.getString("product_name"),
                        resultSet.getString("payment_mode"),
                        resultSet.getString("payment_line"),
                        resultSet.getLong("deposit_count"),
                        resultSet.getBigDecimal("amount")));
        return new FundDepositReport(tenantId, period.from(), period.to(), total(lines), lines);
    }

    public List<FundDepositLine> platformFundDeposits(LocalDate from, LocalDate to) {
        ReportPeriod period = period(from, to);
        return jdbcTemplate.query(
                PLATFORM_FUND_DEPOSITS_SQL,
                dateParameters(period),
                (resultSet, rowNumber) -> new FundDepositLine(
                        resultSet.getString("tenant_id"),
                        resultSet.getString("tenant_name"),
                        resultSet.getString("fund_code"),
                        resultSet.getString("fund_name"),
                        resultSet.getString("product_code"),
                        resultSet.getString("product_name"),
                        resultSet.getString("payment_mode"),
                        resultSet.getString("payment_line"),
                        resultSet.getLong("deposit_count"),
                        resultSet.getBigDecimal("amount")));
    }

    public PlatformRevenueReport platformRevenue(LocalDate from, LocalDate to) {
        ReportPeriod period = period(from, to);
        List<PlatformRevenueLine> lines = jdbcTemplate.query(
                PLATFORM_REVENUE_SQL,
                dateParameters(period),
                (resultSet, rowNumber) -> new PlatformRevenueLine(
                        resultSet.getString("tenant_id"),
                        resultSet.getString("tenant_name"),
                        resultSet.getString("revenue_source"),
                        resultSet.getString("payment_mode"),
                        resultSet.getString("payment_line"),
                        resultSet.getLong("deposit_count"),
                        resultSet.getBigDecimal("amount")));
        return new PlatformRevenueReport(period.from(), period.to(), totalRevenue(lines), lines);
    }

    private static ReportPeriod period(LocalDate from, LocalDate to) {
        LocalDate safeTo = to == null ? LocalDate.now(ZoneOffset.UTC) : to;
        LocalDate safeFrom = from == null ? safeTo.withDayOfMonth(1) : from;
        if (safeFrom.isAfter(safeTo)) {
            throw new IllegalArgumentException("Report start date cannot be after the end date.");
        }
        return new ReportPeriod(safeFrom, safeTo);
    }

    private static MapSqlParameterSource dateParameters(ReportPeriod period) {
        return new MapSqlParameterSource()
                .addValue("from", period.from().atStartOfDay().toInstant(ZoneOffset.UTC))
                .addValue("toExclusive", period.to().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
    }

    private static BigDecimal total(List<FundDepositLine> lines) {
        return lines.stream().map(FundDepositLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal totalRevenue(List<PlatformRevenueLine> lines) {
        return lines.stream().map(PlatformRevenueLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static final String FUND_ROWS = """
            WITH deposit_rows AS (
                SELECT
                    t.tenant_id,
                    tenant.name AS tenant_name,
                    tenant.abbreviation AS sacco_code,
                    t.id AS transaction_id,
                    t.reference,
                    t.posted_at,
                    request.provider_reference,
                    t.branch_id,
                    CASE
                        WHEN t.type = 'savings_deposit' THEN 'savings'
                        WHEN t.type = 'share_purchase' THEN 'shares'
                        WHEN t.type = 'welfare_contribution' THEN 'welfare'
                        ELSE regexp_replace(t.type, '_(contribution|deposit)$', '')
                    END AS ledger_code,
                    t.channel AS payment_mode,
                    CASE
                        WHEN t.channel = 'mobile_money' THEN CASE
                            WHEN LOWER(COALESCE(request.provider, callback.provider, '')) LIKE '%mtn%' THEN 'mtn'
                            WHEN LOWER(COALESCE(request.provider, callback.provider, '')) LIKE '%airtel%' THEN 'airtel'
                            ELSE LOWER(COALESCE(request.provider, callback.provider, 'unspecified'))
                        END
                        WHEN t.channel = 'cash' THEN 'cash'
                        WHEN t.channel = 'bank' THEN 'bank'
                        WHEN t.channel = 'payroll_deduction' THEN 'payroll'
                        ELSE LOWER(t.channel)
                    END AS payment_line,
                    t.amount
                FROM financial_transactions t
                JOIN tenants tenant ON tenant.id = t.tenant_id
                LEFT JOIN LATERAL (
                    SELECT provider, provider_reference FROM mobile_money_payment_requests request
                    WHERE request.tenant_id = t.tenant_id AND LOWER(request.external_reference) = LOWER(t.reference)
                    ORDER BY CASE WHEN request.external_reference = t.reference THEN 0 ELSE 1 END, request.id LIMIT 1
                ) request ON t.channel = 'mobile_money'
                LEFT JOIN LATERAL (
                    SELECT provider FROM mobile_money_callbacks callback
                    WHERE callback.tenant_id = t.tenant_id AND LOWER(callback.external_reference) = LOWER(t.reference)
                    ORDER BY CASE WHEN callback.external_reference = t.reference THEN 0 ELSE 1 END, callback.id LIMIT 1
                ) callback ON t.channel = 'mobile_money'
                WHERE t.status = 'posted'
                  AND t.original_transaction_id IS NULL
                  AND t.posted_at >= :from AND t.posted_at < :toExclusive
                  AND (t.type IN ('savings_deposit', 'share_purchase', 'welfare_contribution')
                       OR LOWER(t.type) ~ '_(contribution|deposit)$')
                  AND NOT EXISTS (
                      SELECT 1 FROM financial_transactions reversal
                      WHERE reversal.original_transaction_id = t.id AND reversal.status = 'posted'
                  )
            ), resolved_rows AS (
                SELECT
                    deposit.tenant_id,
                    deposit.tenant_name,
                    deposit.sacco_code,
                    deposit.transaction_id,
                    deposit.reference,
                    deposit.posted_at,
                    deposit.provider_reference,
                    deposit.branch_id,
                    COALESCE(product.product_type, deposit.ledger_code) AS fund_code,
                    COALESCE(fund.name, INITCAP(REPLACE(COALESCE(product.product_type, deposit.ledger_code), '_', ' '))) AS fund_name,
                    COALESCE(product.code, UPPER(deposit.ledger_code)) AS product_code,
                    COALESCE(product.name, INITCAP(REPLACE(deposit.ledger_code, '_', ' '))) AS product_name,
                    deposit.payment_mode,
                    deposit.payment_line,
                    deposit.amount
                FROM deposit_rows deposit
                LEFT JOIN LATERAL (
                    SELECT candidate.*
                    FROM financial_products candidate
                    WHERE candidate.tenant_id = deposit.tenant_id
                      AND LOWER(candidate.ledger_code) = LOWER(deposit.ledger_code)
                    ORDER BY CASE WHEN candidate.status = 'active' THEN 0 ELSE 1 END, candidate.id
                    LIMIT 1
                ) product ON TRUE
                LEFT JOIN LATERAL (
                    SELECT candidate.name FROM sacco_fund_types candidate
                    WHERE candidate.tenant_id = deposit.tenant_id
                      AND LOWER(candidate.code) = LOWER(COALESCE(product.product_type, deposit.ledger_code))
                    ORDER BY candidate.id LIMIT 1
                ) fund ON TRUE
            )
            """;

    private static final String CHANNEL_ROWS = FUND_ROWS + """
            , channel_rows AS (
                SELECT resolved_rows.*, lower(fund_code || ':' || product_code || ':' || product_name) AS product_key
                FROM resolved_rows
                WHERE tenant_id <> 'tenant_platform'
                    AND payment_mode IN ('cash', 'mobile_money')
                    AND (:tenantId = '' OR tenant_id = :tenantId)
            )
            """;

    private static final String FUND_SELECT = """
            SELECT tenant_id, tenant_name, fund_code, fund_name, product_code, product_name,
                   payment_mode, payment_line, COUNT(*) AS deposit_count, COALESCE(SUM(amount), 0) AS amount
            FROM resolved_rows
            """;

    private static final String FUND_GROUP_ORDER = """
            GROUP BY tenant_id, tenant_name, fund_code, fund_name, product_code, product_name, payment_mode, payment_line
            ORDER BY tenant_name, fund_name, product_name, payment_mode, payment_line
            """;

    private static final String FUND_DEPOSITS_SQL = FUND_ROWS + FUND_SELECT + """
            WHERE tenant_id = :tenantId
              AND (:branchScoped = FALSE OR branch_id IN (:branchIds))
            """ + FUND_GROUP_ORDER;

    private static final String PLATFORM_FUND_DEPOSITS_SQL = FUND_ROWS + FUND_SELECT
            + " WHERE tenant_id <> 'tenant_platform' " + FUND_GROUP_ORDER;

    private static final String PLATFORM_REVENUE_SQL = """
            WITH revenue_rows AS (
                SELECT
                    payment.tenant_id,
                    tenant.name AS tenant_name,
                    'subscription' AS revenue_source,
                    CASE
                        WHEN LOWER(payment.channel) LIKE 'mobile_money%' THEN 'mobile_money'
                        WHEN LOWER(payment.channel) LIKE 'pesapal%' THEN 'online'
                        ELSE LOWER(payment.channel)
                    END AS payment_mode,
                    CASE
                        WHEN LOWER(payment.channel) LIKE 'mobile_money%' THEN CASE
                            WHEN LOWER(COALESCE(request.provider, callback.provider, '')) LIKE '%mtn%' THEN 'mtn'
                            WHEN LOWER(COALESCE(request.provider, callback.provider, '')) LIKE '%airtel%' THEN 'airtel'
                            WHEN COALESCE(request.provider, callback.provider) IS NOT NULL
                                THEN LOWER(COALESCE(request.provider, callback.provider))
                            WHEN POSITION(':' IN payment.channel) > 0
                                THEN LOWER(SPLIT_PART(
                                    payment.channel,
                                    ':',
                                    ARRAY_LENGTH(STRING_TO_ARRAY(payment.channel, ':'), 1)))
                            ELSE 'unspecified'
                        END
                        WHEN POSITION(':' IN payment.channel) > 0 THEN LOWER(SPLIT_PART(payment.channel, ':', 2))
                        ELSE LOWER(payment.channel)
                    END AS payment_line,
                    payment.amount,
                    payment.received_at AS received_at
                FROM subscription_payments payment
                JOIN tenants tenant ON tenant.id = payment.tenant_id
                LEFT JOIN mobile_money_payment_requests request
                    ON request.tenant_id = payment.tenant_id AND LOWER(request.external_reference) = LOWER(payment.external_reference)
                LEFT JOIN mobile_money_callbacks callback
                    ON callback.tenant_id = payment.tenant_id AND LOWER(callback.external_reference) = LOWER(payment.external_reference)

                UNION ALL

                SELECT
                    ledger.tenant_id,
                    tenant.name,
                    'sms' AS revenue_source,
                    CASE
                        WHEN callback.id IS NOT NULL THEN 'mobile_money'
                        WHEN LOWER(ledger.description) LIKE 'cash%' THEN 'cash'
                        WHEN LOWER(ledger.description) LIKE 'pesapal%' THEN 'online'
                        ELSE 'other'
                    END AS payment_mode,
                    CASE
                        WHEN LOWER(COALESCE(callback.provider, '')) LIKE '%mtn%' THEN 'mtn'
                        WHEN LOWER(COALESCE(callback.provider, '')) LIKE '%airtel%' THEN 'airtel'
                        WHEN callback.id IS NOT NULL THEN LOWER(callback.provider)
                        WHEN LOWER(ledger.description) LIKE 'cash%' THEN 'cash'
                        WHEN LOWER(ledger.description) LIKE 'pesapal%' THEN 'pesapal'
                        ELSE 'unspecified'
                    END AS payment_line,
                    ledger.amount,
                    ledger.created_at
                FROM sms_wallet_ledger ledger
                JOIN tenants tenant ON tenant.id = ledger.tenant_id
                LEFT JOIN mobile_money_callbacks callback
                    ON callback.tenant_id = ledger.tenant_id AND LOWER(callback.external_reference) = LOWER(ledger.reference)
                WHERE ledger.direction = 'credit' AND LOWER(COALESCE(ledger.description, '')) NOT LIKE '%refund%'

                UNION ALL

                SELECT
                    ledger.tenant_id,
                    tenant.name,
                    'sms' AS revenue_source,
                    CASE
                        WHEN callback.id IS NOT NULL THEN 'mobile_money'
                        WHEN LOWER(ledger.description) LIKE 'cash%' THEN 'cash'
                        WHEN LOWER(ledger.description) LIKE 'pesapal%' THEN 'online'
                        ELSE 'other'
                    END AS payment_mode,
                    CASE
                        WHEN LOWER(COALESCE(callback.provider, '')) LIKE '%mtn%' THEN 'mtn'
                        WHEN LOWER(COALESCE(callback.provider, '')) LIKE '%airtel%' THEN 'airtel'
                        WHEN callback.id IS NOT NULL THEN LOWER(callback.provider)
                        WHEN LOWER(ledger.description) LIKE 'cash%' THEN 'cash'
                        WHEN LOWER(ledger.description) LIKE 'pesapal%' THEN 'pesapal'
                        ELSE 'unspecified'
                    END AS payment_line,
                    ledger.amount,
                    ledger.created_at
                FROM member_sms_wallet_ledger ledger
                JOIN tenants tenant ON tenant.id = ledger.tenant_id
                LEFT JOIN mobile_money_callbacks callback
                    ON callback.tenant_id = ledger.tenant_id AND LOWER(callback.external_reference) = LOWER(ledger.reference)
                WHERE ledger.direction = 'credit'
            )
            SELECT tenant_id, tenant_name, revenue_source, payment_mode, payment_line,
                   COUNT(*) AS deposit_count, COALESCE(SUM(amount), 0) AS amount
            FROM revenue_rows
            WHERE received_at >= :from AND received_at < :toExclusive
            GROUP BY tenant_id, tenant_name, revenue_source, payment_mode, payment_line
            ORDER BY revenue_source, payment_mode, payment_line, tenant_name
            """;

    public record FundDepositReport(
            String tenantId,
            LocalDate from,
            LocalDate to,
            BigDecimal total,
            List<FundDepositLine> lines) {
    }

    public record DepositChannelsReport(List<DepositProduct> products, List<DepositChannelSummary> saccos,
            List<PostedDeposit> deposits, long totalRows, int page, int size) {}

    public record DepositProduct(String key, String fundName, String productCode, String productName) {}

    public record DepositChannelSummary(String tenantId, String tenantName, String saccoCode,
            long cashCount, BigDecimal cashAmount, long mobileCount, BigDecimal mobileAmount) {}

    public record PostedDeposit(String fundName, String productName, String channel, String reference,
            String providerReference, BigDecimal amount, Instant postedAt) {}

    public record FundDepositLine(
            String tenantId,
            String tenantName,
            String fundCode,
            String fundName,
            String productCode,
            String productName,
            String paymentMode,
            String paymentLine,
            long depositCount,
            BigDecimal amount) {
    }

    public record PlatformRevenueReport(
            LocalDate from,
            LocalDate to,
            BigDecimal total,
            List<PlatformRevenueLine> lines) {
    }

    public record PlatformRevenueLine(
            String tenantId,
            String tenantName,
            String revenueSource,
            String paymentMode,
            String paymentLine,
            long depositCount,
            BigDecimal amount) {
    }

    private record ReportPeriod(LocalDate from, LocalDate to) {
    }
}
