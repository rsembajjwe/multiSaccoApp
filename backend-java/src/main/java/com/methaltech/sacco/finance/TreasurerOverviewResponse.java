package com.methaltech.sacco.finance;

import java.math.BigDecimal;

record TreasurerOverviewResponse(
        BigDecimal totalSavings,
        BigDecimal totalShares,
        BigDecimal totalWelfare,
        long totalMembers,
        long maleMembers,
        long femaleMembers,
        long genderNotSpecified,
        BigDecimal loanBalance,
        BigDecimal platformAmountDue) {
}
