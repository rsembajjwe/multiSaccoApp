package com.methaltech.sacco.finance;

import com.methaltech.sacco.member.Member;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class SharePurchaseService {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    public static final int MAX_SHARES_PER_DEPOSIT = 3660;
    private static final long MAX_OPENING_SHARES_PER_MEMBER = 100_000;
    private final JdbcTemplate jdbc;
    private final FinancialProductSourceService products;

    public BigDecimal price(String tenantId) {
        return jdbc.query("SELECT unit_price FROM tenant_share_settings WHERE tenant_id = ?",
                (row, i) -> row.getBigDecimal(1), tenantId).stream().findFirst().orElse(null);
    }

    void setPrice(String tenantId, BigDecimal price) {
        jdbc.update("""
                INSERT INTO tenant_share_settings (tenant_id, unit_price) VALUES (?, ?)
                ON CONFLICT (tenant_id) DO UPDATE SET unit_price = excluded.unit_price
                """, tenantId, price);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public LocalDate reserve(String tenantId, String memberId, String type, BigDecimal amount) {
        DepositTerms terms = depositTerms(tenantId, type, amount);
        if (terms == null) return null;
        jdbc.queryForObject("SELECT id FROM members WHERE tenant_id = ? AND id = ? FOR UPDATE",
                String.class, tenantId, memberId);
        if (terms.units() != 1) {
            throw new PurchaseException(HttpStatus.BAD_REQUEST,
                    "Use the share-deposit scheduler when buying more than one share.");
        }
        LocalDate today = today();
        if (occupied(tenantId, memberId, today)) throw new PurchaseException(HttpStatus.CONFLICT,
                "This member already has a share purchase or a pending share payment for today.");
        return today;
    }

    public boolean isSharePurpose(String tenantId, String type) {
        return "share_purchase".equals(products.sourceTransactionType(tenantId, type));
    }

    public DepositTerms depositTerms(String tenantId, String type, BigDecimal amount) {
        if (!isSharePurpose(tenantId, type)) return null;
        BigDecimal unitPrice = price(tenantId);
        if (unitPrice == null) {
            throw new PurchaseException(HttpStatus.CONFLICT, "The Chairperson must set the price of one share first.");
        }
        if (amount == null || amount.signum() <= 0) {
            throw invalid("Share deposit amount must be greater than zero.");
        }
        BigDecimal[] division = amount.divideAndRemainder(unitPrice);
        if (division[1].signum() != 0) {
            throw invalid("A share deposit must be an exact multiple of one share (UGX "
                    + unitPrice.stripTrailingZeros().toPlainString() + "). No remainder is allowed.");
        }
        final int units;
        try {
            units = division[0].intValueExact();
        } catch (ArithmeticException tooMany) {
            throw invalid("The share deposit contains too many shares to schedule.");
        }
        if (units < 1 || units > MAX_SHARES_PER_DEPOSIT) {
            throw invalid("A single deposit can schedule between 1 and " + MAX_SHARES_PER_DEPOSIT + " shares.");
        }
        return new DepositTerms(unitPrice, units);
    }

    public DepositQuote quoteDeposit(String tenantId, String memberId, String purpose, BigDecimal amount) {
        DepositTerms terms = depositTerms(tenantId, purpose, amount);
        if (terms == null) throw invalid("Choose an active Shares product.");
        return scheduleDeposit(tenantId, memberId, purpose, amount, terms);
    }

    /**
     * Quotes several share-product allocations as one atomic deposit. Dates already assigned to an
     * earlier allocation in the same quote are treated as occupied for the allocations that follow,
     * so two share products can never receive the same member/day slot.
     */
    public List<DepositQuote> quoteCompositeDeposits(
            String tenantId,
            String memberId,
            List<DepositAllocation> allocations) {
        if (allocations == null || allocations.isEmpty()) return List.of();
        var plans = new ArrayList<DepositPlan>(allocations.size());
        int totalUnits = 0;
        for (DepositAllocation allocation : allocations) {
            if (allocation == null) throw invalid("Choose an active Shares product.");
            DepositTerms terms = depositTerms(tenantId, allocation.purpose(), allocation.amount());
            if (terms == null) throw invalid("Choose an active Shares product.");
            try {
                totalUnits = Math.addExact(totalUnits, terms.units());
            } catch (ArithmeticException tooMany) {
                throw invalid("The share deposit contains too many shares to schedule.");
            }
            if (totalUnits > MAX_SHARES_PER_DEPOSIT) {
                throw invalid("A single deposit can schedule between 1 and "
                        + MAX_SHARES_PER_DEPOSIT + " shares across all share products.");
            }
            plans.add(new DepositPlan(allocation, terms));
        }
        var occupied = occupiedDays(tenantId, memberId, today());
        var quotes = new ArrayList<DepositQuote>(plans.size());
        for (DepositPlan plan : plans) {
            DepositAllocation allocation = plan.allocation();
            DepositQuote quote = scheduleDeposit(
                    tenantId, memberId, allocation.purpose(), allocation.amount(), plan.terms(), occupied);
            quote.slots().forEach(slot -> occupied.add(slot.date()));
            quotes.add(quote);
        }
        return List.copyOf(quotes);
    }

    public DepositQuote quoteFundedDeposit(String tenantId, String memberId, String purpose, BigDecimal amount,
            BigDecimal agreedUnitPrice, int agreedUnits) {
        if (!isSharePurpose(tenantId, purpose)) throw invalid("The funded payment is not for an active Shares product.");
        if (agreedUnitPrice == null || agreedUnitPrice.signum() <= 0 || agreedUnits < 1
                || agreedUnits > MAX_SHARES_PER_DEPOSIT
                || amount == null || amount.compareTo(agreedUnitPrice.multiply(BigDecimal.valueOf(agreedUnits))) != 0) {
            throw new PurchaseException(HttpStatus.CONFLICT,
                    "The confirmed share payment no longer matches its agreed share price and quantity.");
        }
        return scheduleDeposit(tenantId, memberId, purpose, amount,
                new DepositTerms(agreedUnitPrice, agreedUnits));
    }

    private DepositQuote scheduleDeposit(String tenantId, String memberId, String purpose, BigDecimal amount,
            DepositTerms terms) {
        LocalDate start = today();
        return scheduleDeposit(tenantId, memberId, purpose, amount, terms, occupiedDays(tenantId, memberId, start));
    }

    private DepositQuote scheduleDeposit(String tenantId, String memberId, String purpose, BigDecimal amount,
            DepositTerms terms, Set<LocalDate> occupied) {
        LocalDate start = today();
        var slots = new ArrayList<DepositSlot>(terms.units());
        for (LocalDate day = start; slots.size() < terms.units(); day = day.plusDays(1)) {
            if (!occupied.contains(day)) slots.add(new DepositSlot(day));
        }
        String details = tenantId + "|" + memberId + "|" + purpose + "|" + canonical(amount) + "|"
                + canonical(terms.unitPrice()) + "|" + slots;
        return new DepositQuote(start, purpose, amount, terms.unitPrice(), terms.units(), List.copyOf(slots),
                fingerprint(details));
    }

    private HashSet<LocalDate> occupiedDays(String tenantId, String memberId, LocalDate from) {
        return new HashSet<>(jdbc.query("""
                SELECT purchase_day FROM sacco_prepaid_share_slots
                  WHERE tenant_id = ? AND member_id = ? AND purchase_day >= ? AND reversed_at IS NULL
                UNION
                SELECT share_purchase_day FROM financial_transactions
                  WHERE tenant_id = ? AND member_id = ? AND share_purchase_day >= ?
                    AND status IN ('posted', 'pending_approval')
                UNION
                SELECT share_purchase_day FROM mobile_money_payment_requests
                  WHERE tenant_id = ? AND member_id = ? AND share_purchase_day >= ?
                    AND status NOT IN ('failed', 'expired', 'cancelled', 'rejected')
                """, (row, index) -> row.getObject(1, LocalDate.class),
                tenantId, memberId, from, tenantId, memberId, from, tenantId, memberId, from));
    }

    public DepositReceipt receipt(String tenantId, String reference, String memberId, String purpose,
            BigDecimal amount, String channel) {
        var rows = jdbc.query("""
                SELECT member_id, purpose, amount, unit_price, share_units, first_purchase_day,
                    last_purchase_day, channel, payment_request_id
                FROM sacco_share_deposit_receipts WHERE tenant_id = ? AND reference = ?
                """, (row, index) -> new DepositReceipt(reference, row.getString("member_id"), row.getString("purpose"),
                        row.getBigDecimal("amount"), row.getBigDecimal("unit_price"), row.getInt("share_units"),
                        row.getObject("first_purchase_day", LocalDate.class),
                        row.getObject("last_purchase_day", LocalDate.class), row.getString("channel"),
                        row.getString("payment_request_id")), tenantId, reference);
        if (rows.isEmpty()) return null;
        DepositReceipt receipt = rows.get(0);
        if (!receipt.memberId().equals(memberId) || !receipt.purpose().equals(purpose)
                || receipt.amount().compareTo(amount) != 0 || !receipt.channel().equals(channel)) {
            throw new PurchaseException(HttpStatus.CONFLICT, "This share-deposit reference is already in use.");
        }
        return receipt;
    }

    public boolean reserveReceipt(String tenantId, String reference, String memberId, DepositQuote quote,
            String channel, String paymentRequestId) {
        return jdbc.update("""
                INSERT INTO sacco_share_deposit_receipts (tenant_id, reference, member_id, purpose, amount,
                    unit_price, share_units, first_purchase_day, last_purchase_day, channel, payment_request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (tenant_id, reference) DO NOTHING
                """, tenantId, reference, memberId, quote.purpose(), quote.amount(), quote.unitPrice(),
                quote.shareUnits(), quote.slots().get(0).date(), quote.slots().get(quote.slots().size() - 1).date(),
                channel, paymentRequestId) == 1;
    }

    public void recordFundedSlot(String tenantId, String memberId, String receiptReference,
            String transactionReference, String receivedBy, DepositQuote quote, DepositSlot slot,
            String postedTransactionId, String channel, String paymentRequestId) {
        jdbc.update("""
                INSERT INTO sacco_prepaid_share_slots (tenant_id, member_id, receipt_reference,
                    transaction_reference, received_by, purchase_day, slot, purpose, amount,
                    posted_transaction_id, source_channel, source_payment_request_id)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?)
                """, tenantId, memberId, receiptReference, transactionReference, receivedBy, slot.date(),
                quote.purpose(), quote.unitPrice(), postedTransactionId, channel, paymentRequestId);
    }

    boolean occupied(String tenantId, String memberId, LocalDate day) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM financial_transactions
                    WHERE tenant_id = ? AND member_id = ? AND share_purchase_day = ?
                      AND status IN ('pending_approval', 'posted')
                    UNION ALL
                    SELECT 1 FROM mobile_money_payment_requests
                    WHERE tenant_id = ? AND member_id = ? AND share_purchase_day = ?
                      AND status NOT IN ('failed', 'expired', 'cancelled', 'rejected')
                    UNION ALL
                    SELECT 1 FROM sacco_prepaid_share_slots
                    WHERE tenant_id = ? AND member_id = ? AND purchase_day = ? AND reversed_at IS NULL
                )
                """, Boolean.class, tenantId, memberId, day, tenantId, memberId, day, tenantId, memberId, day));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Register register(Member member, YearMonth month) {
        return register(member, month, null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Register register(Member member, YearMonth month, String filter) {
        LocalDate from = month.atDay(1);
        LocalDate until = month.plusMonths(1).atDay(1);
        String tenantId = member.getTenantId();
        String memberId = member.getId();
        String product = filter == null ? "" : filter.strip().toLowerCase(Locale.ROOT);
        var configured = new LinkedHashMap<String, String>();
        products.fundProducts(tenantId).forEach((code, fund) -> {
            if (code != null && !code.isBlank() && "shares".equals(fund.category())) {
                configured.put(code.toLowerCase(Locale.ROOT), fund.name());
            }
        });
        configured.putIfAbsent("shares", "Ordinary Shares");
        var productTotals = jdbc.query(MOVEMENTS + """
                SELECT product_code,
                    coalesce(sum(units) FILTER (WHERE movement_date < ? OR (opening_entry AND movement_date < ?)), 0) AS opening,
                    coalesce(sum(units), 0) AS current_units, coalesce(sum(amount), 0) AS tracked_value
                FROM movements GROUP BY product_code
                """, (row, i) -> new ProductTotals(row.getString("product_code"), row.getLong("opening"),
                row.getLong("current_units"), row.getBigDecimal("tracked_value")), tenantId, memberId, tenantId, memberId, from, until);
        productTotals.forEach(total -> configured.putIfAbsent(total.code(), total.code()));
        if (!product.isEmpty() && !configured.containsKey(product)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a share product for this SACCO.");
        }
        var choices = configured.entrySet().stream().map(entry -> new Product(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(Product::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Product::code))
                .toList();
        OpeningPlan openingPlan = openingPlan(tenantId, memberId);
        List<OpeningAllocation> selectedOpeningAllocations = openingPlan.allocations().stream()
                .filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .toList();
        List<OpeningRow> selectedOpeningRows = openingPlan.rows().stream()
                .filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .toList();
        List<Entry> entries = jdbc.query(MOVEMENTS + """
                SELECT movement_date, reference, amount, units, product_code FROM movements
                WHERE NOT opening_entry AND movement_date >= ? AND movement_date < ? AND (? = '' OR product_code = ?)
                ORDER BY movement_date DESC, reference
                """, (row, i) -> new Entry(row.getObject("movement_date", LocalDate.class), row.getString("reference"),
                row.getBigDecimal("amount"), row.getInt("units"),
                configured.get(row.getString("product_code"))), tenantId, memberId, tenantId, memberId, from, until, product, product);
        List<PurchaseShareDay> allPurchaseDays = jdbc.query(PURCHASES + """
                SELECT p.share_purchase_day, EXISTS (
                    SELECT 1 FROM financial_transactions r
                    WHERE r.tenant_id = p.tenant_id AND r.member_id = p.member_id
                        AND r.original_transaction_id = p.id AND r.status = 'posted'
                ) AS reversed, p.product_code
                FROM purchases p
                ORDER BY p.share_purchase_day
                """, (row, i) -> new PurchaseShareDay(row.getObject("share_purchase_day", LocalDate.class),
                        row.getBoolean("reversed"), row.getString("product_code")), tenantId, memberId);
        List<ShareDay> purchaseDays = allPurchaseDays.stream()
                .filter(row -> !row.date().isBefore(from) && row.date().isBefore(until))
                .filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .map(row -> new ShareDay(row.date(), row.reversed()))
                .toList();
        List<ScheduledShare> allScheduledShares = jdbc.query("""
                SELECT purchase_day, purpose FROM sacco_prepaid_share_slots
                WHERE tenant_id = ? AND member_id = ? AND posted_transaction_id IS NULL AND reversed_at IS NULL
                ORDER BY purchase_day
                """, (row, i) -> new ScheduledShare(row.getObject("purchase_day", LocalDate.class),
                        shareProductCode(row.getString("purpose"))), tenantId, memberId);
        List<ScheduledShareDay> scheduledDays = allScheduledShares.stream()
                .filter(row -> !row.date().isBefore(from) && row.date().isBefore(until))
                .filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .map(row -> new ScheduledShareDay(row.date()))
                .toList();
        List<OpeningShareDay> openingDays = selectedOpeningAllocations.stream()
                .filter(row -> !row.date().isBefore(from) && row.date().isBefore(until))
                .map(row -> new OpeningShareDay(row.date(), row.reference(), row.unitPrice(),
                        configured.getOrDefault(row.productCode(), row.productCode()), row.sequence(), row.total()))
                .toList();
        var selectedTotals = productTotals.stream().filter(total -> product.isEmpty() || product.equals(total.code())).toList();
        long openingUnitsIncludedByLegacyQuery = selectedOpeningRows.stream()
                .filter(row -> row.effectiveOn().isBefore(until))
                .mapToLong(OpeningRow::units)
                .sum();
        long datedOpeningBeforePeriod = selectedOpeningAllocations.stream()
                .filter(row -> row.date().isBefore(from))
                .count();
        long opening = Math.addExact(Math.subtractExact(
                selectedTotals.stream().mapToLong(ProductTotals::opening).sum(), openingUnitsIncludedByLegacyQuery),
                datedOpeningBeforePeriod);
        long count = selectedTotals.stream().mapToLong(ProductTotals::currentUnits).sum();
        BigDecimal tracked = selectedTotals.stream().map(ProductTotals::trackedValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalBalance = jdbc.queryForObject(
                "SELECT shares_balance FROM members WHERE tenant_id = ? AND id = ?", BigDecimal.class, tenantId, memberId);
        BigDecimal balance = product.isEmpty() ? totalBalance
                : productBalance(tenantId, memberId, product, configured.keySet(), totalBalance);
        long bought = entries.stream().filter(entry -> entry.units() == 1).count();
        long reversed = entries.size() - bought;
        long openingDated = openingDays.size();
        var calendarMonths = new TreeSet<YearMonth>();
        selectedOpeningAllocations.forEach(row -> calendarMonths.add(YearMonth.from(row.date())));
        allPurchaseDays.stream().filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .forEach(row -> calendarMonths.add(YearMonth.from(row.date())));
        allScheduledShares.stream().filter(row -> product.isEmpty() || product.equals(row.productCode()))
                .forEach(row -> calendarMonths.add(YearMonth.from(row.date())));
        return new Register(month.toString(), price(tenantId), count, balance, balance.subtract(tracked),
                opening, bought, reversed, Math.addExact(Math.addExact(opening, openingDated), bought - reversed),
                entries, choices, product, purchaseDays, scheduledDays, openingDays, openingDated,
                calendarMonths.stream().map(YearMonth::toString).toList());
    }

    private OpeningPlan openingPlan(String tenantId, String memberId) {
        List<OpeningRow> rows = jdbc.query("""
                SELECT effective_on, units, product_code, source_reference, unit_price
                FROM member_share_openings
                WHERE tenant_id = ? AND member_id = ?
                ORDER BY effective_on, product_code, source_reference
                """, (row, index) -> new OpeningRow(row.getObject("effective_on", LocalDate.class),
                        row.getLong("units"), normalizeProductCode(row.getString("product_code")),
                        row.getString("source_reference"), row.getBigDecimal("unit_price")), tenantId, memberId);
        if (rows.isEmpty()) return new OpeningPlan(List.of(), List.of());
        long total = rows.stream().mapToLong(OpeningRow::units).sum();
        if (total > MAX_OPENING_SHARES_PER_MEMBER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The opening share quantity is too large to place safely on the daily calendar.");
        }
        Set<LocalDate> occupied = new HashSet<>(jdbc.query("""
                SELECT share_purchase_day FROM financial_transactions
                WHERE tenant_id = ? AND member_id = ? AND share_purchase_day IS NOT NULL
                    AND status IN ('pending_approval', 'posted')
                UNION
                SELECT purchase_day FROM sacco_prepaid_share_slots
                WHERE tenant_id = ? AND member_id = ? AND reversed_at IS NULL
                """, (row, index) -> row.getObject(1, LocalDate.class), tenantId, memberId, tenantId, memberId));
        var allocations = new ArrayList<OpeningAllocation>(Math.toIntExact(total));
        for (OpeningRow row : rows) {
            LocalDate day = row.effectiveOn();
            for (long sequence = 1; sequence <= row.units(); sequence++) {
                while (occupied.contains(day)) day = day.plusDays(1);
                allocations.add(new OpeningAllocation(day, row.productCode(), row.reference(), row.unitPrice(),
                        sequence, row.units()));
                occupied.add(day);
                day = day.plusDays(1);
            }
        }
        return new OpeningPlan(List.copyOf(rows), List.copyOf(allocations));
    }

    private static String shareProductCode(String purpose) {
        String normalized = purpose == null ? "" : purpose.strip().toLowerCase(Locale.ROOT);
        if ("share_purchase".equals(normalized)) return "shares";
        return normalized.endsWith("_contribution")
                ? normalized.substring(0, normalized.length() - "_contribution".length())
                : normalized;
    }

    private static String normalizeProductCode(String productCode) {
        String normalized = productCode == null ? "" : productCode.strip().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? "shares" : normalized;
    }

    private BigDecimal productBalance(String tenantId, String memberId, String product,
            java.util.Set<String> shareCodes, BigDecimal totalBalance) {
        if (!"shares".equals(product)) {
            return jdbc.query("""
                    SELECT balance FROM member_fund_balances WHERE tenant_id = ? AND member_id = ? AND fund_code = ?
                    """, (row, i) -> row.getBigDecimal(1), tenantId, memberId, product)
                    .stream().findFirst().orElse(BigDecimal.ZERO);
        }
        var allocated = jdbc.query("""
                SELECT fund_code, balance FROM member_fund_balances WHERE tenant_id = ? AND member_id = ?
                """, (row, i) -> new ProductBalance(row.getString("fund_code"), row.getBigDecimal("balance")),
                tenantId, memberId);
        return totalBalance.subtract(allocated.stream()
                .filter(row -> !"shares".equals(row.code()) && shareCodes.contains(row.code()))
                .map(ProductBalance::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static final String PURCHASES = """
            WITH purchases AS (
                SELECT id, tenant_id, member_id, posted_at, share_purchase_day, reference, amount,
                    CASE WHEN type = 'share_purchase' THEN 'shares'
                        ELSE regexp_replace(lower(type), '_contribution$', '') END AS product_code
                FROM financial_transactions
                WHERE tenant_id = ? AND member_id = ? AND share_purchase_day IS NOT NULL
                    AND status = 'posted' AND original_transaction_id IS NULL
            )
            """;

    private static final String MOVEMENTS = PURCHASES + """
            , movements AS (
                SELECT (posted_at AT TIME ZONE 'Africa/Kampala')::date AS movement_date, reference, amount,
                    1 AS units, product_code, false AS opening_entry FROM purchases
                UNION ALL
                SELECT (r.posted_at AT TIME ZONE 'Africa/Kampala')::date, r.reference, -p.amount, -1, p.product_code, false
                FROM purchases p JOIN financial_transactions r ON r.original_transaction_id = p.id
                    AND r.tenant_id = p.tenant_id AND r.member_id = p.member_id AND r.status = 'posted'
                UNION ALL
                SELECT effective_on, source_reference, amount, units, product_code, true
                FROM member_share_openings WHERE tenant_id = ? AND member_id = ?
            )
            """;

    static LocalDate today() { return LocalDate.now(KAMPALA); }

    public static YearMonth currentMonth() { return YearMonth.from(today()); }

    public static YearMonth registerPeriod(String month) {
        if (month == null) return currentMonth();
        try {
            YearMonth period = YearMonth.parse(month);
            if (period.getYear() >= 1900 && period.getYear() <= 9998) return period;
        } catch (DateTimeParseException invalid) {
            throw invalidRegisterPeriod();
        }
        throw invalidRegisterPeriod();
    }

    private static ResponseStatusException invalidRegisterPeriod() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid month in yyyy-MM format.");
    }

    private static PurchaseException invalid(String message) {
        return new PurchaseException(HttpStatus.BAD_REQUEST, message);
    }

    private static String fingerprint(String details) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(details.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String canonical(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    public static final class PurchaseException extends ResponseStatusException {
        PurchaseException(HttpStatus status, String message) { super(status, message); }
    }

    private record ProductTotals(String code, long opening, long currentUnits, BigDecimal trackedValue) {}
    private record ProductBalance(String code, BigDecimal amount) {}
    private record ScheduledShare(LocalDate date, String productCode) {}
    private record PurchaseShareDay(LocalDate date, boolean reversed, String productCode) {}
    private record OpeningRow(LocalDate effectiveOn, long units, String productCode, String reference,
            BigDecimal unitPrice) {}
    private record OpeningAllocation(LocalDate date, String productCode, String reference, BigDecimal unitPrice,
            long sequence, long total) {}
    private record OpeningPlan(List<OpeningRow> rows, List<OpeningAllocation> allocations) {}
    private record DepositPlan(DepositAllocation allocation, DepositTerms terms) {}
    public record DepositTerms(BigDecimal unitPrice, int units) {}
    public record DepositAllocation(String purpose, BigDecimal amount) {}
    public record DepositSlot(LocalDate date) {}
    public record DepositQuote(LocalDate date, String purpose, BigDecimal amount, BigDecimal unitPrice,
            int shareUnits, List<DepositSlot> slots, String quoteToken) {}
    public record DepositReceipt(String reference, String memberId, String purpose, BigDecimal amount,
            BigDecimal unitPrice, int shareUnits, LocalDate firstPurchaseDay, LocalDate lastPurchaseDay,
            String channel, String paymentRequestId) {}
    public record Product(String code, String name) {}
    public record ShareDay(LocalDate date, boolean reversed) {}
    public record ScheduledShareDay(LocalDate date) {}
    public record OpeningShareDay(LocalDate date, String reference, BigDecimal amount, String productName,
            long sequence, long total) {}
    public record Entry(LocalDate date, String reference, BigDecimal amount, int units, String productName) {}
    public record Register(String month, BigDecimal unitPrice, long shareCount, BigDecimal balance, BigDecimal legacyValue,
            long openingShares, long bought, long reversed, long closingShares, List<Entry> entries,
            List<Product> products, String productCode, List<ShareDay> purchaseDays,
            List<ScheduledShareDay> scheduledDays, List<OpeningShareDay> openingDays, long openingDated,
            List<String> calendarMonths) {}
}
