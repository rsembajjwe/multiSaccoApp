package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.methaltech.sacco.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DepositChannelsPostgresTest extends PostgresIntegrationTest {
    @Test
    void reconcilesPostedDepositsBySaccoAndProductWithoutCountingReversalsOrProviderRetries() {
        var jdbc = new NamedParameterJdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        var sql = jdbc.getJdbcTemplate();
        sql.execute("CREATE TABLE tenants (id varchar PRIMARY KEY, name varchar, abbreviation varchar)");
        sql.execute("""
                CREATE TABLE financial_transactions (id varchar PRIMARY KEY, tenant_id varchar, branch_id varchar,
                type varchar, channel varchar, amount numeric(18,2), status varchar, reference varchar,
                posted_at timestamptz, original_transaction_id varchar)
                """);
        sql.execute("""
                CREATE TABLE financial_products (id varchar PRIMARY KEY, tenant_id varchar, ledger_code varchar,
                product_type varchar, code varchar, name varchar, status varchar)
                """);
        sql.execute("CREATE TABLE sacco_fund_types (id varchar PRIMARY KEY, tenant_id varchar, code varchar, name varchar)");
        sql.execute("""
                CREATE TABLE mobile_money_payment_requests (id varchar PRIMARY KEY, tenant_id varchar,
                external_reference varchar, provider varchar, provider_reference varchar)
                """);
        sql.execute("""
                CREATE TABLE mobile_money_callbacks (id varchar PRIMARY KEY, tenant_id varchar,
                external_reference varchar, provider varchar)
                """);
        sql.update("INSERT INTO tenants VALUES ('hoim', 'A-Z', 'HOIM'), ('other', 'Other SACCO', 'OTHER')");
        sql.update("""
                INSERT INTO sacco_fund_types VALUES ('1', 'hoim', 'savings', 'Savings'), ('2', 'other', 'savings', 'Savings')
                """);
        sql.update("""
                INSERT INTO financial_products VALUES
                ('dev', 'hoim', 'dev', 'savings', 'DEV', 'Development', 'active'),
                ('school', 'hoim', 'school', 'savings', 'SCHOOL', 'School Fees', 'active'),
                ('other-dev', 'other', 'dev', 'savings', 'DEV', 'Development', 'active')
                """);
        sql.update("""
                INSERT INTO financial_transactions VALUES
                ('1', 'hoim', 'a', 'dev_contribution', 'cash', 300000, 'posted', 'CASH-1', '2026-12-08 21:00+00', null),
                ('2', 'hoim', 'a', 'dev_contribution', 'mobile_money', 5000, 'posted', 'MM-1', '2026-12-09 10:00+00', null),
                ('3', 'hoim', 'a', 'school_contribution', 'cash', 650000, 'posted', 'CASH-2', '2026-12-09 10:00+00', null),
                ('4', 'hoim', 'a', 'dev_contribution', 'cash', 2000, 'posted', 'REV-ORIGINAL', '2026-12-09 10:00+00', null),
                ('5', 'hoim', 'a', 'reversal', 'cash', 2000, 'posted', 'REV-1', '2026-12-09 10:00+00', '4'),
                ('6', 'hoim', 'a', 'dev_contribution', 'mobile_money', 1000, 'pending_approval', 'PENDING', null, null),
                ('7', 'hoim', 'a', 'dev_contribution', 'bank', 30000, 'posted', 'BANK-1', '2026-12-09 10:00+00', null),
                ('8', 'hoim', 'a', 'dev_contribution', 'cash', 10000, 'posted', 'NEXT-DAY', '2026-12-09 21:00+00', null),
                ('9', 'other', 'b', 'dev_contribution', 'mobile_money', 8000, 'posted', 'OTHER-1', '2026-12-09 10:00+00', null)
                """);
        sql.update("""
                INSERT INTO mobile_money_payment_requests VALUES
                ('1', 'hoim', 'mm-1', 'airtel', 'OLDER-REF'),
                ('2', 'hoim', 'MM-1', 'mtn', 'PROVIDER-1'),
                ('3', 'other', 'MM-1', 'mtn', 'OTHER-REF')
                """);
        var service = new DepositReportService(jdbc);
        LocalDate date = LocalDate.of(2026, 12, 9);
        var report = service.depositChannels(date, date, "", "", 0);
        assertEquals(2, report.totalRows());
        assertEquals(2, report.products().size());
        var hoim = report.saccos().get(0);
        assertEquals("HOIM", hoim.saccoCode());
        assertEquals(2, hoim.cashCount());
        assertEquals(new BigDecimal("950000.00"), hoim.cashAmount());
        assertEquals(1, hoim.mobileCount());
        assertEquals(new BigDecimal("5000.00"), hoim.mobileAmount());
        assertEquals(new BigDecimal("8000.00"), report.saccos().get(1).mobileAmount());

        var details = service.depositChannels(date, date, "hoim", "savings:dev:development", 0);
        assertEquals(2, details.totalRows());
        assertEquals(1, details.saccos().get(0).cashCount());
        assertEquals("MM-1", details.deposits().get(0).reference());
        assertEquals("PROVIDER-1", details.deposits().get(0).providerReference());
        assertEquals("CASH-1", details.deposits().get(1).reference());
        assertEquals(0, service.depositChannels(date, date, "hoim", "", 1).deposits().size());
        assertEquals(2, service.depositChannels(date, date, "hoim", "", 1).saccos().get(0).cashCount());
    }
}
