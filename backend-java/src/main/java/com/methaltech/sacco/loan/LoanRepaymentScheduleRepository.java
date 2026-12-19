package com.methaltech.sacco.loan;

import java.util.List;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoanRepaymentScheduleRepository extends JpaRepository<LoanRepaymentSchedule, String> {
    List<LoanRepaymentSchedule> findByLoanIdOrderByInstallmentNoAsc(String loanId);
    List<LoanRepaymentSchedule> findByLoanIdInOrderByLoanIdAscInstallmentNoAsc(List<String> loanIds);
    boolean existsByLoanId(String loanId);
    void deleteByLoanId(String loanId);
    List<LoanRepaymentSchedule> findByDueDateBeforeOrderByDueDateAsc(LocalDate dueDate);
}
