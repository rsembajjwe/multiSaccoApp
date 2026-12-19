package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.member.Member;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class SharePurchaseServiceTest {
    @Test
    void registerCountsPostedPurchasesAndReversalsAndRetainsEarlierUncountedValue() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE members (id varchar, tenant_id varchar, shares_balance numeric(18,2))");
            jdbc.execute("CREATE TABLE tenant_share_settings (tenant_id varchar, unit_price numeric(18,2))");
            jdbc.execute("""
                    CREATE TABLE financial_transactions (id varchar, tenant_id varchar, member_id varchar,
                       share_purchase_day date, status varchar, posted_at timestamp with time zone,
                       reference varchar, amount numeric(18,2), original_transaction_id varchar, type varchar)
                    """);
            jdbc.execute("CREATE TABLE member_fund_balances (tenant_id varchar, member_id varchar, fund_code varchar, balance numeric(18,2))");
            jdbc.execute("""
                    CREATE TABLE member_share_openings (tenant_id varchar, member_id varchar, effective_on date,
                       source_reference varchar, amount numeric(18,2), unit_price numeric(18,2), units bigint,
                       product_code varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots (tenant_id varchar, member_id varchar, purchase_day date,
                       purpose varchar, posted_transaction_id varchar, reversed_at timestamp with time zone)
                    """);
            jdbc.update("INSERT INTO members VALUES ('member', 'sacco', 2750)");
            jdbc.update("""
                    INSERT INTO member_fund_balances VALUES
                    ('sacco', 'member', 'shares', 2000), ('sacco', 'member', 'premium', 750),
                    ('sacco', 'member', 'savings', 10000), ('other', 'member', 'premium', 9000)
                    """);
            jdbc.update("INSERT INTO tenant_share_settings VALUES ('sacco', 750)");
            jdbc.update("""
                    INSERT INTO financial_transactions VALUES
                    ('one', 'sacco', 'member', '2026-11-30', 'posted', '2026-11-30 12:00+00', 'ONE', 500, null, 'share_purchase'),
                    ('two', 'sacco', 'member', '2026-12-01', 'posted', '2026-12-01 12:00+00', 'TWO', 500, null, 'share_purchase'),
                    ('rev', 'sacco', 'member', null, 'posted', '2026-12-02 12:00+00', 'REV', 500, 'one', 'reversal'),
                    ('premium', 'sacco', 'member', '2026-12-03', 'posted', '2026-12-03 12:00+00', 'PREMIUM', 750, null, 'premium_contribution'),
                    ('pending', 'sacco', 'member', '2026-12-04', 'pending_approval', null, 'PENDING', 750, null, 'share_purchase'),
                    ('legacy', 'sacco', 'member', null, 'posted', '2026-12-03 12:00+00', 'LEGACY', 1500, null, 'share_purchase')
                    """);
            jdbc.update("""
                    INSERT INTO sacco_prepaid_share_slots
                        (tenant_id, member_id, purchase_day, purpose, posted_transaction_id) VALUES
                    ('sacco', 'member', '2026-12-05', 'share_purchase', null),
                    ('sacco', 'member', '2026-12-06', 'premium_contribution', null),
                    ('sacco', 'member', '2026-12-07', 'share_purchase', 'already-posted'),
                    ('other', 'member', '2026-12-08', 'share_purchase', null)
                    """);
            var member = mock(Member.class);
            when(member.getTenantId()).thenReturn("sacco");
            when(member.getId()).thenReturn("member");
            var products = mock(FinancialProductSourceService.class);
            when(products.fundProducts("sacco")).thenReturn(Map.of(
                    "premium", new FinancialProductSourceService.FundProduct("Premium Shares", "shares"),
                    "savings", new FinancialProductSourceService.FundProduct("Savings", "savings")));
            var service = new SharePurchaseService(jdbc, products);
            var month = YearMonth.of(2026, 12);
            var result = service.register(member, month);
            assertEquals(2, result.shareCount());
            assertEquals(1, result.openingShares());
            assertEquals(2, result.bought());
            assertEquals(1, result.reversed());
            assertEquals(2, result.closingShares());
            assertEquals(new BigDecimal("2750.00"), result.balance());
            assertEquals(new BigDecimal("1500.00"), result.legacyValue());
            assertEquals(new BigDecimal("750.00"), result.unitPrice());
            assertEquals(0, result.openingDated());
            assertEquals(List.of(), result.openingDays());
            assertEquals(List.of("2026-11", "2026-12"), result.calendarMonths());
            assertEquals(java.util.List.of(java.time.LocalDate.of(2026, 12, 5), java.time.LocalDate.of(2026, 12, 6)),
                    result.scheduledDays().stream().map(SharePurchaseService.ScheduledShareDay::date).toList());
            var premium = service.register(member, month, "premium");
            assertEquals(1, premium.shareCount());
            assertEquals(0, premium.reversed());
            assertEquals("PREMIUM", premium.entries().get(0).reference());
            assertEquals("Premium Shares", premium.entries().get(0).productName());
            assertEquals(new BigDecimal("750.00"), premium.balance());
            assertEquals(java.util.List.of(java.time.LocalDate.of(2026, 12, 6)),
                    premium.scheduledDays().stream().map(SharePurchaseService.ScheduledShareDay::date).toList());
            var ordinary = service.register(member, month, "shares");
            assertEquals(1, ordinary.shareCount());
            assertEquals(1, ordinary.reversed());
            assertEquals(new BigDecimal("2000.00"), ordinary.balance());
            assertEquals(java.util.List.of(java.time.LocalDate.of(2026, 12, 5)),
                    ordinary.scheduledDays().stream().map(SharePurchaseService.ScheduledShareDay::date).toList());
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> service.register(member, month, "savings"));
            jdbc.update("""
                    INSERT INTO member_share_openings VALUES
                        ('sacco', 'member', '2026-11-10', 'OPENING-REF', 1500, 500, 3, 'shares'),
                        ('other', 'member', '2026-11-10', 'OTHER-OPENING', 5000, 500, 10, 'shares')
                    """);
            var reconciled = service.register(member, month, "shares");
            assertEquals(4, reconciled.shareCount());
            assertEquals(4, reconciled.openingShares());
            assertEquals(4, reconciled.closingShares());
            assertEquals(1, reconciled.bought());
            assertEquals(1, reconciled.reversed());
            assertEquals(2, reconciled.entries().size());
            assertEquals(0, reconciled.legacyValue().signum());
            var november = service.register(member, YearMonth.of(2026, 11), "shares");
            assertEquals(0, november.openingShares());
            assertEquals(3, november.openingDated());
            assertEquals(4, november.closingShares());
            assertEquals(1, november.entries().size());
            assertEquals(java.util.List.of(
                    java.time.LocalDate.of(2026, 11, 10),
                    java.time.LocalDate.of(2026, 11, 11),
                    java.time.LocalDate.of(2026, 11, 12)),
                    november.openingDays().stream().map(SharePurchaseService.OpeningShareDay::date).toList());
            assertEquals(java.util.List.of(1L, 2L, 3L),
                    november.openingDays().stream().map(SharePurchaseService.OpeningShareDay::sequence).toList());
            assertEquals(1, november.purchaseDays().size());
            assertEquals(java.time.LocalDate.of(2026, 11, 30), november.purchaseDays().get(0).date());
            assertEquals(true, november.purchaseDays().get(0).reversed());
            assertEquals(1, premium.purchaseDays().size());
        } finally {
            database.shutdown();
        }
    }

    @Test
    void datesOpeningSharesInsideCalendarsAcrossMonthsAndSkipsOccupiedDays() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE members (id varchar, tenant_id varchar, shares_balance numeric(18,2))");
            jdbc.execute("CREATE TABLE tenant_share_settings (tenant_id varchar, unit_price numeric(18,2))");
            jdbc.execute("""
                    CREATE TABLE financial_transactions (id varchar, tenant_id varchar, member_id varchar,
                       share_purchase_day date, status varchar, posted_at timestamp with time zone,
                       reference varchar, amount numeric(18,2), original_transaction_id varchar, type varchar)
                    """);
            jdbc.execute("CREATE TABLE member_fund_balances (tenant_id varchar, member_id varchar, fund_code varchar, balance numeric(18,2))");
            jdbc.execute("""
                    CREATE TABLE member_share_openings (tenant_id varchar, member_id varchar, effective_on date,
                       source_reference varchar, amount numeric(18,2), unit_price numeric(18,2), units bigint,
                       product_code varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots (tenant_id varchar, member_id varchar, purchase_day date,
                       purpose varchar, posted_transaction_id varchar, reversed_at timestamp with time zone)
                    """);
            jdbc.update("INSERT INTO members VALUES ('member', 'sacco', 135000)");
            jdbc.update("INSERT INTO tenant_share_settings VALUES ('sacco', 5000)");
            jdbc.update("""
                    INSERT INTO financial_transactions VALUES
                    ('posted', 'sacco', 'member', '2026-12-21', 'posted', '2026-12-21 12:00+00',
                        'POSTED-SHARE', 5000, null, 'share_purchase')
                    """);
            jdbc.update("""
                    INSERT INTO sacco_prepaid_share_slots
                        (tenant_id, member_id, purchase_day, purpose, posted_transaction_id) VALUES
                    ('sacco', 'member', '2026-12-22', 'share_purchase', null)
                    """);
            jdbc.update("""
                    INSERT INTO member_share_openings VALUES
                    ('sacco', 'member', '2026-12-20', 'OPENING-26', 130000, 5000, 26, 'shares')
                    """);
            var member = mock(Member.class);
            when(member.getTenantId()).thenReturn("sacco");
            when(member.getId()).thenReturn("member");
            var products = mock(FinancialProductSourceService.class);
            when(products.fundProducts("sacco")).thenReturn(Map.of());
            var service = new SharePurchaseService(jdbc, products);

            var december = service.register(member, YearMonth.of(2026, 12));
            assertEquals(0, december.openingShares());
            assertEquals(10, december.openingDated());
            assertEquals(java.time.LocalDate.of(2026, 12, 20), december.openingDays().get(0).date());
            assertEquals(java.time.LocalDate.of(2026, 12, 23), december.openingDays().get(1).date());
            assertEquals(java.time.LocalDate.of(2026, 12, 31), december.openingDays().get(9).date());
            assertEquals(11, december.closingShares());
            assertEquals(List.of("2026-12", "2027-01"), december.calendarMonths());

            var january = service.register(member, YearMonth.of(2027, 1));
            assertEquals(11, january.openingShares());
            assertEquals(16, january.openingDated());
            assertEquals(java.time.LocalDate.of(2027, 1, 1), january.openingDays().get(0).date());
            assertEquals(java.time.LocalDate.of(2027, 1, 16), january.openingDays().get(15).date());
            assertEquals(27, january.closingShares());
            assertEquals("OPENING-26", january.openingDays().get(0).reference());
            assertEquals(new BigDecimal("5000.00"), january.openingDays().get(0).amount());
        } finally {
            database.shutdown();
        }
    }

    @Test
    void requiresOneShareAtTheConfiguredPriceAcrossShareProductsAndPaymentChannels() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE members (id varchar PRIMARY KEY, tenant_id varchar)");
            jdbc.execute("CREATE TABLE tenant_share_settings (tenant_id varchar PRIMARY KEY, unit_price numeric(18,2))");
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots (tenant_id varchar, member_id varchar,
                        purchase_day date, reversed_at timestamp with time zone)
                    """);
            jdbc.execute("""
                    CREATE TABLE financial_transactions (tenant_id varchar, member_id varchar,
                       share_purchase_day date, status varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE mobile_money_payment_requests (tenant_id varchar, member_id varchar,
                       share_purchase_day date, status varchar)
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_share_deposit_receipts (tenant_id varchar, reference varchar,
                       member_id varchar, purpose varchar, amount numeric(18,2), unit_price numeric(18,2),
                       share_units integer, first_purchase_day date, last_purchase_day date, channel varchar,
                       payment_request_id varchar, PRIMARY KEY (tenant_id, reference))
                    """);
            jdbc.update("INSERT INTO members VALUES ('member', 'sacco'), ('other', 'sacco')");
            var products = mock(FinancialProductSourceService.class);
            when(products.sourceTransactionType("sacco", "share_purchase")).thenReturn("share_purchase");
            when(products.sourceTransactionType("sacco", "special_contribution")).thenReturn("share_purchase");
            when(products.sourceTransactionType("sacco", "savings_deposit")).thenReturn("savings_deposit");
            var shares = new SharePurchaseService(jdbc, products);
            BigDecimal price = new BigDecimal("500.00");
            assertNull(shares.reserve("sacco", "member", "savings_deposit", price));
            assertEquals(HttpStatus.CONFLICT, assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.reserve("sacco", "member", "share_purchase", price)).getStatusCode());
            jdbc.update("INSERT INTO tenant_share_settings VALUES ('sacco', 500)");
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.reserve("sacco", "member", "share_purchase", price.multiply(BigDecimal.valueOf(2)))).getStatusCode());

            var day = shares.reserve("sacco", "member", "special_contribution", price);
            jdbc.update("INSERT INTO mobile_money_payment_requests VALUES ('sacco', 'member', ?, 'pending_provider_callback')", day);
            assertEquals(HttpStatus.CONFLICT, assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.reserve("sacco", "member", "share_purchase", price)).getStatusCode());
            jdbc.update("UPDATE mobile_money_payment_requests SET status = 'failed'");
            assertEquals(day, shares.reserve("sacco", "member", "share_purchase", price));
            jdbc.update("INSERT INTO financial_transactions VALUES ('sacco', 'member', ?, 'posted')", day);
            assertEquals(HttpStatus.CONFLICT, assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.reserve("sacco", "member", "special_contribution", price)).getStatusCode());
            assertNotNull(shares.reserve("sacco", "other", "share_purchase", price));

            jdbc.update("""
                    INSERT INTO sacco_prepaid_share_slots (tenant_id, member_id, purchase_day)
                    VALUES ('sacco', 'other', ?)
                    """, SharePurchaseService.today());
            var quote = shares.quoteDeposit("sacco", "other", "special_contribution", new BigDecimal("1000.00"));
            assertEquals(2, quote.shareUnits());
            assertEquals(price, quote.unitPrice());
            assertEquals(List.of(SharePurchaseService.today().plusDays(1), SharePurchaseService.today().plusDays(2)),
                    quote.slots().stream().map(SharePurchaseService.DepositSlot::date).toList());
            assertEquals(64, quote.quoteToken().length());
            assertEquals(quote.quoteToken(), shares.quoteDeposit("sacco", "other", "special_contribution",
                    new BigDecimal("1000.0")).quoteToken());
            var composite = shares.quoteCompositeDeposits("sacco", "other", List.of(
                    new SharePurchaseService.DepositAllocation(
                            "special_contribution", new BigDecimal("1000.00")),
                    new SharePurchaseService.DepositAllocation(
                            "share_purchase", new BigDecimal("500.00"))));
            assertEquals(List.of(
                            SharePurchaseService.today().plusDays(1),
                            SharePurchaseService.today().plusDays(2),
                            SharePurchaseService.today().plusDays(3)),
                    composite.stream()
                            .flatMap(item -> item.slots().stream())
                            .map(SharePurchaseService.DepositSlot::date)
                            .toList());
            assertEquals(HttpStatus.BAD_REQUEST,
                    assertThrows(SharePurchaseService.PurchaseException.class,
                            () -> shares.quoteCompositeDeposits("sacco", "other", List.of(
                                    new SharePurchaseService.DepositAllocation(
                                            "special_contribution", new BigDecimal("1000000.00")),
                                    new SharePurchaseService.DepositAllocation(
                                            "share_purchase", new BigDecimal("1000000.00")))))
                            .getStatusCode());
            jdbc.update("""
                    INSERT INTO sacco_share_deposit_receipts VALUES
                    (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, "sacco", "SHARE-1234567890ABCDEF", "other", "special_contribution",
                    new BigDecimal("1000.00"), new BigDecimal("500.00"), 2,
                    quote.slots().get(0).date(), quote.slots().get(1).date(), "cash", null);
            var receipt = shares.receipt("sacco", "SHARE-1234567890ABCDEF", "other",
                    "special_contribution", new BigDecimal("1000.0"), "cash");
            assertNotNull(receipt);
            assertEquals(2, receipt.shareUnits());
            assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.receipt("sacco", "SHARE-1234567890ABCDEF", "member",
                            "special_contribution", new BigDecimal("1000.00"), "cash"));
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(SharePurchaseService.PurchaseException.class,
                    () -> shares.quoteDeposit("sacco", "other", "share_purchase", new BigDecimal("750.00")))
                    .getStatusCode());
        } finally {
            database.shutdown();
        }
    }
}
