package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MemberResponseTest {

    @Test
    void summaryIncludesOutstandingBalanceAndAggregateLoanStatus() {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn("member-1");
        when(member.getGender()).thenReturn("female");
        when(member.getSavingsBalance()).thenReturn(new BigDecimal("450000"));
        when(member.getSharesBalance()).thenReturn(BigDecimal.ZERO);
        when(member.getWelfareBalance()).thenReturn(BigDecimal.ZERO);

        MemberResponse response = MemberResponse.fromSummary(
                member, new BigDecimal("125000"), "overdue", true);

        assertEquals(new BigDecimal("450000"), response.savingsBalance());
        assertEquals("female", response.gender());
        assertEquals(new BigDecimal("125000"), response.loanBalance());
        assertEquals("overdue", response.loanStatus());
    }

    @Test
    void summaryWithoutFinancialPermissionHidesAllAccountBalances() {
        Member member = mock(Member.class);
        when(member.getSavingsBalance()).thenReturn(new BigDecimal("450000"));
        when(member.getSharesBalance()).thenReturn(new BigDecimal("125000"));
        when(member.getWelfareBalance()).thenReturn(new BigDecimal("35000"));

        MemberResponse response = MemberResponse.fromSummary(member);

        assertNull(response.savingsBalance());
        assertNull(response.sharesBalance());
        assertNull(response.welfareBalance());
        assertNull(response.loanBalance());
        assertNull(response.loanStatus());
    }
}
