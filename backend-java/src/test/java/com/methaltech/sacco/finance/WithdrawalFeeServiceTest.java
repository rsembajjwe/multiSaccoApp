package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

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

    @Test
    void explicitlySavingNoFeeCompletesTheSetupStep() {
        var progress = mock(FinancialSetupProgress.class);
        var service = new WithdrawalFeeService(mock(JdbcTemplate.class), progress);

        assertEquals(List.of(), service.replace("tenant_one", List.of(), 0));

        verify(progress).record("tenant_one", FinancialSetupProgress.WITHDRAWAL_FEES);
    }

    @Test
    void rejectedFeeScheduleDoesNotCompleteTheSetupStep() {
        var progress = mock(FinancialSetupProgress.class);
        var service = new WithdrawalFeeService(mock(JdbcTemplate.class), progress);

        assertThrows(IllegalArgumentException.class,
                () -> service.replace("tenant_one", List.of(tier("0", null, "-1")), 0));

        verifyNoInteractions(progress);
    }

    private static WithdrawalFeeService.Tier tier(String minimum, String upper, String fee) {
        return new WithdrawalFeeService.Tier(new BigDecimal(minimum),
                upper == null ? null : new BigDecimal(upper), new BigDecimal(fee));
    }
}
