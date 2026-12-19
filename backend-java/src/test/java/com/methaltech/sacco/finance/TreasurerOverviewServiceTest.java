package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TreasurerOverviewServiceTest {

    @Test
    void combinesTenantMemberLoanAndCurrentPlatformBalances() {
        MemberRepository members = mock(MemberRepository.class);
        LoanRepository loans = mock(LoanRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        MemberRepository.TreasurerOverviewView totals = mock(MemberRepository.TreasurerOverviewView.class);
        when(totals.getTotalSavings()).thenReturn(new BigDecimal("12500000.00"));
        when(totals.getTotalShares()).thenReturn(new BigDecimal("4200000.00"));
        when(totals.getTotalWelfare()).thenReturn(new BigDecimal("1600000.00"));
        when(totals.getTotalMembers()).thenReturn(40L);
        when(totals.getMaleMembers()).thenReturn(18L);
        when(totals.getFemaleMembers()).thenReturn(20L);
        when(members.summarizeForTreasurer("tenant-a")).thenReturn(totals);
        when(loans.sumOutstandingBalanceByTenantIdAndStatuses("tenant-a", Set.of("active", "overdue")))
                .thenReturn(new BigDecimal("7300000.00"));
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc("tenant-a"))
                .thenReturn(Optional.of(subscription("1200000.00", "450000.00")));

        TreasurerOverviewResponse result = new TreasurerOverviewService(members, loans, subscriptions)
                .summarize("tenant-a");

        assertEquals(new BigDecimal("12500000.00"), result.totalSavings());
        assertEquals(new BigDecimal("4200000.00"), result.totalShares());
        assertEquals(new BigDecimal("1600000.00"), result.totalWelfare());
        assertEquals(40, result.totalMembers());
        assertEquals(18, result.maleMembers());
        assertEquals(20, result.femaleMembers());
        assertEquals(2, result.genderNotSpecified());
        assertEquals(new BigDecimal("7300000.00"), result.loanBalance());
        assertEquals(new BigDecimal("750000.00"), result.platformAmountDue());
    }

    @Test
    void missingOrOverpaidAccountsNeverProduceNullOrNegativeTotals() {
        MemberRepository members = mock(MemberRepository.class);
        LoanRepository loans = mock(LoanRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        when(members.summarizeForTreasurer("tenant-empty")).thenReturn(null);
        when(loans.sumOutstandingBalanceByTenantIdAndStatuses("tenant-empty", Set.of("active", "overdue")))
                .thenReturn(null);
        when(subscriptions.findFirstByTenantIdOrderByCreatedAtDesc("tenant-empty"))
                .thenReturn(Optional.of(subscription("5000.00", "7000.00")));

        TreasurerOverviewResponse result = new TreasurerOverviewService(members, loans, subscriptions)
                .summarize("tenant-empty");

        assertEquals(BigDecimal.ZERO, result.totalSavings());
        assertEquals(BigDecimal.ZERO, result.loanBalance());
        assertEquals(BigDecimal.ZERO, result.platformAmountDue());
        assertEquals(0, result.totalMembers());
    }

    private static Subscription subscription(String amount, String paid) {
        return new Subscription(
                "subscription-1", "tenant-a", "package-1", "pending_payment", "INV-1",
                new BigDecimal(amount), new BigDecimal(paid), 40, 40, new BigDecimal("5000.00"),
                "community", "Community", "Annual member billing", LocalDate.of(2027, 12, 31));
    }
}
