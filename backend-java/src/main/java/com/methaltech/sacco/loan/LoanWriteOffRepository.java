package com.methaltech.sacco.loan;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoanWriteOffRepository extends JpaRepository<LoanWriteOff, String> {
    List<LoanWriteOff> findByLoanIdOrderByWrittenOffAtDesc(String loanId);
    List<LoanWriteOff> findByTenantIdOrderByWrittenOffAtDesc(String tenantId);
    List<LoanWriteOff> findAllByOrderByWrittenOffAtDesc();
    boolean existsByLoanId(String loanId);
    boolean existsByTenantIdAndResolutionReference(String tenantId, String resolutionReference);
}
