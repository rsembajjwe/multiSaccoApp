package com.methaltech.sacco.loan;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class LoanServicingService {
    private final LoanRepository loanRepository;
    private final LoanRepaymentRepository repaymentRepository;
    private final LoanRepaymentScheduleRepository scheduleRepository;
    private final LoanPenaltyAssessmentRepository penaltyRepository;
    private final LoanWriteOffRepository writeOffRepository;
    private final LoanGuarantorRepository guarantorRepository;
    private final MemberRepository memberRepository;
    private final AccountingPeriodService periodService;
    private final SaccoSettingsService settingsService;

    @Transactional(readOnly = true)
    List<LoanPenaltyAssessment> penalties(String loanId) {
        return penaltyRepository.findByLoanIdOrderByAssessedAtDesc(loanId);
    }

    @Transactional(readOnly = true)
    List<LoanWriteOff> writeOffs(String loanId) {
        return writeOffRepository.findByLoanIdOrderByWrittenOffAtDesc(loanId);
    }

    @Transactional
    LoanPenaltyAssessment assessPenalty(Loan loan, String reference, String reason, String actorUserId) {
        requireOpenPeriod(loan);
        BigDecimal arrears = arrearsAmount(loan);
        if (arrears.signum() <= 0) {
            throw error(409, "LOAN_NOT_IN_ARREARS", "A penalty can only be assessed against an overdue amount.");
        }
        BigDecimal rate = settingsService.loanCreditPolicyForTenant(loan.getTenantId()).penaltyRate();
        if (rate.signum() <= 0) {
            throw error(409, "LOAN_PENALTY_NOT_CONFIGURED", "Configure a positive loan penalty rate before assessing a penalty.");
        }
        String normalizedReference = required(reference, "Penalty reference");
        if (penaltyRepository.existsByTenantIdAndReference(loan.getTenantId(), normalizedReference)) {
            throw error(409, "DUPLICATE_PENALTY_REFERENCE", "This penalty reference has already been posted.");
        }
        BigDecimal amount = Money.normalize(arrears.multiply(rate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
        if (amount.signum() <= 0) {
            throw error(409, "ZERO_PENALTY_AMOUNT", "The configured rate produces no postable penalty.");
        }
        LoanPenaltyAssessment assessment = penaltyRepository.save(new LoanPenaltyAssessment(
                "loan_penalty_" + UUID.randomUUID(), loan.getTenantId(), loan.getId(), amount, rate,
                normalizedReference, required(reason, "Penalty reason"), actorUserId));
        loan.assessPenalty(amount);
        loanRepository.save(loan);
        return assessment;
    }

    @Transactional
    LoanWriteOff writeOff(Loan loan, String resolutionReference, String reason, String actorUserId) {
        requireOpenPeriod(loan);
        if (loan.getBalance().signum() <= 0 || arrearsAmount(loan).signum() <= 0) {
            throw error(409, "LOAN_NOT_WRITE_OFF_ELIGIBLE", "Only an unpaid loan in arrears can be written off.");
        }
        if (writeOffRepository.existsByLoanId(loan.getId())) {
            throw error(409, "LOAN_ALREADY_WRITTEN_OFF", "This loan already has a posted write-off.");
        }
        String normalizedResolution = required(resolutionReference, "Committee resolution reference");
        if (writeOffRepository.existsByTenantIdAndResolutionReference(loan.getTenantId(), normalizedResolution)) {
            throw error(409, "DUPLICATE_RESOLUTION_REFERENCE", "This committee resolution has already been used.");
        }
        BigDecimal amount = Money.normalize(loan.getBalance());
        LoanWriteOff writeOff = writeOffRepository.save(new LoanWriteOff(
                "loan_write_off_" + UUID.randomUUID(), loan.getTenantId(), loan.getId(), amount,
                normalizedResolution, required(reason, "Write-off reason"), actorUserId));
        releaseCollateral(loan);
        loan.writeOff();
        loanRepository.save(loan);
        return writeOff;
    }

    BigDecimal arrearsAmount(Loan loan) {
        List<LoanRepaymentSchedule> schedule = scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId());
        BigDecimal paid = repaymentRepository.totalAmountByLoanId(loan.getId());
        if (!schedule.isEmpty()) {
            BigDecimal due = schedule.stream()
                    .filter(item -> !item.getDueDate().isAfter(LocalDate.now()))
                    .map(LoanRepaymentSchedule::getTotalDue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return Money.normalize(due.subtract(paid).max(BigDecimal.ZERO).min(loan.getBalance()));
        }
        return "overdue".equals(loan.getStatus()) ? Money.normalize(loan.getBalance()) : BigDecimal.ZERO;
    }

    private void releaseCollateral(Loan loan) {
        BigDecimal hold = loan.getSecuredHoldAmount();
        if (hold.signum() > 0) {
            memberRepository.findById(loan.getMemberId()).ifPresent(member -> {
                member.releaseSavingsHold(hold);
                memberRepository.save(member);
            });
        }
        List<LoanGuarantor> guarantees = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId()).stream()
                .filter(item -> "accepted".equals(item.getStatus()))
                .toList();
        guarantees.forEach(LoanGuarantor::release);
        guarantorRepository.saveAll(guarantees);
    }

    private void requireOpenPeriod(Loan loan) {
        if (periodService.isClosed(loan.getTenantId(), Instant.now())) {
            throw error(409, "ACCOUNTING_PERIOD_CLOSED", "The current accounting period is closed.");
        }
    }

    private String required(String value, String label) {
        if (value == null || value.isBlank()) throw error(400, "LOAN_SERVICING_FIELD_REQUIRED", label + " is required.");
        return value.trim();
    }

    private LoanServicingException error(int status, String code, String message) {
        return new LoanServicingException(status, code, message);
    }
}

final class LoanServicingException extends RuntimeException {
    private final int status;
    private final String code;

    LoanServicingException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    int status() { return status; }
    String code() { return code; }
}
