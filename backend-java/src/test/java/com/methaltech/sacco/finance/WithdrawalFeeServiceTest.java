package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class WithdrawalFeeServiceTest {
    private static final List<WithdrawalFeeService.Tier> TIERS = List.of(
            tier("0", "50000", "500"),
            tier("50000", "200000", "1000"),
            tier("200000", null, "2000"));

    @Test
    void thresholdUsesNewTierAndBulkFindsMaximumAffordablePayout() {
        assertEquals(new BigDecimal("1000"), WithdrawalFeeService.quote(TIERS, new BigDecimal("50000")).fee());
        var maximum = WithdrawalFeeService.maximum(TIERS, new BigDecimal("50000"), 0);
        assertEquals(new BigDecimal("49500"), maximum.payout());
        assertEquals(new BigDecimal("50000.00"), maximum.totalDebit());
    }

    @Test
    void bulkRespectsWholeCurrencyUnitsAtTierBoundaryAndSkipsFeeOnlyBalances() {
        assertEquals(new BigDecimal("49999"), WithdrawalFeeService.maximum(TIERS, new BigDecimal("50510"), 0).payout());
        assertEquals(0, WithdrawalFeeService.maximum(TIERS, new BigDecimal("500"), 0).payout().signum());
        assertEquals(new BigDecimal("500"), WithdrawalFeeService.maximum(List.of(), new BigDecimal("500"), 0).payout());
    }

    @Test
    void declinesOverlappingRangesAndFractionsForWholeUnitCurrencies() {
        assertThrows(IllegalArgumentException.class, () -> WithdrawalFeeService.validated(
                List.of(tier("0", "50000", "500"), tier("40000", null, "1000")), 0));
        assertThrows(IllegalArgumentException.class, () -> WithdrawalFeeService.validated(
                List.of(tier("0", null, "0.50")), 0));
        assertEquals(TIERS, WithdrawalFeeService.validated(TIERS, 0));
    }

    private static WithdrawalFeeService.Tier tier(String minimum, String upper, String fee) {
        return new WithdrawalFeeService.Tier(new BigDecimal(minimum),
                upper == null ? null : new BigDecimal(upper), new BigDecimal(fee));
    }
}
