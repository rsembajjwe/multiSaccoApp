package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PrepaidSharePlanTest {
    private static final BigDecimal PRICE = new BigDecimal("5000");

    @Test
    void schedulesSevenSharesOnSevenConsecutiveDates() {
        var today = LocalDate.of(2026, 12, 9);
        var plan = AnnualDepositPolicyService.plan(today, new BigDecimal("35000"), PRICE, 1, Set.of());
        assertEquals(IntStream.range(0, 7).mapToObj(today::plusDays).toList(),
                plan.slots().stream().map(AnnualDepositPolicyService.Slot::date).toList());
        assertEquals(BigDecimal.ZERO, plan.overflow());
    }

    @Test
    void skipsReservedDateAndContinuesAcrossYearEndUntilFullyScheduled() {
        var today = LocalDate.of(2026, 12, 30);
        var reserved = new AnnualDepositPolicyService.Slot(today, 1);
        var plan = AnnualDepositPolicyService.plan(today, new BigDecimal("15000"), PRICE, 1, Set.of(reserved));
        assertEquals(java.util.List.of(
                new AnnualDepositPolicyService.Slot(today.plusDays(1), 1),
                new AnnualDepositPolicyService.Slot(today.plusDays(2), 1),
                new AnnualDepositPolicyService.Slot(today.plusDays(3), 1)), plan.slots());
        assertEquals(BigDecimal.ZERO, plan.overflow());
    }

    @Test
    void usesEveryLeapYearDateForAnExactMultiple() {
        var plan = AnnualDepositPolicyService.plan(LocalDate.of(2028, 1, 1), new BigDecimal("1830000"), PRICE, 1, Set.of());
        assertEquals(366, plan.slots().size());
        assertEquals(LocalDate.of(2028, 12, 31), plan.slots().get(365).date());
        assertEquals(BigDecimal.ZERO, plan.overflow());
    }

    @Test
    void rejectsRemaindersAndMoreThanOneSharePerDay() {
        var remainder = assertThrows(SharePurchaseService.PurchaseException.class,
                () -> AnnualDepositPolicyService.plan(LocalDate.of(2026, 12, 9),
                        new BigDecimal("10000.01"), PRICE, 1, Set.of()));
        assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, remainder.getStatusCode());
        var dailyLimit = assertThrows(SharePurchaseService.PurchaseException.class,
                () -> AnnualDepositPolicyService.plan(LocalDate.of(2026, 12, 9),
                        new BigDecimal("10000"), PRICE, 2, Set.of()));
        assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, dailyLimit.getStatusCode());
    }
}
