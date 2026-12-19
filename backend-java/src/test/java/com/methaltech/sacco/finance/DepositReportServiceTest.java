package com.methaltech.sacco.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class DepositReportServiceTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final DepositReportService service = new DepositReportService(jdbc);

    @BeforeEach
    @SuppressWarnings({"rawtypes", "unchecked"})
    void setUpRows() {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    RowMapper mapper = invocation.getArgument(2);
                    ResultSet row = reportRow();
                    if (sql.contains("SELECT DISTINCT product_key")) {
                        return List.of(mapper.mapRow(row, 0));
                    }
                    if (sql.contains("cash_count") && sql.contains("GROUP BY tenant_id")) {
                        return List.of(mapper.mapRow(row, 0));
                    }
                    if (sql.contains("provider_reference") && sql.contains("ORDER BY posted_at DESC")) {
                        return List.of(mapper.mapRow(row, 0));
                    }
                    if (sql.contains("revenue_source")) {
                        return List.of(mapper.mapRow(row, 0));
                    }
                    if (sql.contains("fund_code") && sql.contains("deposit_count")) {
                        return List.of(mapper.mapRow(row, 0));
                    }
                    return List.of();
                });
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(1L);
    }

    @Test
    void channelReportPaginatesSaccosAndShowsTenantDepositDetails() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 1, 31);

        var fleet = service.depositChannels(from, to, "", "shares:ordinary", 2);
        assertThat(fleet.products()).singleElement().satisfies(product -> {
            assertThat(product.key()).isEqualTo("shares:ordinary");
            assertThat(product.fundName()).isEqualTo("Shares");
        });
        assertThat(fleet.saccos()).singleElement().satisfies(sacco -> {
            assertThat(sacco.tenantId()).isEqualTo("tenant-1");
            assertThat(sacco.cashAmount()).isEqualByComparingTo("5000");
        });
        assertThat(fleet.deposits()).isEmpty();
        assertThat(fleet.totalRows()).isOne();
        assertThat(fleet.page()).isEqualTo(2);
        assertThat(fleet.size()).isEqualTo(20);

        var tenant = service.depositChannels(from, to, "tenant-1", "", 0);
        assertThat(tenant.deposits()).singleElement().satisfies(deposit -> {
            assertThat(deposit.reference()).isEqualTo("TXN-001");
            assertThat(deposit.providerReference()).isEqualTo("PROVIDER-001");
            assertThat(deposit.amount()).isEqualByComparingTo("5000");
        });
    }

    @Test
    void fundAndRevenueReportsMapRowsAndCalculateTotals() {
        LocalDate from = LocalDate.of(2026, 2, 1);
        LocalDate to = LocalDate.of(2026, 2, 28);

        var fund = service.fundDeposits("tenant-1", List.of("branch-1"), from, to);
        assertThat(fund.total()).isEqualByComparingTo("5000");
        assertThat(fund.lines()).singleElement().satisfies(line -> {
            assertThat(line.fundCode()).isEqualTo("shares");
            assertThat(line.paymentLine()).isEqualTo("mtn");
        });

        assertThat(service.fundDeposits("tenant-1", null, from, to).lines()).hasSize(1);
        assertThat(service.platformFundDeposits(from, to)).hasSize(1);

        var revenue = service.platformRevenue(from, to);
        assertThat(revenue.total()).isEqualByComparingTo("5000");
        assertThat(revenue.lines()).singleElement().satisfies(line -> {
            assertThat(line.revenueSource()).isEqualTo("subscription");
            assertThat(line.paymentMode()).isEqualTo("mobile_money");
        });
    }

    @Test
    void defaultsMissingDatesAndRejectsReversedPeriods() {
        var current = service.platformRevenue(null, null);
        assertThat(current.from()).isEqualTo(current.to().withDayOfMonth(1));

        assertThatThrownBy(() -> service.fundDeposits(
                "tenant-1", List.of(), LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Report start date cannot be after the end date.");
    }

    private ResultSet reportRow() throws Exception {
        ResultSet row = mock(ResultSet.class);
        Map<String, String> strings = Map.ofEntries(
                Map.entry("product_key", "shares:ordinary"),
                Map.entry("fund_name", "Shares"),
                Map.entry("product_code", "ORDINARY"),
                Map.entry("product_name", "Ordinary shares"),
                Map.entry("tenant_id", "tenant-1"),
                Map.entry("tenant_name", "One SACCO"),
                Map.entry("sacco_code", "ONE"),
                Map.entry("payment_mode", "mobile_money"),
                Map.entry("payment_line", "mtn"),
                Map.entry("reference", "TXN-001"),
                Map.entry("provider_reference", "PROVIDER-001"),
                Map.entry("fund_code", "shares"),
                Map.entry("revenue_source", "subscription"));
        when(row.getString(anyString())).thenAnswer(invocation -> strings.get(invocation.getArgument(0)));
        when(row.getLong("cash_count")).thenReturn(1L);
        when(row.getLong("mobile_count")).thenReturn(2L);
        when(row.getLong("deposit_count")).thenReturn(1L);
        when(row.getBigDecimal("cash_amount")).thenReturn(new BigDecimal("5000"));
        when(row.getBigDecimal("mobile_amount")).thenReturn(new BigDecimal("10000"));
        when(row.getBigDecimal("amount")).thenReturn(new BigDecimal("5000"));
        when(row.getTimestamp("posted_at")).thenReturn(Timestamp.from(Instant.parse("2026-01-15T10:00:00Z")));
        return row;
    }
}
