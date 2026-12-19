package com.methaltech.sacco.loan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class LoanFollowUpTest {
    @Test
    void classifiesArrearsAndPartialPaymentsSeparately() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        var loan = mock(LoanResponse.class);
        when(loan.balance()).thenReturn(new BigDecimal("75000"));
        when(loan.repaymentTotal()).thenReturn(new BigDecimal("25000"));
        when(loan.nextDueDate()).thenReturn(today.minusDays(1));
        var overdue = LoanController.followUp(loan, today);
        assertTrue(overdue.overdue());
        assertTrue(overdue.partiallyPaid());
        assertFalse(overdue.dueSoon());
        when(loan.nextDueDate()).thenReturn(today.plusDays(7));
        var dueSoon = LoanController.followUp(loan, today);
        assertTrue(dueSoon.dueSoon());
        when(loan.nextDueDate()).thenReturn(today.plusDays(8));
        assertFalse(LoanController.followUp(loan, today).dueSoon());
    }
}
