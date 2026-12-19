package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class WithdrawalFeeService {
    private final JdbcTemplate jdbc;
    private final FinancialSetupProgress setupProgress;

    WithdrawalFeeService(JdbcTemplate jdbc, FinancialSetupProgress setupProgress) {
        this.jdbc = jdbc;
        this.setupProgress = setupProgress;
    }

    List<Tier> tiers(String tenantId) {
        return jdbc.query("""
                select minimum_payout, upper_limit, fee from withdrawal_fee_tiers
                where tenant_id = ? order by minimum_payout
                """, (row, index) -> new Tier(row.getBigDecimal(1), row.getBigDecimal(2), row.getBigDecimal(3)), tenantId);
    }

    List<Tier> replace(String tenantId, List<Tier> input, int digits) {
        List<Tier> tiers = validated(input, digits);
        jdbc.queryForObject("select id from tenants where id = ? for update", String.class, tenantId);
        jdbc.update("delete from withdrawal_fee_tiers where tenant_id = ?", tenantId);
        for (Tier tier : tiers) {
            jdbc.update("insert into withdrawal_fee_tiers (tenant_id, minimum_payout, upper_limit, fee) values (?, ?, ?, ?)",
                    tenantId, tier.minimumPayout(), tier.upperLimit(), tier.fee());
        }
        setupProgress.record(tenantId, FinancialSetupProgress.WITHDRAWAL_FEES);
        return tiers;
    }

    static List<Tier> validated(List<Tier> input, int digits) {
        if (input == null || input.size() > 50) {
            throw new IllegalArgumentException("Enter up to 50 fee ranges.");
        }
        if (input.isEmpty()) return List.of();
        var sorted = new ArrayList<>(input);
        for (Tier tier : sorted) {
            if (tier == null || !money(tier.minimumPayout(), digits) || !money(tier.fee(), digits)
                    || (tier.upperLimit() != null && (!money(tier.upperLimit(), digits)
                    || tier.upperLimit().compareTo(tier.minimumPayout()) <= 0))) {
                throw new IllegalArgumentException("Enter nonnegative amounts using the SACCO currency precision.");
            }
        }
        sorted.sort(Comparator.comparing(Tier::minimumPayout));
        BigDecimal next = BigDecimal.ZERO;
        for (Tier tier : sorted) {
            if (next == null || next.compareTo(tier.minimumPayout()) != 0) {
                throw new IllegalArgumentException("Start at zero and make the ranges meet without overlaps or gaps.");
            }
            next = tier.upperLimit();
        }
        if (next != null) throw new IllegalArgumentException("Leave the last upper limit blank.");
        return List.copyOf(sorted);
    }

    static boolean money(BigDecimal value, int digits) {
        return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= digits
                && value.compareTo(new BigDecimal("10000000000000000")) < 0;
    }

    static Quote quote(List<Tier> tiers, BigDecimal payout) {
        for (Tier tier : tiers) {
            if (payout.compareTo(tier.minimumPayout()) >= 0
                    && (tier.upperLimit() == null || payout.compareTo(tier.upperLimit()) < 0)) {
                return new Quote(payout, tier.fee());
            }
        }
        return new Quote(payout, BigDecimal.ZERO);
    }

    static Quote maximum(List<Tier> tiers, BigDecimal available, int digits) {
        available = available.setScale(digits, java.math.RoundingMode.DOWN);
        BigDecimal step = BigDecimal.ONE.movePointLeft(digits);
        if (tiers.isEmpty()) return new Quote(available, BigDecimal.ZERO);
        Quote best = new Quote(BigDecimal.ZERO, BigDecimal.ZERO);
        for (Tier tier : tiers) {
            BigDecimal payout = available.subtract(tier.fee());
            if (tier.upperLimit() != null) payout = payout.min(tier.upperLimit().subtract(step));
            if (payout.compareTo(tier.minimumPayout()) >= 0 && payout.compareTo(best.payout()) > 0) {
                best = new Quote(payout, tier.fee());
            }
        }
        return best;
    }

    record Tier(BigDecimal minimumPayout, BigDecimal upperLimit, BigDecimal fee) {}
    record Quote(BigDecimal payout, BigDecimal fee) {
        public BigDecimal totalDebit() { return payout.add(fee).setScale(2); }
    }
}
