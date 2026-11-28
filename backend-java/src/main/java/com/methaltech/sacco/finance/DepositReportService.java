package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DepositReportService {

    private final NamedParameterJdbcTemplate jdbcTemplate;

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
                LEFT JOIN mobile_money_payment_requests request
                    ON request.tenant_id = t.tenant_id AND LOWER(request.external_reference) = LOWER(t.reference)
                LEFT JOIN mobile_money_callbacks callback
                    ON callback.tenant_id = t.tenant_id AND LOWER(callback.external_reference) = LOWER(t.reference)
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
                    row.tenant_id,
                    row.tenant_name,
                    row.branch_id,
                    COALESCE(product.product_type, row.ledger_code) AS fund_code,
                    COALESCE(fund.name, INITCAP(REPLACE(COALESCE(product.product_type, row.ledger_code), '_', ' '))) AS fund_name,
                    COALESCE(product.code, UPPER(row.ledger_code)) AS product_code,
                    COALESCE(product.name, INITCAP(REPLACE(row.ledger_code, '_', ' '))) AS product_name,
                    row.payment_mode,
                    row.payment_line,
                    row.amount
                FROM deposit_rows row
                LEFT JOIN LATERAL (
                    SELECT candidate.*
                    FROM financial_products candidate
                    WHERE candidate.tenant_id = row.tenant_id
                      AND LOWER(candidate.ledger_code) = LOWER(row.ledger_code)
                    ORDER BY CASE WHEN candidate.status = 'active' THEN 0 ELSE 1 END, candidate.id
                    LIMIT 1
                ) product ON TRUE
                LEFT JOIN sacco_fund_types fund
                    ON fund.tenant_id = row.tenant_id
                   AND LOWER(fund.code) = LOWER(COALESCE(product.product_type, row.ledger_code))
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
