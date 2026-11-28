package com.methaltech.sacco.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A collection account owned by a SACCO - its own mobile-money number/merchant code or bank account -
 * that members pay into directly. The SACCO admin manages these; the platform never holds the funds.
 */
@Entity
@Table(name = "sacco_payment_accounts")
public class SaccoPaymentAccount {

    public static final String CHANNEL_MOBILE_MONEY = "mobile_money";
    public static final String CHANNEL_BANK = "bank";

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    private String channel;

    private String network;

    @Column(name = "account_name")
    private String accountName;

    @Column(name = "account_number")
    private String accountNumber;

    @Column(name = "bank_name")
    private String bankName;

    private String branch;

    @Column(name = "swift_code")
    private String swiftCode;

    private String instructions;

    private boolean active;

    @Column(name = "verification_status")
    private String verificationStatus = "not_submitted";

    @Column(name = "bank_document_storage_key")
    private String bankDocumentStorageKey;

    @Column(name = "bank_document_original_name")
    private String bankDocumentOriginalName;

    @Column(name = "submitted_by_user_id")
    private String submittedByUserId;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_by_user_id")
    private String reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_reason")
    private String reviewReason;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected SaccoPaymentAccount() {
    }

    public SaccoPaymentAccount(
            String id,
            String tenantId,
            String channel,
            String network,
            String accountName,
            String accountNumber,
            String bankName,
            String branch,
            String swiftCode,
            String instructions) {
        this.id = id;
        this.tenantId = tenantId;
        this.channel = channel;
        this.network = network;
        this.accountName = accountName;
        this.accountNumber = accountNumber;
        this.bankName = bankName;
        this.branch = branch;
        this.swiftCode = swiftCode;
        this.instructions = instructions;
        this.active = true;
        this.verificationStatus = CHANNEL_BANK.equals(channel) ? "not_submitted" : "confirmed";
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void update(
            String network,
            String accountName,
            String accountNumber,
            String bankName,
            String branch,
            String swiftCode,
            String instructions,
            boolean active) {
        boolean bankIdentityChanged = isBank()
                && (!java.util.Objects.equals(this.accountName, accountName)
                        || !java.util.Objects.equals(this.accountNumber, accountNumber)
                        || !java.util.Objects.equals(this.bankName, bankName));
        this.network = network;
        this.accountName = accountName;
        this.accountNumber = accountNumber;
        this.bankName = bankName;
        this.branch = branch;
        this.swiftCode = swiftCode;
        this.instructions = instructions;
        this.active = active;
        if (bankIdentityChanged) {
            this.verificationStatus = bankDocumentStorageKey == null ? "not_submitted" : "pending_review";
            this.reviewedByUserId = null;
            this.reviewedAt = null;
            this.reviewReason = "Bank account details changed after review.";
        }
        this.updatedAt = Instant.now();
    }

    public void submitBankDocument(String storageKey, String originalName, String submittedByUserId) {
        this.bankDocumentStorageKey = storageKey;
        this.bankDocumentOriginalName = originalName;
        this.submittedByUserId = submittedByUserId;
        this.submittedAt = Instant.now();
        this.verificationStatus = "pending_review";
        this.reviewedByUserId = null;
        this.reviewedAt = null;
        this.reviewReason = null;
        this.updatedAt = this.submittedAt;
    }

    public void reviewBankDocument(String status, String reason, String reviewedByUserId) {
        this.verificationStatus = status;
        this.reviewReason = reason == null ? "" : reason.trim();
        this.reviewedByUserId = reviewedByUserId;
        this.reviewedAt = Instant.now();
        this.updatedAt = this.reviewedAt;
    }

    public boolean wasSubmittedBy(String userId) {
        return userId != null && userId.equals(submittedByUserId);
    }

    public boolean isMobileMoney() {
        return CHANNEL_MOBILE_MONEY.equals(channel);
    }

    public boolean isBank() {
        return CHANNEL_BANK.equals(channel);
    }

    public String getId() {
        return id;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getChannel() {
        return channel;
    }

    public String getNetwork() {
        return network;
    }

    public String getAccountName() {
        return accountName;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getBankName() {
        return bankName;
    }

    public String getBranch() {
        return branch;
    }

    public String getSwiftCode() {
        return swiftCode;
    }

    public String getInstructions() {
        return instructions;
    }

    public boolean isActive() {
        return active;
    }

    public String getVerificationStatus() { return verificationStatus; }
    public String getBankDocumentStorageKey() { return bankDocumentStorageKey; }
    public String getBankDocumentOriginalName() { return bankDocumentOriginalName; }
    public String getSubmittedByUserId() { return submittedByUserId; }
    public Instant getSubmittedAt() { return submittedAt; }
    public String getReviewedByUserId() { return reviewedByUserId; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewReason() { return reviewReason; }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
