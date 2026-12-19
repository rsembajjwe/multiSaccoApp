package com.methaltech.sacco.loan;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface LoanRecoveryAllocationRepository extends JpaRepository<LoanRecoveryAllocation, String> {
    List<LoanRecoveryAllocation> findByRecoveryCaseIdOrderByCreatedAtAsc(String recoveryCaseId);
    void deleteByRecoveryCaseId(String recoveryCaseId);

    @Query("select coalesce(sum(a.amount), 0) from LoanRecoveryAllocation a where a.loanId = ?1 and a.guarantorId = ?2 and a.status = 'posted'")
    BigDecimal postedAmountForGuarantor(String loanId, String guarantorId);

    @Query("""
            select a.guarantorId as guarantorId, coalesce(sum(a.amount), 0) as demandedAmount
            from LoanRecoveryAllocation a
            where a.tenantId in :tenantIds
              and a.guarantorId in :guarantorIds
              and a.sourceType = 'guarantor'
              and a.status = 'posted'
            group by a.guarantorId
            """)
    List<GuarantorDemandTotal> summarizePostedDemandByGuarantorIdIn(
            @Param("tenantIds") Collection<String> tenantIds,
            @Param("guarantorIds") Collection<String> guarantorIds);

    interface GuarantorDemandTotal {
        String getGuarantorId();
        BigDecimal getDemandedAmount();
    }
}
