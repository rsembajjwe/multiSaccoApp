package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import tools.jackson.databind.ObjectMapper;

class SplitCashDepositServiceTest {

    @Test
    void portalAllocationJsonDeserializesIntoTheControllerRequest() throws Exception {
        var request = new ObjectMapper().readValue("""
                {
                  "memberId": "member",
                  "amount": "100.00",
                  "allocations": [
                    {"target": "product:savings", "amount": "100.00"}
                  ]
                }
                """, FinancialTransactionController.SplitCashDepositRequest.class);

        assertEquals(new BigDecimal("100.00"), request.amount());
        assertFalse(request.includeShareSelected());
        assertEquals(new BigDecimal("100.00"), request.allocations().get(0).amount());
    }

    @Test
    void showsEveryConfiguredProductAndOnlyEnablesValidCollectionTargets() {
        Fixture fixture = fixture();

        var options = fixture.service.options("tenant", "member").products();

        assertEquals(4, options.size());
        assertTrue(option(options, "product:savings").eligible());
        assertTrue(option(options, "product:shares").eligible());
        assertFalse(option(options, "product:welfare").eligible());
        assertEquals("This product is inactive.", option(options, "product:welfare").unavailableReason());
        assertTrue(option(options, "loan:loan-1").eligible());
        assertEquals(new BigDecimal("40000.00"), option(options, "loan:loan-1").maximumAmount());
    }

    @Test
    void distinguishesMultipleLoansWithShortCodesInsteadOfInternalIds() {
        var products = mock(FinancialProductRepository.class);
        var loans = mock(LoanRepository.class);
        var shares = mock(SharePurchaseService.class);
        when(products.findByTenantIdOrderByProductTypeAscCodeAsc("tenant")).thenReturn(List.of(
                product("loan-product", "loan", "DEVELOPMENT", "development_loan", "Development Loan", "active")));
        Loan first = loan("loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b");
        Loan second = loan("loan_12345678-abcd-4c2f-bd89-abcdef123456");
        when(loans.findByTenantIdAndMemberIdOrderByCreatedAtAsc("tenant", "member"))
                .thenReturn(List.of(first, second));

        var service = new SplitCashDepositService(mock(JdbcTemplate.class), products, loans, shares);
        var options = service.options("tenant", "member").products();

        assertEquals("Development Loan · LN-006DD51A2B",
                option(options, "loan:" + first.getId()).name());
        assertEquals("Development Loan · LN-1234523456",
                option(options, "loan:" + second.getId()).name());
    }

    @Test
    void validatesExactTotalsLoanBalanceAndCompositeShareDates() {
        Fixture fixture = fixture();
        LocalDate today = LocalDate.of(2026, 12, 16);
        when(fixture.shares.quoteCompositeDeposits(eq("tenant"), eq("member"), anyList()))
                .thenReturn(List.of(new SharePurchaseService.DepositQuote(
                        today,
                        "ordinary_shares_contribution",
                        new BigDecimal("10000.00"),
                        new BigDecimal("5000.00"),
                        2,
                        List.of(
                                new SharePurchaseService.DepositSlot(today),
                                new SharePurchaseService.DepositSlot(today.plusDays(1))),
                        "a".repeat(64))));

        var quote = fixture.service.quote(
                "tenant",
                "member",
                new BigDecimal("20000.00"),
                List.of(
                        new SplitCashDepositService.AllocationRequest("product:savings", new BigDecimal("6000.00")),
                        new SplitCashDepositService.AllocationRequest("product:shares", new BigDecimal("10000.00")),
                        new SplitCashDepositService.AllocationRequest("loan:loan-1", new BigDecimal("4000.00"))));

        assertEquals(new BigDecimal("20000.00"), quote.allocated());
        assertEquals(BigDecimal.ZERO, quote.unallocated());
        assertEquals(64, quote.quoteToken().length());
        var share = quote.allocations().stream().filter(line -> "shares".equals(line.category())).findFirst().orElseThrow();
        assertEquals(List.of(today, today.plusDays(1)),
                share.shareSlots().stream().map(SplitCashDepositService.Slot::date).toList());

        assertThrows(SplitCashDepositService.AllocationException.class, () -> fixture.service.quote(
                "tenant", "member", new BigDecimal("20000.00"), List.of(
                        new SplitCashDepositService.AllocationRequest("product:savings", new BigDecimal("5000.00")))));
        assertThrows(SplitCashDepositService.AllocationException.class, () -> fixture.service.quote(
                "tenant", "member", new BigDecimal("50000.00"), List.of(
                        new SplitCashDepositService.AllocationRequest("loan:loan-1", new BigDecimal("50000.00")))));
        SplitCashDepositService.AllocationException belowMinimum = assertThrows(
                SplitCashDepositService.AllocationException.class,
                () -> fixture.service.quote(
                        "tenant", "member", new BigDecimal("499.00"), List.of(
                                new SplitCashDepositService.AllocationRequest("loan:loan-1", new BigDecimal("499.00")))));
        assertEquals("Loan repayment must be at least UGX 500.", belowMinimum.getReason());
        assertThrows(SplitCashDepositService.AllocationException.class, () -> fixture.service.quote(
                "tenant", "member", new BigDecimal("1000.00"), List.of(
                        new SplitCashDepositService.AllocationRequest("product:welfare", new BigDecimal("1000.00")))));
    }

    @Test
    void receiptRetryMustMatchTheOriginalAllocationFingerprint() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("""
                    CREATE TABLE sacco_split_cash_receipts (
                        tenant_id varchar(80) not null,
                        reference varchar(50) not null,
                        member_id varchar(80) not null,
                        amount numeric(18,2) not null,
                        include_share boolean not null,
                        allocation_fingerprint varchar(64),
                        created_at timestamp with time zone default current_timestamp not null,
                        reversed_at timestamp with time zone,
                        reversed_by varchar(80),
                        reversal_reason varchar(240),
                        primary key (tenant_id, reference))
                    """);
            var service = new SplitCashDepositService(
                    jdbc,
                    mock(FinancialProductRepository.class),
                    mock(LoanRepository.class),
                    mock(SharePurchaseService.class));
            var quote = new SplitCashDepositService.Quote(
                    new BigDecimal("10000.00"),
                    new BigDecimal("10000.00"),
                    BigDecimal.ZERO,
                    List.of(new SplitCashDepositService.Allocation(
                            "product:savings", "savings", null, "savings_deposit", "Savings", "savings",
                            new BigDecimal("10000.00"), null, null, List.of())),
                    "b".repeat(64));

            jdbc.update("""
                    INSERT INTO sacco_split_cash_receipts
                        (tenant_id, reference, member_id, amount, include_share, allocation_fingerprint)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, "tenant", "SPLIT-0123456789ABCDEF", "member", quote.amount(), false, quote.quoteToken());
            assertTrue(service.receiptExists(
                    "tenant", "SPLIT-0123456789ABCDEF", "member", new BigDecimal("10000.00"), "b".repeat(64)));
            assertThrows(SplitCashDepositService.AllocationException.class, () -> service.receiptExists(
                    "tenant", "SPLIT-0123456789ABCDEF", "member", new BigDecimal("10000.00"), "c".repeat(64)));
            assertEquals("SPLIT-0123456789ABCDEF",
                    service.parentReceiptReference("tenant", "SPLIT-0123456789ABCDEF-A1"));
            jdbc.update("""
                    INSERT INTO sacco_split_cash_receipts
                        (tenant_id, reference, member_id, amount, include_share, allocation_fingerprint)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, "tenant", "SPL-7K4M2P9Q6T", "member", quote.amount(), false, quote.quoteToken());
            assertEquals("SPL-7K4M2P9Q6T",
                    service.parentReceiptReference("tenant", "SPL-7K4M2P9Q6T-A2"));
            jdbc.update("""
                    UPDATE sacco_split_cash_receipts
                    SET reversed_at = current_timestamp, reversed_by = 'treasurer', reversal_reason = 'Duplicate receipt'
                    WHERE tenant_id = 'tenant' AND reference = 'SPLIT-0123456789ABCDEF'
                    """);
            assertThrows(SplitCashDepositService.AllocationException.class, () -> service.receiptExists(
                    "tenant", "SPLIT-0123456789ABCDEF", "member", new BigDecimal("10000.00"), "b".repeat(64)));
        } finally {
            database.shutdown();
        }
    }

    @Test
    void marksTheReceiptAndAllScheduledShareSlotsReversedWithoutDeletingThem() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("""
                    CREATE TABLE sacco_split_cash_receipts (
                        tenant_id varchar(80) not null,
                        reference varchar(50) not null,
                        member_id varchar(80) not null,
                        amount numeric(18,2) not null,
                        include_share boolean not null,
                        allocation_fingerprint varchar(64),
                        created_at timestamp with time zone default current_timestamp not null,
                        reversed_at timestamp with time zone,
                        reversed_by varchar(80),
                        reversal_reason varchar(240),
                        primary key (tenant_id, reference))
                    """);
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots (
                        tenant_id varchar(80) not null,
                        receipt_reference varchar(120) not null,
                        member_id varchar(80) not null,
                        purchase_day date not null,
                        slot integer not null,
                        purpose varchar(100) not null,
                        amount numeric(18,2) not null,
                        transaction_reference varchar(80) not null,
                        received_by varchar(80) not null,
                        posted_transaction_id varchar(80),
                        reversed_at timestamp with time zone,
                        reversed_by varchar(80),
                        reversal_reason varchar(240),
                        primary key (tenant_id, member_id, purchase_day, slot))
                    """);
            jdbc.update("""
                    INSERT INTO sacco_split_cash_receipts
                        (tenant_id, reference, member_id, amount, include_share, allocation_fingerprint)
                    VALUES ('tenant', 'SPLIT-1122334455667788', 'member', 10000, true, ?)
                    """, "d".repeat(64));
            jdbc.update("""
                    INSERT INTO sacco_prepaid_share_slots
                        (tenant_id, receipt_reference, member_id, purchase_day, slot, purpose, amount,
                         transaction_reference, received_by, posted_transaction_id)
                    VALUES
                        ('tenant', 'SPLIT-1122334455667788', 'member', DATE '2026-12-16', 1,
                         'share_purchase', 5000, 'SPLIT-1122334455667788-S1', 'treasurer', 'txn-1'),
                        ('tenant', 'SPLIT-1122334455667788', 'member', DATE '2026-12-17', 1,
                         'share_purchase', 5000, 'SPLIT-1122334455667788-S2', 'treasurer', NULL)
                    """);
            var service = new SplitCashDepositService(
                    jdbc,
                    mock(FinancialProductRepository.class),
                    mock(LoanRepository.class),
                    mock(SharePurchaseService.class));

            assertNotNull(service.lockReceipt("tenant", "SPLIT-1122334455667788"));
            assertEquals(2, service.lockShareSlots("tenant", "SPLIT-1122334455667788").size());
            service.markReversed("tenant", "SPLIT-1122334455667788", "treasurer",
                    "Incorrect allocation", java.time.Instant.parse("2026-12-16T09:00:00Z"));

            var summary = service.receipts("tenant", "member").get(0);
            assertEquals("reversed", summary.status());
            assertEquals("Incorrect allocation", summary.reversalReason());
            assertEquals(2, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM sacco_prepaid_share_slots
                    WHERE tenant_id = 'tenant' AND receipt_reference = 'SPLIT-1122334455667788'
                      AND reversed_at IS NOT NULL
                    """, Integer.class));
        } finally {
            database.shutdown();
        }
    }

    private static SplitCashDepositService.Option option(
            List<SplitCashDepositService.Option> options,
            String target) {
        return options.stream().filter(option -> target.equals(option.target())).findFirst().orElseThrow();
    }

    private static Fixture fixture() {
        var products = mock(FinancialProductRepository.class);
        var loans = mock(LoanRepository.class);
        var shares = mock(SharePurchaseService.class);
        when(shares.price("tenant")).thenReturn(new BigDecimal("5000.00"));
        when(products.findByTenantIdOrderByProductTypeAscCodeAsc("tenant")).thenReturn(List.of(
                product("savings", "savings", "SAVINGS", "member_savings", "Member Savings", "active"),
                product("shares", "shares", "SHARES", "ordinary_shares", "Ordinary Shares", "active"),
                product("welfare", "welfare", "WELFARE", "welfare", "Welfare", "inactive"),
                product("loan-product", "loan", "DEVELOPMENT", "development_loan", "Development Loan", "active")));
        Loan loan = mock(Loan.class);
        when(loan.getId()).thenReturn("loan-1");
        when(loan.getTenantId()).thenReturn("tenant");
        when(loan.getMemberId()).thenReturn("member");
        when(loan.getProduct()).thenReturn("development_loan");
        when(loan.getBalance()).thenReturn(new BigDecimal("40000.00"));
        when(loan.getStatus()).thenReturn("active");
        when(loan.getStage()).thenReturn("Repayment");
        when(loans.findByTenantIdAndMemberIdOrderByCreatedAtAsc("tenant", "member")).thenReturn(List.of(loan));
        return new Fixture(new SplitCashDepositService(mock(JdbcTemplate.class), products, loans, shares), shares);
    }

    private static FinancialProduct product(
            String id,
            String type,
            String code,
            String ledgerCode,
            String name,
            String status) {
        var product = new FinancialProduct(
                id,
                "tenant",
                type,
                code,
                ledgerCode,
                name,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "chair");
        product.update(null, null, null, null, status);
        assertNotNull(product.getId());
        return product;
    }

    private static Loan loan(String id) {
        Loan loan = mock(Loan.class);
        when(loan.getId()).thenReturn(id);
        when(loan.getTenantId()).thenReturn("tenant");
        when(loan.getMemberId()).thenReturn("member");
        when(loan.getProduct()).thenReturn("development_loan");
        when(loan.getBalance()).thenReturn(new BigDecimal("40000.00"));
        when(loan.getStatus()).thenReturn("active");
        when(loan.getStage()).thenReturn("Repayment");
        return loan;
    }

    private record Fixture(SplitCashDepositService service, SharePurchaseService shares) {}
}
