package com.methaltech.sacco.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "financial_transactions")
public class FinancialTransaction {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "branch_id")
    private String branchId;

    @Column(name = "member_id")
    private String memberId;

    private String type;

    private String channel;

    private BigDecimal amount;

    private String status;

    private String reference;

    @Column(name = "external_payment_reference", length = 120)
    private String externalPaymentReference;

    private String narration;

    @Column(name = "withdrawal_fee", nullable = false, precision = 18, scale = 2)
    private BigDecimal withdrawalFee = BigDecimal.ZERO;

    public BigDecimal getWithdrawalFee() { return withdrawalFee; }

    public BigDecimal getTotalDebit() { return amount.add(withdrawalFee); }

    @Column(name = "withdrawal_authorization_reference", length = 120)
    private String withdrawalAuthorizationReference;

    public String getWithdrawalAuthorizationReference() {
        return withdrawalAuthorizationReference;
    }

    void recordWithdrawalAuthorization(String reference, BigDecimal fee) {
        withdrawalFee = fee;
        withdrawalAuthorizationReference = reference;
    }

    @Column(name = "maker_user_id")
    private String makerUserId;

    @Column(name = "checker_user_id")
    private String checkerUserId;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "share_purchase_day")
    private LocalDate sharePurchaseDay;

    public LocalDate getSharePurchaseDay() { return sharePurchaseDay; }

    public void recordSharePurchaseDay(LocalDate day) { this.sharePurchaseDay = day; }

    @Column(name = "share_purchase_slot", nullable = false)
    private int sharePurchaseSlot = 1;

    void recordSharePurchaseSlot(LocalDate day, int slot) {
        this.sharePurchaseDay = day;
        this.sharePurchaseSlot = slot;
    }

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Column(name = "original_transaction_id")
    private String originalTransactionId;

    @Column(name = "reversal_reason")
    private String reversalReason;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected FinancialTransaction() {
    }

    FinancialTransaction(
            String id,
            String tenantId,
            String branchId,
            String memberId,
            String type,
            String channel,
            BigDecimal amount,
            String reference,
            String narration,
            String makerUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.branchId = branchId;
        this.memberId = memberId;
        this.type = type;
        this.channel = channel;
        this.amount = amount;
        this.status = "pending_approval";
        this.reference = reference;
        this.narration = narration;
        this.makerUserId = makerUserId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /**
     * Provider-originated (e.g. mobile-money) transaction that has been RECEIVED but not yet
     * confirmed by the SACCO. It is created in {@code pending_approval} status with no checker, so
     * it surfaces in the maker-checker approval queue and the member balance is only credited once
     * a treasurer/authorised checker approves it. The maker is the system user, so no human maker
     * is blocked from approving it.
     */
    public static FinancialTransaction pendingProviderTransaction(
            String id,
            String tenantId,
            String branchId,
            String memberId,
            String type,
            String channel,
            BigDecimal amount,
            String reference,
            String narration,
            String userId) {
        FinancialTransaction transaction = new FinancialTransaction(
                id,
                tenantId,
                branchId,
                memberId,
                type,
                channel,
                amount,
                reference,
                narration,
                userId);
        transaction.recordExternalPaymentReference(reference);
        return transaction;
    }

    public static FinancialTransaction postedProviderTransaction(
            String id,
            String tenantId,
            String branchId,
            String memberId,
            String type,
            String channel,
            BigDecimal amount,
            String reference,
            String narration,
            String userId) {
        return postedProviderTransactionAt(id, tenantId, branchId, memberId, type, channel, amount, reference, narration, userId, null);
    }

    public static FinancialTransaction postedProviderTransactionAt(
            String id,
            String tenantId,
            String branchId,
            String memberId,
            String type,
            String channel,
            BigDecimal amount,
            String reference,
            String narration,
            String userId,
            Instant postedAt) {
        FinancialTransaction transaction = new FinancialTransaction(
                id,
                tenantId,
                branchId,
                memberId,
                type,
                channel,
                amount,
                reference,
                narration,
                userId);
        transaction.recordExternalPaymentReference(reference);
        transaction.status = "posted";
        transaction.checkerUserId = userId;
        transaction.postedAt = postedAt == null ? transaction.createdAt : postedAt;
        transaction.updatedAt = transaction.postedAt;
        return transaction;
    }

    public static FinancialTransaction postedRecoveryDebit(
            String id,
            String tenantId,
            String branchId,
            String memberId,
            BigDecimal amount,
            String reference,
            String narration,
            String makerUserId,
            String checkerUserId) {
        FinancialTransaction transaction = new FinancialTransaction(
                id, tenantId, branchId, memberId, "withdrawal", "internal_transfer",
                amount, reference, narration, makerUserId);
        transaction.status = "posted";
        transaction.checkerUserId = checkerUserId;
        transaction.postedAt = Instant.now();
        transaction.updatedAt = transaction.postedAt;
        return transaction;
    }

    static FinancialTransaction reversalOf(
            FinancialTransaction original,
            String id,
            String reference,
            String reason,
            String userId) {
        FinancialTransaction transaction = new FinancialTransaction(
                id,
                original.getTenantId(),
                original.getBranchId(),
                original.getMemberId(),
                original.getType(),
                original.getChannel(),
                original.getAmount(),
                reference,
                "Reversal of " + original.getReference() + (reason == null || reason.isBlank() ? "" : ": " + reason.trim()),
                userId);
        transaction.status = "posted";
        transaction.checkerUserId = userId;
        transaction.postedAt = transaction.createdAt;
        transaction.updatedAt = transaction.createdAt;
        transaction.originalTransactionId = original.getId();
        transaction.withdrawalFee = original.withdrawalFee;
        transaction.reversalReason = reason == null ? "" : reason.trim();
        return transaction;
    }

    void post(String checkerUserId) {
        this.status = "posted";
        this.checkerUserId = checkerUserId;
        this.postedAt = Instant.now();
        this.updatedAt = this.postedAt;
    }

    void reject(String checkerUserId, String reason) {
        this.status = "rejected";
        this.checkerUserId = checkerUserId;
        this.rejectionReason = reason;
        this.updatedAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getBranchId() {
        return branchId;
    }

    public String getMemberId() {
        return memberId;
    }

    public String getType() {
        return type;
    }

    public String getChannel() {
        return channel;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getStatus() {
        return status;
    }

    public String getReference() {
        return reference;
    }

    public String getExternalPaymentReference() {
        return externalPaymentReference;
    }

    void recordExternalPaymentReference(String reference) {
        this.externalPaymentReference = reference == null || reference.isBlank() ? null : reference.trim();
    }

    public String getNarration() {
        return narration;
    }

    public String getMakerUserId() {
        return makerUserId;
    }

    public String getCheckerUserId() {
        return checkerUserId;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public String getOriginalTransactionId() {
        return originalTransactionId;
    }

    public String getReversalReason() {
        return reversalReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
