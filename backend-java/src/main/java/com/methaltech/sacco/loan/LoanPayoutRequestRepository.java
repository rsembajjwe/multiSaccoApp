package com.methaltech.sacco.loan;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface LoanPayoutRequestRepository extends JpaRepository<LoanPayoutRequest, String> {
    Optional<LoanPayoutRequest> findByLoanId(String loanId);
    boolean existsByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
}
