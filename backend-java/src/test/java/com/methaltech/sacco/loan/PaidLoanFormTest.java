package com.methaltech.sacco.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaidLoanFormTest {
    @Test
    void paperSignerDependsOnWhetherTheChairpersonIsTheBorrower() {
        assertTrue(LoanController.validPaidFormSigner(false, "chairperson"));
        assertFalse(LoanController.validPaidFormSigner(false, "secretary"));
        assertFalse(LoanController.validPaidFormSigner(false, "vice-chairperson"));
        assertFalse(LoanController.validPaidFormSigner(true, "chairperson"));
        assertTrue(LoanController.validPaidFormSigner(true, "secretary"));
        assertTrue(LoanController.validPaidFormSigner(true, "vice-chairperson"));
        assertFalse(LoanController.validPaidFormSigner(true, "treasurer"));
    }

    @Test
    void paidFormActivatesFromPaperDateAndRepaymentsReduceOutstandingBalance() {
        var loan = Loan.submitted("loan", "tenant", "member", "School Fees Loan",
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, 35, 2, "School", "staff", null);
        var paidAt = Instant.parse("2026-12-01T00:00:00Z");
        loan.recordDisbursed("treasurer", paidAt);
        assertEquals("active", loan.getStatus());
        assertEquals(paidAt, loan.getDisbursedAt());
        assertEquals(0, new BigDecimal("100000").compareTo(loan.getBalance()));

        loan.recordRepayment(new BigDecimal("40000"));
        assertEquals(0, new BigDecimal("60000").compareTo(loan.getBalance()));
        loan.recordRepayment(new BigDecimal("60000"));
        assertEquals("paid", loan.getStatus());
        assertEquals(0, loan.getBalance().signum());
    }
}
