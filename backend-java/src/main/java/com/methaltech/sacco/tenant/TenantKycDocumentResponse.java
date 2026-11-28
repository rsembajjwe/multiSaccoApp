package com.methaltech.sacco.tenant;

import java.time.Instant;
import java.time.LocalDate;

record TenantKycDocumentResponse(
        String id,
        String tenantId,
        String documentType,
        String originalName,
        String contentType,
        String verificationStatus,
        String submittedByUserId,
        Instant submittedAt,
        String reviewedByUserId,
        Instant reviewedAt,
        String reviewReason,
        String certificateNumber,
        String issuingAuthority,
        LocalDate issueDate,
        LocalDate expiryDate,
        String supersededByDocumentId,
        boolean expired) {

    static TenantKycDocumentResponse from(TenantKycDocument document) {
        return new TenantKycDocumentResponse(
                document.getId(), document.getTenantId(), document.getDocumentType(),
                document.getOriginalName(), document.getContentType(), document.getVerificationStatus(),
                document.getSubmittedByUserId(), document.getSubmittedAt(), document.getReviewedByUserId(),
                document.getReviewedAt(), document.getReviewReason(), document.getCertificateNumber(),
                document.getIssuingAuthority(), document.getIssueDate(), document.getExpiryDate(),
                document.getSupersededByDocumentId(), document.isExpired(LocalDate.now()));
    }
}
