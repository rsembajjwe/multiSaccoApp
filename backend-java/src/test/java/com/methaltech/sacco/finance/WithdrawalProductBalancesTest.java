package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberFundBalance;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WithdrawalProductBalancesTest {
    @Test
    void attributesProductsOnceAndReconcilesToPostedFunds() {
        Member member = mock(Member.class);
        when(member.getSavingsBalance()).thenReturn(new BigDecimal("950000"));
        when(member.getSharesBalance()).thenReturn(new BigDecimal("40000"));
        when(member.getWelfareBalance()).thenReturn(new BigDecimal("12000"));
        var allocations = List.of(
                allocation("savings", "950000"),
                allocation("dev", "300000"),
                allocation("school", "650000"));
        var products = Map.of(
                "dev", new FinancialProductSourceService.FundProduct("Development", "savings"),
                "school", new FinancialProductSourceService.FundProduct("School Fees", "savings"));

        var reported = WithdrawalProductBalances.forMember(member, products, allocations);
        assertEquals(List.of("dev", "school", "savings", "shares", "welfare"),
                reported.stream().map(WithdrawalProductBalances.Balance::code).toList());
        assertEquals(new BigDecimal("950000"), reported.stream()
                .filter(row -> row.category().equals("savings"))
                .map(WithdrawalProductBalances.Balance::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(new BigDecimal("40000"), reported.get(3).amount());
        assertEquals(new BigDecimal("12000"), reported.get(4).amount());
    }

    private static MemberFundBalance allocation(String code, String amount) {
        MemberFundBalance balance = mock(MemberFundBalance.class);
        when(balance.getFundCode()).thenReturn(code);
        when(balance.getBalance()).thenReturn(new BigDecimal(amount));
        return balance;
    }
}