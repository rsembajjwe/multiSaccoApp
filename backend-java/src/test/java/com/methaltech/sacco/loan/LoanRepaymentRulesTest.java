package com.methaltech.sacco.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LoanRepaymentRulesTest {

    @Test
    void normalRepaymentMustBeAtLeastFiveHundred() {
        BigDecimal balance = new BigDecimal("10000.00");

        assertThat(LoanRepaymentRules.belowMinimum(new BigDecimal("499.99"), balance)).isTrue();
        assertThat(LoanRepaymentRules.belowMinimum(new BigDecimal("500.00"), balance)).isFalse();
    }

    @Test
    void exactFinalBalanceBelowFiveHundredCanStillSettleLoan() {
        BigDecimal balance = new BigDecimal("325.00");

        assertThat(LoanRepaymentRules.minimumFor(balance)).isEqualByComparingTo(balance);
        assertThat(LoanRepaymentRules.belowMinimum(new BigDecimal("324.99"), balance)).isTrue();
        assertThat(LoanRepaymentRules.belowMinimum(balance, balance)).isFalse();
    }

    @Test
    void paymentCannotExceedOutstandingBalance() {
        BigDecimal balance = new BigDecimal("1000.00");

        assertThat(LoanRepaymentRules.exceedsOutstanding(new BigDecimal("1000.01"), balance)).isTrue();
        assertThat(LoanRepaymentRules.exceedsOutstanding(balance, balance)).isFalse();
    }
}
