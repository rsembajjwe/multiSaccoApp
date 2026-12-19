package com.methaltech.sacco.loan;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds the finance-only guarantee section displayed in the staff member register.
 * All database reads are batched for the currently visible member page.
 */
@Service
@RequiredArgsConstructor
public class LoanGuaranteeRegisterService {

    private static final Set<String> OPEN_LOAN_STATUSES = Set.of("active", "overdue");
    private static final List<String> RECORDED_GUARANTEE_STATUSES = List.of("accepted", "released");

    private final LoanGuarantorRepository guarantorRepository;
    private final LoanRecoveryAllocationRepository recoveryAllocationRepository;
    private final LoanRepository loanRepository;
    private final MemberRepository memberRepository;

    @Transactional(readOnly = true)
    public Map<String, GuaranteeSummary> summarize(
            List<Member> visibleGuarantors,
            Collection<String> visibleBranchIds) {
        if (visibleGuarantors == null || visibleGuarantors.isEmpty()) return Map.of();

        Map<String, Member> guarantorMembers = new HashMap<>();
        visibleGuarantors.forEach(member -> guarantorMembers.put(member.getId(), member));
        List<String> tenantIds = visibleGuarantors.stream().map(Member::getTenantId).distinct().toList();
        List<LoanGuarantor> guarantees = guarantorRepository
                .findByTenantIdInAndMemberIdInAndStatusInOrderByCreatedAtDesc(
                        tenantIds, guarantorMembers.keySet(), RECORDED_GUARANTEE_STATUSES);
        if (guarantees.isEmpty()) return Map.of();

        Map<String, Loan> loans = new HashMap<>();
        loanRepository.findByTenantIdInAndIdIn(
                        tenantIds, guarantees.stream().map(LoanGuarantor::getLoanId).distinct().toList())
                .forEach(loan -> loans.put(loan.getId(), loan));

        Map<String, BigDecimal> demandedByGuarantee = new HashMap<>();
        recoveryAllocationRepository.summarizePostedDemandByGuarantorIdIn(
                        tenantIds,
                        guarantees.stream().map(LoanGuarantor::getId).toList())
                .forEach(row -> demandedByGuarantee.put(
                        row.getGuarantorId(), normalized(row.getDemandedAmount())));

        Map<String, Member> borrowers = new HashMap<>();
        memberRepository.findByTenantIdInAndIdIn(
                        tenantIds, loans.values().stream().map(Loan::getMemberId).distinct().toList())
                .forEach(member -> borrowers.put(member.getId(), member));

        Set<String> branchScope = visibleBranchIds == null ? Set.of() : Set.copyOf(visibleBranchIds);
        Map<String, SummaryBuilder> summaries = new LinkedHashMap<>();
        for (LoanGuarantor guarantee : guarantees) {
            Member guarantor = guarantorMembers.get(guarantee.getMemberId());
            Loan loan = loans.get(guarantee.getLoanId());
            if (guarantor == null || loan == null
                    || !guarantor.getTenantId().equals(guarantee.getTenantId())
                    || !guarantor.getTenantId().equals(loan.getTenantId())) {
                continue;
            }

            BigDecimal demanded = demandedByGuarantee.getOrDefault(guarantee.getId(), BigDecimal.ZERO);
            boolean open = OPEN_LOAN_STATUSES.contains(loan.getStatus())
                    && normalized(loan.getBalance()).signum() > 0;
            boolean current = "accepted".equals(guarantee.getStatus()) && open;
            if (!current && demanded.signum() == 0) continue;

            BigDecimal guaranteed = normalized(guarantee.getGuaranteedAmount());
            BigDecimal remainingExposure = current
                    ? guaranteed.subtract(demanded).max(BigDecimal.ZERO)
                            .min(normalized(loan.getBalance()))
                    : BigDecimal.ZERO;
            Member borrower = borrowers.get(loan.getMemberId());
            boolean borrowerVisible = borrower != null
                    && guarantor.getTenantId().equals(borrower.getTenantId())
                    && (branchScope.isEmpty() || branchScope.contains(borrower.getBranchId()));
            String borrowerName = borrowerVisible ? borrower.getFullName()
                    : borrower == null ? "Member unavailable" : "Restricted member";
            String membershipNo = borrowerVisible ? borrower.getMembershipNo() : null;

            GuaranteeExposure exposure = new GuaranteeExposure(
                    guarantee.getId(), loan.getId(), borrowerName, membershipNo,
                    loan.getProduct(), guaranteed, demanded, remainingExposure,
                    normalized(loan.getBalance()), loan.getStatus(), guarantee.getStatus());
            summaries.computeIfAbsent(guarantor.getId(), ignored -> new SummaryBuilder()).add(exposure);
        }

        Map<String, GuaranteeSummary> result = new HashMap<>();
        summaries.forEach((memberId, builder) -> result.put(memberId, builder.build()));
        return result;
    }

    private static BigDecimal normalized(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    public record GuaranteeSummary(
            int guaranteeCount,
            BigDecimal guaranteeExposureAmount,
            BigDecimal guaranteeDemandedAmount,
            List<GuaranteeExposure> guarantees) {

        public static GuaranteeSummary empty() {
            return new GuaranteeSummary(0, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
        }
    }

    public record GuaranteeExposure(
            String guaranteeId,
            String loanId,
            String borrowerName,
            String borrowerMembershipNo,
            String product,
            BigDecimal guaranteedAmount,
            BigDecimal demandedAmount,
            BigDecimal remainingExposure,
            BigDecimal loanBalance,
            String loanStatus,
            String guaranteeStatus) {
    }

    private static final class SummaryBuilder {
        private final List<GuaranteeExposure> guarantees = new ArrayList<>();
        private BigDecimal exposure = BigDecimal.ZERO;
        private BigDecimal demanded = BigDecimal.ZERO;

        void add(GuaranteeExposure guarantee) {
            guarantees.add(guarantee);
            exposure = exposure.add(guarantee.remainingExposure());
            demanded = demanded.add(guarantee.demandedAmount());
        }

        GuaranteeSummary build() {
            return new GuaranteeSummary(
                    guarantees.size(), exposure, demanded, List.copyOf(guarantees));
        }
    }
}
