package com.methaltech.sacco.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for the loan-repayment approval lifecycle and loan balance math. Member
 * mobile-money repayments are RECEIVED as pending and must not reduce the loan balance until a
 * checker (e.g. Treasurer) approves them; staff-captured and imported repayments stay posted.
 */
class LoanRepaymentUnitTest {

    private static final String TENANT = "tenant_green";
    private static final String LOAN = "loan_green_0001";
    private static final String MEMBER = "member_green_amina";
    private static final String SYSTEM = "user_platform_admin";

    @Test
    void staffCapturedRepaymentIsPostedImmediately() {
        LoanRepayment repayment = new LoanRepayment(
                "repayment_1", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "cash", "LR-1", "Counter repayment", "user_green_teller");

        assertEquals(LoanRepayment.STATUS_POSTED, repayment.getStatus());
        assertFalse(repayment.isPendingApproval());
    }

    @Test
    void importedRepaymentIsPosted() {
        LoanRepayment repayment = LoanRepayment.imported(
                "repayment_2", TENANT, LOAN, MEMBER, new BigDecimal("850000"),
                "cash", "LR-2", "Opening history", "user_green_admin", Instant.now());

        assertEquals(LoanRepayment.STATUS_POSTED, repayment.getStatus());
    }

    @Test
    void mobileMoneyRepaymentIsPendingUntilApproved() {
        LoanRepayment repayment = LoanRepayment.pendingMobileMoney(
                "repayment_3", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "MM-LR-3", "Mobile-money loan repayment", SYSTEM);

        assertEquals(LoanRepayment.STATUS_PENDING_APPROVAL, repayment.getStatus());
        assertTrue(repayment.isPendingApproval());
        assertEquals("mobile_money", repayment.getChannel());
        assertEquals(SYSTEM, repayment.getReceivedByUserId());
        assertNull(repayment.getApprovedByUserId());
        assertNull(repayment.getApprovedAt());
    }

    @Test
    void approvingRepaymentMarksItPostedWithChecker() {
        LoanRepayment repayment = LoanRepayment.pendingMobileMoney(
                "repayment_4", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "MM-LR-4", "Mobile-money loan repayment", SYSTEM);

        repayment.approve("user_green_treasurer");

        assertEquals(LoanRepayment.STATUS_POSTED, repayment.getStatus());
        assertEquals("user_green_treasurer", repayment.getApprovedByUserId());
        assertNotNull(repayment.getApprovedAt());
        assertFalse(repayment.isPendingApproval());
    }

    @Test
    void rejectingRepaymentMarksItRejected() {
        LoanRepayment repayment = LoanRepayment.pendingMobileMoney(
                "repayment_5", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "MM-LR-5", "Mobile-money loan repayment", SYSTEM);

        repayment.reject("user_green_treasurer");

        assertEquals(LoanRepayment.STATUS_REJECTED, repayment.getStatus());
        assertEquals("user_green_treasurer", repayment.getApprovedByUserId());
        assertFalse(repayment.isPendingApproval());
    }

    @Test
    void repaymentReversalKeepsOriginalAndCreatesLinkedPositiveCorrection() {
        LoanRepayment original = new LoanRepayment(
                "repayment_original", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "cash", "LR-ORIGINAL", "Counter repayment", "user_green_treasurer");
        original.recordSecurityRelease(new BigDecimal("25000"));

        LoanRepayment reversal = LoanRepayment.reversalOf(
                original,
                "repayment_reversal",
                "LR-ORIGINAL-REV-123",
                "Payment recorded twice",
                "user_green_treasurer");

        assertEquals("repayment_original", reversal.getOriginalRepaymentId());
        assertEquals("Payment recorded twice", reversal.getReversalReason());
        assertEquals(0, reversal.getAmount().compareTo(new BigDecimal("60000")));
        assertEquals(0, original.getSecurityReleaseAmount().compareTo(new BigDecimal("25000")));
        assertEquals(0, reversal.getSecurityReleaseAmount().compareTo(BigDecimal.ZERO));
        assertEquals(LoanRepayment.STATUS_POSTED, reversal.getStatus());
        assertTrue(reversal.isReversal());
        assertFalse(original.isReversal());
    }

    @Test
    void repaymentRecordsExactCollateralReleasedInsteadOfAssumingPaymentAmount() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));
        loan.setSecuredHoldAmount(new BigDecimal("25000"));
        LoanRepayment repayment = new LoanRepayment(
                "repayment_security", TENANT, LOAN, MEMBER, new BigDecimal("60000"),
                "cash", "LR-SECURITY", "Counter repayment", "user_green_treasurer");

        BigDecimal released = loan.reduceSecuredHold(repayment.getAmount());
        repayment.recordSecurityRelease(released);
        loan.restoreSecuredHold(repayment.getSecurityReleaseAmount());

        assertEquals(0, repayment.getSecurityReleaseAmount().compareTo(new BigDecimal("25000")));
        assertEquals(0, loan.getSecuredHoldAmount().compareTo(new BigDecimal("25000")));
    }

    @Test
    void recordRepaymentReducesBalanceAndKeepsLoanActive() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));

        loan.recordRepayment(new BigDecimal("60000"));

        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("40000")));
        assertEquals("active", loan.getStatus());
    }

    @Test
    void recordRepaymentClosesLoanWhenBalanceReachesZero() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));

        loan.recordRepayment(new BigDecimal("100000"));

        assertEquals(0, loan.getBalance().compareTo(BigDecimal.ZERO));
        assertEquals("paid", loan.getStatus());
    }

    @Test
    void restoringReversedRepaymentReopensLoanAndRestoresBalance() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));
        loan.recordRepayment(new BigDecimal("100000"));

        loan.restoreReversedRepayment(new BigDecimal("100000"));

        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("100000")));
        assertEquals("active", loan.getStatus());
        assertEquals("Repayment Reversed", loan.getStage());
    }

    @Test
    void recordRepaymentRejectsOverpaymentWithoutChangingLoan() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> loan.recordRepayment(new BigDecimal("120000")));

        assertEquals("Repayment amount cannot exceed the outstanding loan balance.", error.getMessage());
        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("100000")));
        assertEquals("active", loan.getStatus());
    }

    @Test
    void submittedLoanAppliesProductInterestAndInstallmentTerms() {
        Loan loan = Loan.submitted(
                "loan_6", TENANT, MEMBER, "Emergency Loan", new BigDecimal("1000000"),
                30, 4, "Medical expense", "member_portal", MEMBER);

        assertEquals(0, loan.getInterestRate().compareTo(new BigDecimal("2.0")));
        assertEquals(0, loan.getInterestAmount().compareTo(new BigDecimal("80000.00")));
        assertEquals(0, loan.getTotalPayable().compareTo(new BigDecimal("1080000.00")));
        assertEquals(0, loan.getMonthlyInstallment().compareTo(new BigDecimal("270000.00")));
        assertEquals("submitted", loan.getStatus());
        assertEquals("Credit Appraisal", loan.getStage());
        assertEquals(MEMBER, loan.getSubmittedByMemberId());
    }

    @Test
    void reducingBalanceMethodChargesInterestOnDecliningPrincipal() {
        Loan loan = Loan.submitted(
                "loan_reducing", TENANT, MEMBER, "Development Loan", new BigDecimal("1000000"),
                new BigDecimal("2.0"), BigDecimal.ZERO, 30, 4, "Equipment", "staff", null);

        loan.applyInterestMethod("reducing_balance");

        assertEquals(0, loan.getInterestAmount().compareTo(new BigDecimal("50000.00")));
        assertEquals(0, loan.getTotalPayable().compareTo(new BigDecimal("1050000.00")));
        assertEquals(0, loan.getMonthlyInstallment().compareTo(new BigDecimal("262500.00")));
    }

    @Test
    void disbursedLoanBalanceUsesTotalPayableIncludingInterest() {
        Loan loan = Loan.submitted(
                "loan_7", TENANT, MEMBER, "School Fees Loan", new BigDecimal("600000"),
                35, 6, "Fees", "staff", null);
        loan.decide("approved", "user_green_chairperson", "");

        loan.disburse("user_green_treasurer");

        assertEquals("active", loan.getStatus());
        assertEquals("Disbursed", loan.getStage());
        assertEquals("user_green_treasurer", loan.getDisbursedByUserId());
        assertNotNull(loan.getDisbursedAt());
        assertEquals(0, loan.getBalance().compareTo(loan.getTotalPayable()));
        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("636000.00")));
    }

    @Test
    void guarantorAcceptanceMovesSubmittedLoanToCommitteeStage() {
        Loan loan = Loan.submitted(
                "loan_8", TENANT, MEMBER, "Agriculture Loan", new BigDecimal("800000"),
                25, 8, "Inputs", "staff", null);

        loan.refreshGuarantors(2);

        assertEquals(2, loan.getGuarantors());
        assertEquals("Loan Committee", loan.getStage());
    }

    @Test
    void penaltyIncreasesOutstandingAndTotalPayableWithoutChangingPrincipal() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));
        BigDecimal principal = loan.getAmount();

        loan.assessPenalty(new BigDecimal("5000"));

        assertEquals(0, loan.getAmount().compareTo(principal));
        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("105000")));
        assertEquals("overdue", loan.getStatus());
        assertEquals("Penalty Assessed", loan.getStage());
    }

    @Test
    void writeOffClosesBalanceWithoutPretendingItWasRepaid() {
        Loan loan = LoanFixtures.activeLoanWithBalance(new BigDecimal("100000"));

        loan.writeOff();

        assertEquals(0, loan.getBalance().compareTo(BigDecimal.ZERO));
        assertEquals("written_off", loan.getStatus());
        assertEquals("Written Off", loan.getStage());
    }

    /** Small fixture helper kept package-private so tests build active loans without disbursing. */
    static final class LoanFixtures {
        private LoanFixtures() {
        }

        static Loan activeLoanWithBalance(BigDecimal balance) {
            return Loan.importedBookLoan(
                    "loan_fixture", TENANT, MEMBER, "Emergency Loan", balance, balance,
                    30, 4, "Working capital", "user_green_admin", Instant.now());
        }
    }
}
