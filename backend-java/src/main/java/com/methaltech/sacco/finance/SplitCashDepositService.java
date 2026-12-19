package com.methaltech.sacco.finance;

import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.loan.LoanRepaymentRules;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Validates and fingerprints an explicit split-cash allocation before any financial row is posted.
 * The service deliberately derives transaction purposes from tenant-owned products instead of
 * trusting purposes submitted by the browser.
 */
@Service
@RequiredArgsConstructor
public class SplitCashDepositService {
    private static final int MAX_ALLOCATIONS = 100;
    private static final Pattern SPLIT_CHILD_REFERENCE = Pattern.compile(
            "^(" + ReferenceNumbers.SPLIT_CASH_REFERENCE_PATTERN + ")-(?:A|S)?\\d+$");

    private final JdbcTemplate jdbc;
    private final FinancialProductRepository productRepository;
    private final LoanRepository loanRepository;
    private final SharePurchaseService shares;

    Options options(String tenantId, String memberId) {
        List<Loan> outstandingLoans = repayableLoans(tenantId, memberId);
        Set<String> matchedLoanIds = new HashSet<>();
        BigDecimal sharePrice = shares.price(tenantId);
        List<Option> rows = new ArrayList<>();

        for (FinancialProduct product : productRepository.findByTenantIdOrderByProductTypeAscCodeAsc(tenantId)) {
            String category = normalized(product.getProductType());
            if (Set.of("savings", "shares", "welfare").contains(category)) {
                rows.add(contributionOption(product, category, sharePrice));
                continue;
            }
            if (!"loan".equals(category)) continue;

            List<Loan> matchingLoans = outstandingLoans.stream()
                    .filter(loan -> !matchedLoanIds.contains(loan.getId()))
                    .filter(loan -> productMatchesLoan(product, loan))
                    .toList();
            if (matchingLoans.isEmpty()) {
                rows.add(new Option(
                        "product:" + product.getId(),
                        product.getId(),
                        null,
                        "loan_repayment",
                        product.getName(),
                        "loan",
                        normalized(product.getStatus()),
                        false,
                        "This member has no outstanding balance for this loan product.",
                        BigDecimal.ZERO,
                        null));
                continue;
            }
            boolean multiple = matchingLoans.size() > 1;
            for (Loan loan : matchingLoans) {
                matchedLoanIds.add(loan.getId());
                rows.add(loanOption(product.getId(), product.getName(), loan, multiple));
            }
        }

        for (Loan loan : outstandingLoans) {
            if (!matchedLoanIds.contains(loan.getId())) {
                rows.add(loanOption(null, loan.getProduct(), loan, true));
            }
        }

        rows.sort(Comparator
                .comparingInt((Option option) -> categoryRank(option.category()))
                .thenComparing(option -> option.name().toLowerCase(Locale.ROOT))
                .thenComparing(Option::target));
        return new Options(List.copyOf(rows));
    }

    Quote quote(String tenantId, String memberId, BigDecimal amount, List<AllocationRequest> requested) {
        if (amount == null || amount.signum() <= 0) throw invalid("Cash received must be greater than zero.");
        if (requested == null || requested.isEmpty()) throw invalid("Allocate the cash to at least one product.");
        if (requested.size() > MAX_ALLOCATIONS) {
            throw invalid("A split cash deposit cannot contain more than " + MAX_ALLOCATIONS + " allocations.");
        }

        Map<String, Option> available = options(tenantId, memberId).products().stream()
                .collect(Collectors.toMap(Option::target, Function.identity(), (first, second) -> first));
        Map<String, AllocationRequest> unique = new LinkedHashMap<>();
        for (AllocationRequest request : requested) {
            if (request == null || request.target() == null || request.target().isBlank()) {
                throw invalid("Every allocation must identify a product.");
            }
            String target = request.target().trim();
            if (unique.putIfAbsent(target, request) != null) {
                throw invalid("Each product may be allocated only once.");
            }
        }

        List<Allocation> allocations = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        for (Map.Entry<String, AllocationRequest> entry : unique.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            Option option = available.get(entry.getKey());
            if (option == null) throw invalid("An allocation target is not available for this SACCO member.");
            if (!option.eligible()) throw conflict(option.unavailableReason());
            BigDecimal lineAmount = entry.getValue().amount();
            if (lineAmount == null || lineAmount.signum() <= 0) {
                throw invalid("Every selected product must receive an amount greater than zero.");
            }
            if (lineAmount.scale() > 2) throw invalid("Allocation amounts may have at most two decimal places.");
            if ("loan".equals(option.category()) && lineAmount.compareTo(option.maximumAmount()) > 0) {
                throw conflict("The allocation for " + option.name() + " exceeds its outstanding balance of UGX "
                        + option.maximumAmount().stripTrailingZeros().toPlainString() + ".");
            }
            if ("loan".equals(option.category())
                    && LoanRepaymentRules.belowMinimum(lineAmount, option.maximumAmount())) {
                throw invalid(LoanRepaymentRules.minimumMessage(option.maximumAmount()));
            }
            allocated = allocated.add(lineAmount);
            allocations.add(new Allocation(
                    option.target(),
                    option.productId(),
                    option.loanId(),
                    option.purpose(),
                    option.name(),
                    option.category(),
                    lineAmount,
                    option.maximumAmount(),
                    option.unitPrice(),
                    List.of()));
        }
        if (allocated.compareTo(amount) != 0) {
            BigDecimal difference = amount.subtract(allocated).abs();
            throw invalid("Allocated amounts must equal the cash received. Difference: UGX "
                    + difference.stripTrailingZeros().toPlainString() + ".");
        }

        List<Allocation> shareAllocations = allocations.stream()
                .filter(allocation -> "shares".equals(allocation.category()))
                .toList();
        List<SharePurchaseService.DepositQuote> shareQuotes = shares.quoteCompositeDeposits(
                tenantId,
                memberId,
                shareAllocations.stream()
                        .map(allocation -> new SharePurchaseService.DepositAllocation(
                                allocation.purpose(), allocation.amount()))
                        .toList());
        int shareIndex = 0;
        List<Allocation> quoted = new ArrayList<>(allocations.size());
        for (Allocation allocation : allocations) {
            if (!"shares".equals(allocation.category())) {
                quoted.add(allocation);
                continue;
            }
            SharePurchaseService.DepositQuote shareQuote = shareQuotes.get(shareIndex++);
            quoted.add(new Allocation(
                    allocation.target(),
                    allocation.productId(),
                    allocation.loanId(),
                    allocation.purpose(),
                    allocation.name(),
                    allocation.category(),
                    allocation.amount(),
                    allocation.maximumAmount(),
                    shareQuote.unitPrice(),
                    shareQuote.slots().stream().map(slot -> new Slot(slot.date())).toList()));
        }

        List<Allocation> result = List.copyOf(quoted);
        String quoteToken = fingerprint(tenantId + "|" + memberId + "|" + canonical(amount) + "|"
                + result.stream().map(SplitCashDepositService::canonical).collect(Collectors.joining("|")));
        return new Quote(amount, allocated, BigDecimal.ZERO, result, quoteToken);
    }

    boolean receiptExists(String tenantId, String reference, String memberId, BigDecimal amount, String quoteToken) {
        var rows = jdbc.query("""
                SELECT member_id, amount, allocation_fingerprint, reversed_at
                FROM sacco_split_cash_receipts WHERE tenant_id = ? AND reference = ?
                """, (row, index) -> new CashReceipt(
                        row.getString("member_id"),
                        row.getBigDecimal("amount"),
                        row.getString("allocation_fingerprint"),
                        row.getTimestamp("reversed_at") != null), tenantId, reference);
        if (rows.isEmpty()) return false;
        CashReceipt receipt = rows.get(0);
        if (receipt.reversed()) {
            throw conflict("This split deposit was reversed and its reference cannot be reused.");
        }
        if (!receipt.memberId().equals(memberId)
                || receipt.amount().compareTo(amount) != 0
                || receipt.allocationFingerprint() == null
                || !receipt.allocationFingerprint().equals(quoteToken)) {
            throw conflict("This split deposit reference is already in use.");
        }
        return true;
    }

    boolean reserveReceipt(String tenantId, String reference, String memberId, Quote quote) {
        boolean includesShares = quote.allocations().stream()
                .anyMatch(allocation -> "shares".equals(allocation.category()));
        return jdbc.update("""
                INSERT INTO sacco_split_cash_receipts
                    (tenant_id, reference, member_id, amount, include_share, allocation_fingerprint)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (tenant_id, reference) DO NOTHING
                """, tenantId, reference, memberId, quote.amount(), includesShares, quote.quoteToken()) == 1;
    }

    void recordShareSlot(
            String tenantId,
            String memberId,
            String receiptReference,
            String transactionReference,
            String receivedBy,
            Allocation allocation,
            Slot slot,
            String postedTransactionId) {
        jdbc.update("""
                INSERT INTO sacco_prepaid_share_slots (tenant_id, member_id, receipt_reference,
                    transaction_reference, received_by, purchase_day, slot, purpose, amount, posted_transaction_id)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
                """, tenantId, memberId, receiptReference, transactionReference, receivedBy, slot.date(),
                allocation.purpose(), allocation.unitPrice(), postedTransactionId);
    }

    List<ReceiptSummary> receipts(String tenantId, String memberId) {
        return jdbc.query("""
                SELECT reference, amount, created_at, reversed_at, reversal_reason
                FROM sacco_split_cash_receipts
                WHERE tenant_id = ? AND member_id = ?
                ORDER BY created_at DESC, reference DESC
                LIMIT 25
                """, (row, index) -> {
            String reference = row.getString("reference");
            Instant reversedAt = instant(row, "reversed_at");
            return new ReceiptSummary(
                    reference,
                    ReceiptNumbers.fromReference(reference),
                    row.getBigDecimal("amount"),
                    instant(row, "created_at"),
                    reversedAt == null ? "posted" : "reversed",
                    reversedAt,
                    row.getString("reversal_reason"));
        }, tenantId, memberId);
    }

    Receipt lockReceipt(String tenantId, String reference) {
        return jdbc.query("""
                SELECT member_id, amount, created_at, reversed_at, reversed_by, reversal_reason
                FROM sacco_split_cash_receipts
                WHERE tenant_id = ? AND reference = ?
                FOR UPDATE
                """, (row, index) -> new Receipt(
                        reference,
                        row.getString("member_id"),
                        row.getBigDecimal("amount"),
                        instant(row, "created_at"),
                        instant(row, "reversed_at"),
                        row.getString("reversed_by"),
                        row.getString("reversal_reason")), tenantId, reference)
                .stream().findFirst().orElse(null);
    }

    List<ShareSlot> lockShareSlots(String tenantId, String reference) {
        return jdbc.query("""
                SELECT transaction_reference, posted_transaction_id, amount, purchase_day, reversed_at
                FROM sacco_prepaid_share_slots
                WHERE tenant_id = ? AND receipt_reference = ?
                ORDER BY purchase_day, slot
                FOR UPDATE
                """, (row, index) -> new ShareSlot(
                        row.getString("transaction_reference"),
                        row.getString("posted_transaction_id"),
                        row.getBigDecimal("amount"),
                        row.getObject("purchase_day", LocalDate.class),
                        instant(row, "reversed_at")), tenantId, reference);
    }

    void markReversed(String tenantId, String reference, String userId, String reason, Instant reversedAt) {
        var sqlTimestamp = java.sql.Timestamp.from(reversedAt);
        int updated = jdbc.update("""
                UPDATE sacco_split_cash_receipts
                SET reversed_at = ?, reversed_by = ?, reversal_reason = ?
                WHERE tenant_id = ? AND reference = ? AND reversed_at IS NULL
                """, sqlTimestamp, userId, reason, tenantId, reference);
        if (updated != 1) throw conflict("This split cash receipt has already been reversed.");
        jdbc.update("""
                UPDATE sacco_prepaid_share_slots
                SET reversed_at = ?, reversed_by = ?, reversal_reason = ?
                WHERE tenant_id = ? AND receipt_reference = ? AND reversed_at IS NULL
                """, sqlTimestamp, userId, reason, tenantId, reference);
    }

    String parentReceiptReference(String tenantId, String transactionReference) {
        if (transactionReference == null) return null;
        var match = SPLIT_CHILD_REFERENCE.matcher(transactionReference);
        if (!match.matches()) return null;
        String reference = match.group(1);
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM sacco_split_cash_receipts WHERE tenant_id = ? AND reference = ?)
                """, Boolean.class, tenantId, reference);
        return Boolean.TRUE.equals(exists) ? reference : null;
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private Option contributionOption(FinancialProduct product, String category, BigDecimal sharePrice) {
        String status = normalized(product.getStatus());
        String purpose = product.getLedgerCode() == null || product.getLedgerCode().isBlank()
                ? null
                : FinancialProductSourceService.contributionPurpose(product.getLedgerCode());
        boolean active = "active".equals(status);
        String reason = !active
                ? "This product is inactive."
                : purpose == null
                        ? "This product has no ledger code."
                        : "shares".equals(category) && sharePrice == null
                                ? "The Chairperson must set the share price first."
                                : null;
        return new Option(
                "product:" + product.getId(),
                product.getId(),
                null,
                purpose,
                product.getName(),
                category,
                status,
                reason == null,
                reason,
                null,
                "shares".equals(category) ? sharePrice : null);
    }

    private Option loanOption(String productId, String productName, Loan loan, boolean identifyLoan) {
        String name = productName == null || productName.isBlank() ? "Loan repayment" : productName.trim();
        if (identifyLoan) name += " · " + ReferenceNumbers.loanCode(loan.getId());
        return new Option(
                "loan:" + loan.getId(),
                productId,
                loan.getId(),
                "loan_repayment",
                name,
                "loan",
                normalized(loan.getStatus()),
                true,
                null,
                loan.getBalance(),
                null);
    }

    private List<Loan> repayableLoans(String tenantId, String memberId) {
        return loanRepository.findByTenantIdAndMemberIdOrderByCreatedAtAsc(tenantId, memberId).stream()
                .filter(loan -> !closedLoanStatus(loan))
                .filter(loan -> loan.getBalance() != null && loan.getBalance().signum() > 0)
                .toList();
    }

    private static boolean closedLoanStatus(Loan loan) {
        String status = normalized(loan.getStatus());
        String stage = normalized(loan.getStage());
        return List.of("closed", "rejected", "cancelled", "written_off").stream()
                .anyMatch(value -> status.contains(value) || stage.contains(value));
    }

    private static boolean productMatchesLoan(FinancialProduct product, Loan loan) {
        String loanProduct = productKey(loan.getProduct());
        return !loanProduct.isEmpty()
                && (loanProduct.equals(productKey(product.getName()))
                        || loanProduct.equals(productKey(product.getCode()))
                        || loanProduct.equals(productKey(product.getLedgerCode())));
    }

    private static int categoryRank(String category) {
        return switch (category) {
            case "savings" -> 0;
            case "shares" -> 1;
            case "welfare" -> 2;
            case "loan" -> 3;
            default -> 4;
        };
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String productKey(String value) {
        return normalized(value).replaceAll("[^a-z0-9]+", "");
    }

    private static String canonical(Allocation allocation) {
        return allocation.target() + ":"
                + (allocation.productId() == null ? "" : allocation.productId()) + ":"
                + allocation.category() + ":" + allocation.purpose() + ":"
                + (allocation.loanId() == null ? "" : allocation.loanId()) + ":"
                + canonical(allocation.amount()) + ":"
                + (allocation.maximumAmount() == null ? "" : canonical(allocation.maximumAmount())) + ":"
                + (allocation.unitPrice() == null ? "" : canonical(allocation.unitPrice())) + ":"
                + allocation.shareSlots();
    }

    private static String canonical(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String fingerprint(String details) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(details.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static AllocationException invalid(String message) {
        return new AllocationException(HttpStatus.BAD_REQUEST, message);
    }

    private static AllocationException conflict(String message) {
        return new AllocationException(HttpStatus.CONFLICT, message);
    }

    public record AllocationRequest(
            @NotBlank @Size(max = 160) String target,
            @NotNull @DecimalMin("0.01") @Digits(integer = 16, fraction = 2) BigDecimal amount) {}

    record Option(
            String target,
            String productId,
            String loanId,
            String purpose,
            String name,
            String category,
            String status,
            boolean eligible,
            String unavailableReason,
            BigDecimal maximumAmount,
            BigDecimal unitPrice) {}

    record Options(List<Option> products) {}

    record Allocation(
            String target,
            String productId,
            String loanId,
            String purpose,
            String name,
            String category,
            BigDecimal amount,
            BigDecimal maximumAmount,
            BigDecimal unitPrice,
            List<Slot> shareSlots) {}

    record Quote(
            BigDecimal amount,
            BigDecimal allocated,
            BigDecimal unallocated,
            List<Allocation> allocations,
            String quoteToken) {}

    record Slot(LocalDate date) {}

    record ReceiptSummary(String reference, String receiptNo, BigDecimal amount, Instant createdAt, String status,
            Instant reversedAt, String reversalReason) {}

    record Receipt(String reference, String memberId, BigDecimal amount, Instant createdAt, Instant reversedAt,
            String reversedBy, String reversalReason) {}

    record ShareSlot(String transactionReference, String postedTransactionId, BigDecimal amount,
            LocalDate purchaseDay, Instant reversedAt) {}

    private record CashReceipt(
            String memberId, BigDecimal amount, String allocationFingerprint, boolean reversed) {}

    public static final class AllocationException extends ResponseStatusException {
        AllocationException(HttpStatus status, String message) {
            super(status, message);
        }
    }
}
