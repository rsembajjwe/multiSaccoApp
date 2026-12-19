package com.methaltech.sacco.finance;

import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import java.math.BigDecimal;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class TreasurerOverviewService {
    private static final Set<String> OPEN_LOAN_STATUSES = Set.of("active", "overdue");

    private final MemberRepository members;
    private final LoanRepository loans;
    private final SubscriptionRepository subscriptions;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    TreasurerOverviewResponse summarize(String tenantId) {
        MemberRepository.TreasurerOverviewView memberTotals = members.summarizeForTreasurer(tenantId);
        long totalMembers = memberTotals == null ? 0 : memberTotals.getTotalMembers();
        long maleMembers = memberTotals == null ? 0 : memberTotals.getMaleMembers();
        long femaleMembers = memberTotals == null ? 0 : memberTotals.getFemaleMembers();
        long genderNotSpecified = Math.max(0, totalMembers - maleMembers - femaleMembers);
        BigDecimal loanBalance = zero(loans.sumOutstandingBalanceByTenantIdAndStatuses(tenantId, OPEN_LOAN_STATUSES));
        BigDecimal platformAmountDue = subscriptions.findFirstByTenantIdOrderByCreatedAtDesc(tenantId)
                .map(TreasurerOverviewService::amountDue)
                .orElse(BigDecimal.ZERO);

        return new TreasurerOverviewResponse(
                memberTotals == null ? BigDecimal.ZERO : zero(memberTotals.getTotalSavings()),
                memberTotals == null ? BigDecimal.ZERO : zero(memberTotals.getTotalShares()),
                memberTotals == null ? BigDecimal.ZERO : zero(memberTotals.getTotalWelfare()),
                totalMembers,
                maleMembers,
                femaleMembers,
                genderNotSpecified,
                loanBalance,
                platformAmountDue);
    }

    private static BigDecimal amountDue(Subscription subscription) {
        return zero(subscription.getAmount()).subtract(zero(subscription.getPaid())).max(BigDecimal.ZERO);
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
