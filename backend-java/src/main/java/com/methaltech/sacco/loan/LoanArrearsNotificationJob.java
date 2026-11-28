package com.methaltech.sacco.loan;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.notification.NotificationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
class LoanArrearsNotificationJob {

    private final LoanRepository loanRepository;
    private final LoanRepaymentRepository repaymentRepository;
    private final LoanRepaymentScheduleRepository scheduleRepository;
    private final LoanGuarantorRepository guarantorRepository;
    private final MemberRepository memberRepository;
    private final NotificationService notificationService;

    @Scheduled(cron = "${sacco.loans.arrears-notification-cron:0 15 8 * * *}")
    @Transactional
    void notifyArrears() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String periodKey = YearMonth.from(today).toString();
        List<String> loanIds = scheduleRepository.findByDueDateBeforeOrderByDueDateAsc(today).stream()
                .map(LoanRepaymentSchedule::getLoanId)
                .distinct()
                .toList();
        for (String loanId : loanIds) {
            Loan loan = loanRepository.findById(loanId).orElse(null);
            if (loan == null || !List.of("active", "overdue").contains(loan.getStatus())) continue;
            BigDecimal paid = repaymentRepository.totalAmountByLoanId(loanId);
            BigDecimal arrears = BigDecimal.ZERO;
            for (LoanRepaymentSchedule schedule : scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loanId)) {
                BigDecimal applied = paid.min(schedule.getTotalDue()).max(BigDecimal.ZERO);
                paid = paid.subtract(applied).max(BigDecimal.ZERO);
                if (schedule.getDueDate().isBefore(today)) {
                    arrears = arrears.add(schedule.getTotalDue().subtract(applied).max(BigDecimal.ZERO));
                }
            }
            if (arrears.signum() <= 0) continue;
            Member borrower = memberRepository.findById(loan.getMemberId()).orElse(null);
            if (borrower != null) {
                notificationService.notifyLoanArrears(borrower, loanId, arrears, false, periodKey);
            }
            BigDecimal notifiedArrears = arrears;
            for (LoanGuarantor guarantee : guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loanId)) {
                if (!"accepted".equals(guarantee.getStatus()) || guarantee.getSignedAt() == null) continue;
                memberRepository.findById(guarantee.getMemberId()).ifPresent(
                        guarantor -> notificationService.notifyLoanArrears(
                                guarantor, loanId, notifiedArrears, true, periodKey));
            }
        }
    }
}
