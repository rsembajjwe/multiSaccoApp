package com.methaltech.sacco.finance;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.member.MemberFundBalanceService;
import com.methaltech.sacco.member.MemberRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
@Slf4j
public class PrepaidSharePostingJob {
    private static final int BATCH_SIZE = 500;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final MemberRepository members;
    private final FinancialTransactionRepository financialTransactions;
    private final MemberFundBalanceService fundBalances;
    private final AccountingPeriodService periods;
    private final AuditService audit;

    @Scheduled(cron = "5 * * * * *", zone = "Africa/Kampala")
    public void postDueShares() {
        postSeparately(dueShares(null, null));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void catchUpOnStartup() {
        try {
            postDueShares();
        } catch (RuntimeException error) {
            log.error("Could not run the prepaid-share startup catch-up", error);
        }
    }

    public void catchUpMember(String tenantId, String memberId) {
        while (true) {
            List<DueShare> due = dueShares(tenantId, memberId);
            int posted = postSeparately(due);
            if (due.size() < BATCH_SIZE || posted == 0) return;
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int postDueSharesNow(String tenantId, String memberId) {
        int posted = 0;
        while (true) {
            List<DueShare> due = dueShares(tenantId, memberId);
            int batchPosted = 0;
            for (DueShare share : due) {
                if (post(share)) batchPosted++;
            }
            posted += batchPosted;
            if (due.size() < BATCH_SIZE || batchPosted == 0) return posted;
        }
    }

    private List<DueShare> dueShares(String tenantId, String memberId) {
        String scope = tenantId == null ? "" : " AND s.tenant_id = ? AND s.member_id = ?";
        String sql = """
                SELECT s.tenant_id, s.member_id, s.purchase_day, s.slot, s.purpose, s.amount,
                    s.transaction_reference, s.received_by, s.source_channel
                FROM sacco_prepaid_share_slots s JOIN members m ON m.id = s.member_id AND m.tenant_id = s.tenant_id
                WHERE s.posted_transaction_id IS NULL AND s.reversed_at IS NULL
                  AND s.purchase_day <= ? AND m.status = 'active'
                """ + scope + " ORDER BY s.purchase_day, s.tenant_id, s.member_id, s.slot LIMIT " + BATCH_SIZE;
        var mapper = (org.springframework.jdbc.core.RowMapper<DueShare>) (row, index) ->
                new DueShare(row.getString(1), row.getString(2), row.getObject(3, LocalDate.class),
                        row.getInt(4), row.getString(5), row.getBigDecimal(6), row.getString(7),
                        row.getString(8), row.getString(9));
        return tenantId == null
                ? jdbc.query(sql, mapper, SharePurchaseService.today())
                : jdbc.query(sql, mapper, SharePurchaseService.today(), tenantId, memberId);
    }

    private int postSeparately(List<DueShare> due) {
        int posted = 0;
        for (var share : due) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> post(share)))) posted++;
            } catch (RuntimeException error) {
                log.error("Could not post prepaid share {}", share.reference(), error);
            }
        }
        return posted;
    }

    private boolean post(DueShare share) {
        var member = members.lockWithdrawalMember(share.memberId(), share.tenantId()).orElse(null);
        if (!FinancialTransactionController.isActiveForPosting(member)
                || periods.isClosed(share.tenantId(), Instant.now())) return false;
        var transaction = new FinancialTransaction("txn_" + UUID.randomUUID(), share.tenantId(), member.getBranchId(),
                member.getId(), share.purpose(), share.channel(), share.amount(), share.reference(),
                "Funded share for " + share.day(), share.receivedBy());
        int claimed = jdbc.update("""
                UPDATE sacco_prepaid_share_slots SET posted_transaction_id = ?
                WHERE tenant_id = ? AND member_id = ? AND purchase_day = ? AND slot = ?
                  AND posted_transaction_id IS NULL AND reversed_at IS NULL
                """, transaction.getId(), share.tenantId(), share.memberId(), share.day(), share.slot());
        if (claimed != 1) return false;
        transaction.recordSharePurchaseSlot(share.day(), share.slot());
        transaction.post(null);
        member.applyPostedTransaction("share_purchase", share.amount());
        members.save(member);
        fundBalances.applyPosted(share.tenantId(), member.getId(), share.purpose(), share.amount());
        financialTransactions.save(transaction);
        audit.record(share.tenantId(), null, "Posted funded share for " + share.day(),
                "financial_transaction", transaction.getId(), null);
        return true;
    }

    private record DueShare(String tenantId, String memberId, LocalDate day, int slot, String purpose,
            BigDecimal amount, String reference, String receivedBy, String channel) {}
}
