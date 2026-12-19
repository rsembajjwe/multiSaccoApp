package com.methaltech.sacco.loan;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanRepaymentRepository extends JpaRepository<LoanRepayment, String> {
    interface LoanRepaymentAggregate {
        String getLoanId();
        Long getRepaymentCount();
        BigDecimal getRepaymentTotal();
    }

    List<LoanRepayment> findByLoanIdOrderByReceivedAtDesc(String loanId);

    List<LoanRepayment> findByTenantIdAndStatusOrderByReceivedAtDesc(String tenantId, String status);

    List<LoanRepayment> findByStatusOrderByReceivedAtDesc(String status);

    List<LoanRepayment> findByLoanIdInAndStatusOrderByReceivedAtDesc(List<String> loanIds, String status);

    List<LoanRepayment> findByLoanIdIn(List<String> loanIds);

    List<LoanRepayment> findByTenantIdAndReferenceStartingWithIgnoreCaseOrderByReceivedAtAsc(String tenantId, String referencePrefix);

    List<LoanRepayment> findByTenantIdAndReferenceIgnoreCaseOrderByReceivedAtDesc(String tenantId, String reference);

    boolean existsByTenantIdAndReferenceIgnoreCase(String tenantId, String reference);

    boolean existsByOriginalRepaymentId(String originalRepaymentId);

    Optional<LoanRepayment> findByOriginalRepaymentId(String originalRepaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select repayment from LoanRepayment repayment where repayment.id = :id")
    Optional<LoanRepayment> lockById(@Param("id") String id);

    int countByLoanId(String loanId);

    // Only posted (approved) repayments count towards a loan's paid-to-date total. Pending
    // mobile-money repayments awaiting checker approval must not reduce reported balances.
    @Query("""
            select coalesce(sum(
                case when r.originalRepaymentId is not null then -abs(r.amount) else r.amount end
            ), 0)
            from LoanRepayment r
            where r.loanId = ?1 and r.status = 'posted'
            """)
    BigDecimal totalAmountByLoanId(String loanId);

    @Query("""
            select r.loanId as loanId,
                   count(r) as repaymentCount,
                   coalesce(sum(
                       case when r.status = 'posted'
                           then case when r.originalRepaymentId is not null then -abs(r.amount) else r.amount end
                           else 0
                       end
                   ), 0) as repaymentTotal
            from LoanRepayment r
            where r.loanId in :loanIds
            group by r.loanId
            """)
    List<LoanRepaymentAggregate> summarizeByLoanIdIn(@Param("loanIds") List<String> loanIds);
}
