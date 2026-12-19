package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.Instant;

record FinancialTransactionResponse(
        String id,
        String tenantId,
        String branchId,
        String memberId,
        String type,
        String channel,
        BigDecimal amount,
        BigDecimal withdrawalFee,
        BigDecimal totalDebit,
        String status,
        String reference,
        String receiptNo,
        String externalReference,
        String narration,
        String withdrawalAuthorizationReference,
        String makerUserId,
        String checkerUserId,
        Instant postedAt,
        String rejectionReason,
        String originalTransactionId,
        String reversalReason,
        Instant createdAt,
        Instant updatedAt) {

    static FinancialTransactionResponse from(FinancialTransaction transaction) {
        return new FinancialTransactionResponse(
                transaction.getId(),
                transaction.getTenantId(),
                transaction.getBranchId(),
                transaction.getMemberId(),
                transaction.getType(),
                transaction.getChannel(),
                transaction.getAmount(),
                transaction.getWithdrawalFee(),
                "withdrawal".equals(transaction.getType()) ? transaction.getTotalDebit() : null,
                transaction.getStatus(),
                transaction.getReference(),
                "posted".equals(transaction.getStatus()) ? ReceiptNumbers.fromReference(transaction.getReference()) : null,
                transaction.getExternalPaymentReference(),
                transaction.getNarration(),
                transaction.getWithdrawalAuthorizationReference(),
                transaction.getMakerUserId(),
                transaction.getCheckerUserId(),
                transaction.getPostedAt(),
                transaction.getRejectionReason(),
                transaction.getOriginalTransactionId(),
                transaction.getReversalReason(),
                transaction.getCreatedAt(),
                transaction.getUpdatedAt());
    }
}
