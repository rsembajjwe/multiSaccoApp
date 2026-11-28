package com.methaltech.sacco.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "tenant_kyc_documents")
class TenantKycDocument {

    @Id
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "document_type", nullable = false)
    private String documentType;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "original_name", nullable = false)
    private String originalName;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "verification_status", nullable = false)
    private String verificationStatus;

    @Column(name = "submitted_by_user_id", nullable = false)
    private String submittedByUserId;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by_user_id")
    private String reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_reason")
    private String reviewReason;

    @Column(name = "certificate_number")
    private String certificateNumber;

    @Column(name = "issuing_authority")
    private String issuingAuthority;

    @Column(name = "issue_date")
    private LocalDate issueDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "content_sha256")
    private String contentSha256;

    @Column(name = "superseded_by_document_id")
    private String supersededByDocumentId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TenantKycDocument() {
    }

    TenantKycDocument(
            String id,
            String tenantId,
            String documentType,
            String storageKey,
            String originalName,
            String contentType,
            String submittedByUserId,
            String certificateNumber,
            String issuingAuthority,
            LocalDate issueDate,
            LocalDate expiryDate,
            String contentSha256) {
        this.id = id;
        this.tenantId = tenantId;
        this.documentType = documentType;
        this.storageKey = storageKey;
        this.originalName = originalName;
        this.contentType = contentType;
        this.verificationStatus = "pending_review";
        this.submittedByUserId = submittedByUserId;
        this.certificateNumber = certificateNumber;
        this.issuingAuthority = issuingAuthority;
        this.issueDate = issueDate;
        this.expiryDate = expiryDate;
        this.contentSha256 = contentSha256;
        this.submittedAt = Instant.now();
        this.createdAt = this.submittedAt;
        this.updatedAt = this.submittedAt;
    }

    void review(String status, String reason, String reviewedByUserId) {
        this.verificationStatus = status;
        this.reviewReason = reason == null ? "" : reason.trim();
        this.reviewedByUserId = reviewedByUserId;
        this.reviewedAt = Instant.now();
        this.updatedAt = this.reviewedAt;
    }

    void supersede(String replacementDocumentId) {
        if ("superseded".equals(this.verificationStatus)) return;
        this.verificationStatus = "superseded";
        this.supersededByDocumentId = replacementDocumentId;
        this.updatedAt = Instant.now();
    }

    boolean isExpired(LocalDate today) {
        return expiryDate != null && expiryDate.isBefore(today);
    }

    boolean wasSubmittedBy(String userId) {
        return userId != null && userId.equals(submittedByUserId);
    }

    String getId() { return id; }
    String getTenantId() { return tenantId; }
    String getDocumentType() { return documentType; }
    String getStorageKey() { return storageKey; }
    String getOriginalName() { return originalName; }
    String getContentType() { return contentType; }
    String getVerificationStatus() { return verificationStatus; }
    String getSubmittedByUserId() { return submittedByUserId; }
    Instant getSubmittedAt() { return submittedAt; }
    String getReviewedByUserId() { return reviewedByUserId; }
    Instant getReviewedAt() { return reviewedAt; }
    String getReviewReason() { return reviewReason; }
    String getCertificateNumber() { return certificateNumber; }
    String getIssuingAuthority() { return issuingAuthority; }
    LocalDate getIssueDate() { return issueDate; }
    LocalDate getExpiryDate() { return expiryDate; }
    String getContentSha256() { return contentSha256; }
    String getSupersededByDocumentId() { return supersededByDocumentId; }
}
