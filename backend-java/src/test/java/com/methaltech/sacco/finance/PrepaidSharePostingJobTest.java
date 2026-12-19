package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberFundBalanceService;
import com.methaltech.sacco.member.MemberRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

class PrepaidSharePostingJobTest {
    @Test
    void postsOnlyDueSlotsAndRetriesWithoutASecondCredit() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE members (id varchar, tenant_id varchar, status varchar)");
            jdbc.execute("""
                    CREATE TABLE sacco_prepaid_share_slots (tenant_id varchar, member_id varchar, purchase_day date,
                        slot int, purpose varchar, amount numeric(18,2), transaction_reference varchar,
                        received_by varchar, posted_transaction_id varchar, source_channel varchar,
                        reversed_at timestamp with time zone)
                    """);
            var today = SharePurchaseService.today();
            jdbc.update("INSERT INTO members VALUES ('member', 'tenant', 'active')");
            insert(jdbc, today, "receipt-S1");
            insert(jdbc, today.plusDays(1), "receipt-S2");
            var member = mock(Member.class);
            when(member.getId()).thenReturn("member");
            when(member.getStatus()).thenReturn("active");
            var members = mock(MemberRepository.class);
            when(members.lockWithdrawalMember("member", "tenant")).thenReturn(Optional.of(member));
            var posted = mock(FinancialTransactionRepository.class);
            var balances = mock(MemberFundBalanceService.class);
            var periods = mock(AccountingPeriodService.class);
            when(periods.isClosed(any(), any(java.time.Instant.class))).thenReturn(true, false);
            var job = new PrepaidSharePostingJob(jdbc, new TransactionTemplate(new DataSourceTransactionManager(database)),
                    members, posted, balances, periods, mock(AuditService.class));

            job.postDueShares();
            job.postDueShares();
            job.postDueShares();

            var transaction = ArgumentCaptor.forClass(FinancialTransaction.class);
            verify(posted, times(1)).save(transaction.capture());
            assertEquals(today, transaction.getValue().getSharePurchaseDay());
            assertEquals("receipt-S1", transaction.getValue().getReference());
            verify(balances, times(1)).applyPosted("tenant", "member", "share_purchase", new BigDecimal("5000.00"));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM sacco_prepaid_share_slots WHERE posted_transaction_id IS NULL",
                    Integer.class));
        } finally {
            database.shutdown();
        }
    }

    private static void insert(JdbcTemplate jdbc, LocalDate day, String reference) {
        jdbc.update("""
                INSERT INTO sacco_prepaid_share_slots
                    (tenant_id, member_id, purchase_day, slot, purpose, amount, transaction_reference,
                     received_by, posted_transaction_id, source_channel)
                VALUES ('tenant', 'member', ?, 1, 'share_purchase', 5000, ?, 'maker', NULL, 'cash')
                """,
                day, reference);
    }
}
