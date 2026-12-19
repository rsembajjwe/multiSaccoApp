package com.methaltech.sacco.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AnnualDepositPolicyService {
    private static final int MAX_PREPAID_SHARES_PER_DEPOSIT = 3_660;
    private final JdbcTemplate jdbc;
    private final FinancialProductSourceService products;
    private final SharePurchaseService shares;

    PolicyView view(String tenantId, int year) {
        return new PolicyView(year, read(tenantId, year), products.contributionOptions(tenantId));
    }

    @Transactional
    Policy save(String tenantId, int year, Policy policy) {
        var options = options(tenantId);
        requireProduct(options, policy.sharePurpose(), true);
        if (policy.prepaid() != null) {
            var overflow = requireProduct(options, policy.prepaid().overflowPurpose(), false);
            if (!"savings".equals(overflow.category())) throw invalid("Choose a Savings product for overflow.");
            if (policy.prepaid().dailyLimit() != 1) {
                throw invalid("Prepaid shares must settle at one share per member per calendar day.");
            }
            BigDecimal configuredPrice = shares.price(tenantId);
            if (configuredPrice == null) throw conflict("Set the single share price before enabling prepaid shares.");
            if (configuredPrice.compareTo(policy.prepaid().price()) != 0) {
                throw invalid("The prepaid share price must match the SACCO single share price ("
                        + configuredPrice.stripTrailingZeros().toPlainString() + ").");
            }
        }
        var seen = new HashSet<String>();
        BigDecimal total = BigDecimal.ZERO;
        for (var line : policy.lines()) {
            requireProduct(options, line.purpose(), false);
            if (!seen.add(line.purpose())) throw invalid("Each allocation product may be listed once.");
            total = total.add(line.percentage());
        }
        if (total.compareTo(BigDecimal.valueOf(100)) != 0) throw invalid("Allocation percentages must total 100%.");

        jdbc.update("""
                INSERT INTO sacco_annual_deposit_policies (tenant_id, policy_year, share_required, share_purpose)
                VALUES (?, ?, ?, ?) ON CONFLICT (tenant_id, policy_year) DO UPDATE
                SET share_required = excluded.share_required, share_purpose = excluded.share_purpose
                """, tenantId, year, policy.shareRequired(), policy.sharePurpose());
        var prepaid = policy.prepaid();
        jdbc.update("""
                UPDATE sacco_annual_deposit_policies
                SET prepaid_share_price = ?, daily_share_limit = ?, overflow_savings_purpose = ?
                WHERE tenant_id = ? AND policy_year = ?
                """, prepaid == null ? null : prepaid.price(), prepaid == null ? null : prepaid.dailyLimit(),
                prepaid == null ? null : prepaid.overflowPurpose(), tenantId, year);
        jdbc.update("DELETE FROM sacco_annual_deposit_allocations WHERE tenant_id = ? AND policy_year = ?", tenantId, year);
        jdbc.batchUpdate("""
                INSERT INTO sacco_annual_deposit_allocations (tenant_id, policy_year, purpose, percentage)
                VALUES (?, ?, ?, ?)
                """, policy.lines().stream().map(line -> new Object[]{tenantId, year, line.purpose(), line.percentage()}).toList());
        return policy;
    }

    Quote quote(String tenantId, String memberId, BigDecimal amount, boolean includeShare) {
        LocalDate today = SharePurchaseService.today();
        Policy policy = read(tenantId, today.getYear());
        if (policy == null) throw conflict("The Chairperson must set this year's deposit allocation first.");
        var options = options(tenantId);
        var share = requireProduct(options, policy.sharePurpose(), true);
        if (policy.prepaid() != null) {
            return prepaidQuote(tenantId, memberId, amount, today, policy.prepaid(), share, options,
                    policy.shareRequired() || includeShare);
        }
        BigDecimal price = shares.price(tenantId);
        boolean occupied = shares.occupied(tenantId, memberId, today);
        boolean chargeShare = (policy.shareRequired() || includeShare) && !occupied;
        if (chargeShare && price == null) throw conflict("The Chairperson must set the single share value first.");
        if (chargeShare && amount.compareTo(price) < 0) throw invalid("The deposit must cover one share under this allocation.");
        var result = new ArrayList<Allocation>();
        BigDecimal remaining = amount;
        if (chargeShare) {
            result.add(new Allocation(share.purpose(), share.name(), price));
            remaining = amount.subtract(price);
        }
        BigDecimal runningPercentage = BigDecimal.ZERO;
        BigDecimal assigned = BigDecimal.ZERO;
        for (var line : policy.lines()) {
            var product = requireProduct(options, line.purpose(), false);
            runningPercentage = runningPercentage.add(line.percentage());
            BigDecimal next = remaining.multiply(runningPercentage).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
            if (next.compareTo(assigned) > 0) result.add(new Allocation(product.purpose(), product.name(), next.subtract(assigned)));
            assigned = next;
        }
        if (assigned.compareTo(remaining) != 0) throw conflict("The allocation changed. Ask the Chairperson to review this year's percentages.");
        String shareStatus = chargeShare ? "included" : occupied ? "daily_limit_reached" : "optional_not_selected";
        String details = result.stream().map(line -> line.purpose() + "=" + line.amount().toPlainString())
                .collect(Collectors.joining(","));
        return new Quote(today, amount, shareStatus, List.copyOf(result), fingerprint(memberId + "|" + today + "|" + details),
                List.of(), null, null);
    }

    private Quote prepaidQuote(String tenantId, String memberId, BigDecimal amount, LocalDate today,
            Prepaid prepaid, FinancialProductSourceService.ContributionOption share,
            Map<String, FinancialProductSourceService.ContributionOption> options, boolean allocateShares) {
        var overflow = requireProduct(options, prepaid.overflowPurpose(), false);
        if (!"savings".equals(overflow.category())) throw conflict("The overflow product must be an active Savings product.");
        BigDecimal configuredPrice = shares.price(tenantId);
        if (configuredPrice == null) throw conflict("The Chairperson must set the single share price first.");
        if (configuredPrice.compareTo(prepaid.price()) != 0) {
            throw conflict("The annual share price no longer matches the SACCO single share price. Ask the Chairperson to update it.");
        }
        var occupied = new HashSet<>(jdbc.query("""
                SELECT purchase_day, slot FROM sacco_prepaid_share_slots WHERE tenant_id = ? AND member_id = ?
                  AND purchase_day >= ? AND reversed_at IS NULL
                UNION
                SELECT share_purchase_day, share_purchase_slot FROM financial_transactions
                  WHERE tenant_id = ? AND member_id = ? AND share_purchase_day >= ?
                  AND status IN ('posted', 'pending_approval')
                UNION
                SELECT share_purchase_day, 1 FROM mobile_money_payment_requests
                  WHERE tenant_id = ? AND member_id = ? AND share_purchase_day >= ?
                  AND status NOT IN ('failed', 'expired', 'cancelled', 'rejected')
                """, (row, i) -> new Slot(row.getObject(1, LocalDate.class), row.getInt(2)),
                tenantId, memberId, today, tenantId, memberId, today, tenantId, memberId, today));
        var plan = allocateShares ? plan(today, amount, configuredPrice, prepaid.dailyLimit(), occupied)
                : new Plan(List.of(), amount);
        List<Allocation> allocations = allocateShares ? List.of()
                : List.of(new Allocation(overflow.purpose(), overflow.name(), amount));
        String details = memberId + "|" + today + "|" + share.purpose() + "|" + configuredPrice + "|"
                + overflow.purpose() + "|" + allocateShares + "|" + plan.slots();
        return new Quote(today, amount, allocateShares ? "prepaid" : "optional_not_selected", allocations,
                fingerprint(details), plan.slots(), share.purpose(), configuredPrice);
    }

    static Plan plan(LocalDate today, BigDecimal amount, BigDecimal price, int dailyLimit, java.util.Set<Slot> occupied) {
        if (dailyLimit != 1) throw invalid("Prepaid shares must settle at one share per member per calendar day.");
        if (amount == null || amount.signum() <= 0 || price == null || price.signum() <= 0) {
            throw invalid("Share amount and share price must be greater than zero.");
        }
        BigDecimal[] division = amount.divideAndRemainder(price);
        if (division[1].signum() != 0) {
            throw invalid("A share deposit must be an exact multiple of one share (UGX "
                    + price.stripTrailingZeros().toPlainString() + "). No remainder is allowed.");
        }
        final int shares;
        try {
            shares = division[0].intValueExact();
        } catch (ArithmeticException tooManyShares) {
            throw invalid("The share deposit contains too many shares to schedule.");
        }
        if (shares > MAX_PREPAID_SHARES_PER_DEPOSIT) {
            throw invalid("A single deposit cannot schedule more than " + MAX_PREPAID_SHARES_PER_DEPOSIT + " shares.");
        }
        var slots = new ArrayList<Slot>();
        for (LocalDate day = today; slots.size() < shares; day = day.plusDays(1)) {
            var slot = new Slot(day, 1);
            if (!occupied.contains(slot)) slots.add(slot);
        }
        return new Plan(List.copyOf(slots), BigDecimal.ZERO);
    }

    boolean receiptExists(String tenantId, String reference, String memberId, BigDecimal amount, boolean includeShare) {
        var rows = jdbc.query("""
                SELECT member_id, amount, include_share, reversed_at
                FROM sacco_split_cash_receipts WHERE tenant_id = ? AND reference = ?
                """, (row, i) -> new CashReceipt(row.getString("member_id"), row.getBigDecimal("amount"),
                row.getBoolean("include_share"), row.getTimestamp("reversed_at") != null), tenantId, reference);
        if (rows.isEmpty()) return false;
        var receipt = rows.get(0);
        if (receipt.reversed()) throw conflict("This split deposit was reversed and its reference cannot be reused.");
        if (!receipt.memberId().equals(memberId) || receipt.amount().compareTo(amount) != 0 || receipt.includeShare() != includeShare) {
            throw conflict("This split deposit reference is already in use.");
        }
        return true;
    }

    boolean reserveReceipt(String tenantId, String reference, String memberId, BigDecimal amount, boolean includeShare) {
        return jdbc.update("""
                INSERT INTO sacco_split_cash_receipts (tenant_id, reference, member_id, amount, include_share)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (tenant_id, reference) DO NOTHING
                """, tenantId, reference, memberId, amount, includeShare) == 1;
    }

    void recordPrepaidSlot(String tenantId, String memberId, String receipt, String reference, String userId,
            Quote quote, Slot slot, String transactionId) {
        jdbc.update("""
                INSERT INTO sacco_prepaid_share_slots (tenant_id, member_id, receipt_reference, transaction_reference,
                    received_by, purchase_day, slot, purpose, amount, posted_transaction_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, tenantId, memberId, receipt, reference, userId, slot.date(), slot.index(),
                quote.sharePurpose(), quote.sharePrice(), transactionId);
    }

    private Policy read(String tenantId, int year) {
        return jdbc.query("""
                SELECT p.share_required, p.share_purpose, l.purpose, l.percentage,
                    p.prepaid_share_price, p.daily_share_limit, p.overflow_savings_purpose
                FROM sacco_annual_deposit_policies p JOIN sacco_annual_deposit_allocations l
                    ON l.tenant_id = p.tenant_id AND l.policy_year = p.policy_year
                WHERE p.tenant_id = ? AND p.policy_year = ? ORDER BY l.purpose
                """, rows -> {
            if (!rows.next()) return null;
            boolean required = rows.getBoolean("share_required");
            String purpose = rows.getString("share_purpose");
            var price = rows.getBigDecimal("prepaid_share_price");
            var prepaid = price == null ? null : new Prepaid(price, rows.getInt("daily_share_limit"),
                    rows.getString("overflow_savings_purpose"));
            var lines = new ArrayList<PolicyLine>();
            do {
                lines.add(new PolicyLine(rows.getString("purpose"), rows.getBigDecimal("percentage")));
            } while (rows.next());
            return new Policy(required, purpose, List.copyOf(lines), prepaid);
        }, tenantId, year);
    }

    private Map<String, FinancialProductSourceService.ContributionOption> options(String tenantId) {
        return products.contributionOptions(tenantId).stream()
                .collect(Collectors.toMap(FinancialProductSourceService.ContributionOption::purpose, Function.identity(), (first, second) -> first));
    }

    private static FinancialProductSourceService.ContributionOption requireProduct(
            Map<String, FinancialProductSourceService.ContributionOption> options, String purpose, boolean share) {
        var option = options.get(purpose);
        if (option == null || share != "shares".equals(option.category())) {
            throw invalid(share ? "Choose an active share product." : "Choose an active Savings or Welfare product for the remainder.");
        }
        return option;
    }

    private static String fingerprint(String details) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(details.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static SharePurchaseService.PurchaseException invalid(String message) {
        return new SharePurchaseService.PurchaseException(HttpStatus.BAD_REQUEST, message);
    }

    private static SharePurchaseService.PurchaseException conflict(String message) {
        return new SharePurchaseService.PurchaseException(HttpStatus.CONFLICT, message);
    }

    record Policy(boolean shareRequired, @NotBlank String sharePurpose,
            @NotEmpty @Size(max = 20) List<@NotNull @Valid PolicyLine> lines, @Valid Prepaid prepaid) {
        Policy(boolean shareRequired, String sharePurpose, List<PolicyLine> lines) {
            this(shareRequired, sharePurpose, lines, null);
        }
    }
    record Prepaid(@NotNull @DecimalMin("0.01") @Digits(integer = 16, fraction = 2) BigDecimal price,
            @Min(1) @Max(1) int dailyLimit, @NotBlank String overflowPurpose) {}
    record PolicyLine(@NotBlank String purpose, @NotNull @DecimalMin("0.01") @Digits(integer = 3, fraction = 2)
            BigDecimal percentage) {}
    record PolicyView(int year, Policy policy, List<FinancialProductSourceService.ContributionOption> products) {}
    record Allocation(String purpose, String name, BigDecimal amount) {}
    record Quote(LocalDate date, BigDecimal amount, String shareStatus, List<Allocation> allocations, String quoteToken,
            List<Slot> shareSlots, String sharePurpose, BigDecimal sharePrice) {}
    record Slot(LocalDate date, int index) {}
    record Plan(List<Slot> slots, BigDecimal overflow) {}
    private record CashReceipt(String memberId, BigDecimal amount, boolean includeShare, boolean reversed) {}
}
