package com.methaltech.sacco.loan;

import java.math.BigDecimal;

/** Shared amount rules for voluntary loan repayments, regardless of collection channel. */
public final class LoanRepaymentRules {

    public static final BigDecimal MINIMUM_PAYMENT = new BigDecimal("500.00");

    private LoanRepaymentRules() {
    }

    /**
     * Returns the minimum amount accepted for a repayment. An exact final settlement remains possible
     * when the whole outstanding balance is below the normal UGX 500 minimum.
     */
    public static BigDecimal minimumFor(BigDecimal outstandingBalance) {
        if (outstandingBalance == null || outstandingBalance.signum() <= 0) return MINIMUM_PAYMENT;
        return outstandingBalance.min(MINIMUM_PAYMENT);
    }

    public static boolean belowMinimum(BigDecimal amount, BigDecimal outstandingBalance) {
        return amount != null
                && amount.signum() > 0
                && amount.compareTo(minimumFor(outstandingBalance)) < 0;
    }

    public static boolean exceedsOutstanding(BigDecimal amount, BigDecimal outstandingBalance) {
        return amount != null
                && outstandingBalance != null
                && amount.compareTo(outstandingBalance) > 0;
    }

    public static String minimumMessage(BigDecimal outstandingBalance) {
        BigDecimal minimum = minimumFor(outstandingBalance);
        if (minimum.compareTo(MINIMUM_PAYMENT) < 0) {
            return "The final loan repayment must settle the full outstanding balance of UGX "
                    + plain(minimum) + ".";
        }
        return "Loan repayment must be at least UGX " + plain(MINIMUM_PAYMENT) + ".";
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
