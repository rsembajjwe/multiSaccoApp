package com.methaltech.sacco.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanServicingServiceTest {
    private final LoanRepository loanRepository = mock(LoanRepository.class);
    private final LoanRepaymentRepository repaymentRepository = mock(LoanRepaymentRepository.class);
    private final LoanRepaymentScheduleRepository scheduleRepository = mock(LoanRepaymentScheduleRepository.class);
    private final LoanPenaltyAssessmentRepository penaltyRepository = mock(LoanPenaltyAssessmentRepository.class);
    private final LoanWriteOffRepository writeOffRepository = mock(LoanWriteOffRepository.class);
    private final LoanGuarantorRepository guarantorRepository = mock(LoanGuarantorRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final AccountingPeriodService periodService = mock(AccountingPeriodService.class);
    private final SaccoSettingsService settingsService = mock(SaccoSettingsService.class);
    private LoanServicingService service;

    @BeforeEach
    void setUp() {
        service = new LoanServicingService(loanRepository, repaymentRepository, scheduleRepository,
                penaltyRepository, writeOffRepository, guarantorRepository, memberRepository,
                periodService, settingsService);
        when(penaltyRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(writeOffRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(memberRepository.findById(any())).thenReturn(Optional.empty());
        when(guarantorRepository.findByLoanIdOrderByCreatedAtDesc(any())).thenReturn(List.of());
    }

    @Test
    void penaltyUsesOnlyPastDueAmount() {
        Loan loan = activeLoan();
        when(scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId())).thenReturn(List.of(
                new LoanRepaymentSchedule("schedule_1", loan.getTenantId(), loan.getId(), 1,
                        LocalDate.now().minusDays(2), new BigDecimal("40000"), new BigDecimal("10000"),
                        new BigDecimal("50000"))));
        when(repaymentRepository.totalAmountByLoanId(loan.getId())).thenReturn(new BigDecimal("10000"));
        when(settingsService.loanCreditPolicyForTenant(loan.getTenantId())).thenReturn(
                new SaccoSettingsService.LoanCreditPolicy(40, new BigDecimal("500000"),
                        new BigDecimal("5000000"), "flat", new BigDecimal("5")));

        LoanPenaltyAssessment result = service.assessPenalty(loan, "PEN-001", "Missed installment", "treasurer");

        assertEquals(0, result.getAmount().compareTo(new BigDecimal("2000.00")));
        assertEquals(0, loan.getBalance().compareTo(new BigDecimal("102000.00")));
        verify(loanRepository).save(loan);
    }

    @Test
    void penaltyCannotPostIntoClosedPeriod() {
        Loan loan = activeLoan();
        when(periodService.isClosed(any(), any(Instant.class))).thenReturn(true);

        LoanServicingException exception = assertThrows(LoanServicingException.class,
                () -> service.assessPenalty(loan, "PEN-002", "Late", "treasurer"));

        assertEquals("ACCOUNTING_PERIOD_CLOSED", exception.code());
    }

    @Test
    void writeOffCreatesImmutableRecordAndClosesLoan() {
        Loan loan = activeLoan();
        when(scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId())).thenReturn(List.of(
                new LoanRepaymentSchedule("schedule_1", loan.getTenantId(), loan.getId(), 1,
                        LocalDate.now().minusDays(30), new BigDecimal("100000"), BigDecimal.ZERO,
                        new BigDecimal("100000"))));
        when(repaymentRepository.totalAmountByLoanId(loan.getId())).thenReturn(BigDecimal.ZERO);

        LoanWriteOff result = service.writeOff(loan, "RES-2026-11", "Committee approved loss", "treasurer");

        assertEquals(0, result.getAmount().compareTo(new BigDecimal("100000.00")));
        assertEquals("written_off", loan.getStatus());
        assertEquals(0, loan.getBalance().compareTo(BigDecimal.ZERO));
        verify(writeOffRepository).save(any(LoanWriteOff.class));
        verify(loanRepository).save(loan);
    }

    private Loan activeLoan() {
        return Loan.importedBookLoan("loan_1", "tenant_1", "member_1", "Emergency Loan",
                new BigDecimal("100000"), new BigDecimal("100000"), 20, 4,
                "Emergency", "migration", Instant.now().minusSeconds(86400 * 60L));
    }
}
