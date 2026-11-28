package com.methaltech.sacco.loan;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoanPenaltyAssessmentRepository extends JpaRepository<LoanPenaltyAssessment, String> {
    List<LoanPenaltyAssessment> findByLoanIdOrderByAssessedAtDesc(String loanId);
    List<LoanPenaltyAssessment> findByTenantIdOrderByAssessedAtDesc(String tenantId);
    List<LoanPenaltyAssessment> findAllByOrderByAssessedAtDesc();
    boolean existsByTenantIdAndReference(String tenantId, String reference);
}
