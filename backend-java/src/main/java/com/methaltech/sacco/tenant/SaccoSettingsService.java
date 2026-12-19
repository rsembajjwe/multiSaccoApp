package com.methaltech.sacco.tenant;

import com.methaltech.sacco.finance.FinancialSetupProgress;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SaccoSettingsService {

    private static final BigDecimal DEFAULT_LOAN_INTEREST_RATE = BigDecimal.valueOf(1.5000);

    private final SaccoProfileRepository profileRepository;
    private final JdbcTemplate jdbcTemplate;
    private final FinancialSetupProgress setupProgress;

    SaccoSettingsService(SaccoProfileRepository profileRepository, JdbcTemplate jdbcTemplate,
            FinancialSetupProgress setupProgress) {
        this.profileRepository = profileRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.setupProgress = setupProgress;
    }

    public MemberKycPolicy memberKycPolicy(String tenantId) {
        return jdbcTemplate.query(
                "SELECT member_kyc_required, member_nin_required FROM tenants WHERE id = ?",
                result -> result.next()
                        ? new MemberKycPolicy(result.getBoolean(1), result.getBoolean(2))
                        : new MemberKycPolicy(false, false), tenantId);
    }

    boolean updateMemberKycPolicy(String tenantId, MemberKycPolicy policy) {
        return jdbcTemplate.update(
                """
                UPDATE tenants SET member_kyc_required = ?, member_nin_required = ?
                WHERE id = ? AND (member_kyc_required <> ? OR member_nin_required <> ?)
                """, policy.kycRequired(), policy.ninRequired(), tenantId,
                policy.kycRequired(), policy.ninRequired()) == 1;
    }

    public record MemberKycPolicy(boolean kycRequired, boolean ninRequired) {}

    public List<MemberDuesRate> memberDuesRates(String tenantId) {
        return jdbcTemplate.query("""
                SELECT billing_year, frequency, new_member_amount, continuing_member_amount
                FROM sacco_member_dues_rates WHERE tenant_id = ? ORDER BY billing_year DESC
                """, (row, index) -> new MemberDuesRate(row.getInt(1), row.getString(2),
                row.getBigDecimal(3), row.getBigDecimal(4)), tenantId);
    }

    void saveMemberDuesRate(String tenantId, MemberDuesRate rate) {
        jdbcTemplate.update("""
                INSERT INTO sacco_member_dues_rates
                    (tenant_id, billing_year, frequency, new_member_amount, continuing_member_amount)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, billing_year) DO UPDATE SET
                    frequency = EXCLUDED.frequency,
                    new_member_amount = EXCLUDED.new_member_amount,
                    continuing_member_amount = EXCLUDED.continuing_member_amount
                """, tenantId, rate.year(), rate.frequency(), rate.newMemberAmount(), rate.continuingMemberAmount());
    }

    public record MemberDuesRate(int year, String frequency, BigDecimal newMemberAmount, BigDecimal continuingMemberAmount) {}

    public BigDecimal loanInterestRateForTenant(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) return DEFAULT_LOAN_INTEREST_RATE;
        return profileRepository.findByTenantId(tenantId)
                .map(SaccoProfile::getLoanInterestRate)
                .filter(rate -> rate.compareTo(BigDecimal.ZERO) >= 0)
                .orElse(DEFAULT_LOAN_INTEREST_RATE);
    }

    public BigDecimal loanDefaultCharge(String tenantId) {
        return jdbcTemplate.query("select loan_default_charge from tenants where id = ?",
                result -> result.next() ? result.getBigDecimal(1) : BigDecimal.ZERO, tenantId);
    }

    public void updateLoanDefaultCharge(String tenantId, BigDecimal charge) {
        jdbcTemplate.update("update tenants set loan_default_charge = ? where id = ?", charge, tenantId);
        setupProgress.record(tenantId, FinancialSetupProgress.LOAN_CHARGE);
    }

    @Transactional
    public SaccoProfile saveProfile(SaccoProfile profile, boolean withdrawalWindowSelected) {
        SaccoProfile saved = profileRepository.save(profile);
        if (withdrawalWindowSelected) {
            setupProgress.record(saved.getTenantId(), FinancialSetupProgress.WITHDRAWAL_WINDOW);
        }
        return saved;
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
