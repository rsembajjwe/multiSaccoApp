package com.methaltech.sacco.finance;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberFundBalance;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class WithdrawalProductBalances {
    private WithdrawalProductBalances() {}

    static List<Balance> forMember(Member member, Map<String, FinancialProductSourceService.FundProduct> products,
            List<MemberFundBalance> allocations) {
        Map<String, BigDecimal> remaining = new LinkedHashMap<>();
        remaining.put("savings", member.getSavingsBalance());
        remaining.put("shares", member.getSharesBalance());
        remaining.put("welfare", member.getWelfareBalance());

        List<Balance> result = new ArrayList<>();
        for (MemberFundBalance allocation : allocations) {
            String code = allocation.getFundCode();
            // Base ledger balances mirror the fund totals or carry unallocated movements.
            if (remaining.containsKey(code)) continue;
            var product = products.get(code);
            if (product == null || !remaining.containsKey(product.category())) continue;
            BigDecimal amount = allocation.getBalance();
            result.add(new Balance(code, product.name(), product.category(), amount));
            remaining.compute(product.category(), (category, balance) -> balance.subtract(amount));
        }
        remaining.forEach((category, amount) -> {
            var base = products.get(category);
            String label = base != null && base.category().equals(category)
                    ? base.name() : switch (category) {
                        case "savings" -> "General savings";
                        case "shares" -> "General shares";
                        default -> "General welfare";
                    };
            result.add(new Balance(category, label, category, amount));
        });
        return List.copyOf(result);
    }

    record Balance(String code, String name, String category, BigDecimal amount) {}
}
