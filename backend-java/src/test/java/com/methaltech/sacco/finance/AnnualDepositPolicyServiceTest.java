package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class AnnualDepositPolicyServiceTest {
    @Test
    void requiredShareIsAllocatedOnceAndEveryCentOfTheRemainderIsAssigned() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("""
                    CREATE TABLE sacco_annual_deposit_policies (
                       tenant_id varchar, policy_year int, share_required boolean, share_purpose varchar,
                       prepaid_share_price numeric(18,2), daily_share_limit int, overflow_savings_purpose varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_annual_deposit_allocations
                       (tenant_id varchar, policy_year int, purpose varchar, percentage numeric(5,2))
                    """);
            var today = SharePurchaseService.today();
            jdbc.update("""
                    INSERT INTO sacco_annual_deposit_policies (tenant_id, policy_year, share_required, share_purpose)
                    VALUES ('sacco', ?, true, 'share_purchase')
                    """, today.getYear());
            jdbc.update("INSERT INTO sacco_annual_deposit_allocations VALUES ('sacco', ?, 'savings_deposit', 50)", today.getYear());
            jdbc.update("INSERT INTO sacco_annual_deposit_allocations VALUES ('sacco', ?, 'welfare_contribution', 50)", today.getYear());
            var products = mock(FinancialProductSourceService.class);
            when(products.contributionOptions("sacco")).thenReturn(List.of(
                    new FinancialProductSourceService.ContributionOption("share_purchase", "Ordinary Shares", "shares"),
                    new FinancialProductSourceService.ContributionOption("savings_deposit", "Savings", "savings"),
                    new FinancialProductSourceService.ContributionOption("welfare_contribution", "Welfare", "welfare")));
            var shares = mock(SharePurchaseService.class);
            when(shares.price("sacco")).thenReturn(new BigDecimal("5000.00"));
            var service = new AnnualDepositPolicyService(jdbc, products, shares);
            var amount = new BigDecimal("10000.01");
            var required = service.quote("sacco", "member", amount, false);
            assertEquals("included", required.shareStatus());
            assertEquals(List.of(new BigDecimal("5000.00"), new BigDecimal("2500.01"), new BigDecimal("2500.00")),
                    required.allocations().stream().map(AnnualDepositPolicyService.Allocation::amount).toList());
            assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> service.quote("sacco", "member", new BigDecimal("1000.00"), false));

            when(shares.occupied("sacco", "member", today)).thenReturn(true);
            var occupied = service.quote("sacco", "member", amount, true);
            assertEquals("daily_limit_reached", occupied.shareStatus());
            assertEquals(List.of(new BigDecimal("5000.01"), new BigDecimal("5000.00")),
                    occupied.allocations().stream().map(AnnualDepositPolicyService.Allocation::amount).toList());
            assertNotEquals(required.quoteToken(), occupied.quoteToken());

            jdbc.update("UPDATE sacco_annual_deposit_policies SET share_required = false");
            when(shares.occupied("sacco", "member", today)).thenReturn(false);
            assertEquals("optional_not_selected", service.quote("sacco", "member", amount, false).shareStatus());
            assertEquals("included", service.quote("sacco", "member", amount, true).shareStatus());
        } finally {
            database.shutdown();
        }
    }

    @Test
    void prepaidSharesRequireAnExactMultipleAndReserveOneConsecutiveDatePerShare() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("""
                    CREATE TABLE sacco_annual_deposit_policies (
                       tenant_id varchar, policy_year int, share_required boolean, share_purpose varchar,
                       prepaid_share_price numeric(18,2), daily_share_limit int, overflow_savings_purpose varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_annual_deposit_allocations
                       (tenant_id varchar, policy_year int, purpose varchar, percentage numeric(5,2))
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots
                       (tenant_id varchar, member_id varchar, purchase_day date, slot int,
                        reversed_at timestamp with time zone)
                    """);
            jdbc.execute("""
                    CREATE TABLE financial_transactions (tenant_id varchar, member_id varchar,
                       share_purchase_day date, share_purchase_slot int, status varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE mobile_money_payment_requests (tenant_id varchar, member_id varchar,
                       share_purchase_day date, status varchar)
                    """);
            var today = SharePurchaseService.today();
            jdbc.update("""
                    INSERT INTO sacco_annual_deposit_policies VALUES
                       ('sacco', ?, true, 'share_purchase', 5000, 1, 'savings_deposit')
                    """, today.getYear());
            jdbc.update("INSERT INTO sacco_annual_deposit_allocations VALUES ('sacco', ?, 'savings_deposit', 100)",
                    today.getYear());
            var products = mock(FinancialProductSourceService.class);
            when(products.contributionOptions("sacco")).thenReturn(List.of(
                    new FinancialProductSourceService.ContributionOption("share_purchase", "Ordinary Shares", "shares"),
                    new FinancialProductSourceService.ContributionOption("savings_deposit", "Savings", "savings")));
            var shares = mock(SharePurchaseService.class);
            when(shares.price("sacco")).thenReturn(new BigDecimal("5000.00"));
            var service = new AnnualDepositPolicyService(jdbc, products, shares);

            var quote = service.quote("sacco", "member", new BigDecimal("15000.00"), false);
            assertEquals("prepaid", quote.shareStatus());
            assertEquals(List.of(today, today.plusDays(1), today.plusDays(2)),
                    quote.shareSlots().stream().map(AnnualDepositPolicyService.Slot::date).toList());
            assertEquals(List.of(), quote.allocations());
            assertEquals(new BigDecimal("5000.00"), quote.sharePrice());

            var invalid = assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> service.quote("sacco", "member", new BigDecimal("15000.01"), false));
            assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, invalid.getStatusCode());
        } finally {
            database.shutdown();
        }
    }
}
