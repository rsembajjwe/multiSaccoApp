package com.methaltech.sacco.tenant;

import java.math.BigDecimal;
import org.springframework.stereotype.Service;

@Service
public class SaccoSettingsService {

    private static final BigDecimal DEFAULT_LOAN_INTEREST_RATE = BigDecimal.valueOf(1.5000);

    private final SaccoProfileRepository profileRepository;

    SaccoSettingsService(SaccoProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    public BigDecimal loanInterestRateForTenant(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) return DEFAULT_LOAN_INTEREST_RATE;
        return profileRepository.findByTenantId(tenantId)
                .map(SaccoProfile::getLoanInterestRate)
                .filter(rate -> rate.compareTo(BigDecimal.ZERO) >= 0)
                .orElse(DEFAULT_LOAN_INTEREST_RATE);
    }

    public LoanCreditPolicy loanCreditPolicyForTenant(String tenantId) {
        return profileRepository.findByTenantId(tenantId)
                .map(profile -> new LoanCreditPolicy(
                        profile.getLoanMaxDsrPercent() == null ? 100 : profile.getLoanMaxDsrPercent(),
                        positiveOrDefault(profile.getLoanApprovalSingleMax(), BigDecimal.valueOf(500000)),
                        positiveOrDefault(profile.getLoanApprovalDualMax(), BigDecimal.valueOf(5000000)),
                        "reducing_balance".equals(profile.getLoanInterestMethod()) ? "reducing_balance" : "flat",
                        nonNegativeOrDefault(profile.getLoanPenaltyRate(), BigDecimal.ZERO)))
                .orElseGet(() -> new LoanCreditPolicy(
                        100, BigDecimal.valueOf(500000), BigDecimal.valueOf(5000000), "flat", BigDecimal.ZERO));
    }

    private BigDecimal positiveOrDefault(BigDecimal value, BigDecimal fallback) {
        return value != null && value.signum() > 0 ? value : fallback;
    }

    private BigDecimal nonNegativeOrDefault(BigDecimal value, BigDecimal fallback) {
        return value != null && value.signum() >= 0 ? value : fallback;
    }

    public record LoanCreditPolicy(
            int maxDsrPercent,
            BigDecimal singleApprovalMax,
            BigDecimal dualApprovalMax,
            String interestMethod,
            BigDecimal penaltyRate) {
    }
}
