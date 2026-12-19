package com.methaltech.sacco.loan;

import java.math.BigDecimal;
import java.time.Instant;

record LoanRepaymentResponse(
        String id,
        String tenantId,
        String loanId,
        String memberId,
        BigDecimal amount,
        String channel,
        String reference,
        String receiptNo,
        String narration,
        String receivedByUserId,
        String status,
        String approvedByUserId,
        Instant approvedAt,
        String originalRepaymentId,
        String reversalReason,
        String reversalReference,
        String sourceFinancialTransactionId,
        Instant receivedAt,
        Instant createdAt) {

    static LoanRepaymentResponse from(LoanRepayment repayment) {
        return from(repayment, null);
    }

    static LoanRepaymentResponse from(LoanRepayment repayment, LoanRepayment linkedReversal) {
        return new LoanRepaymentResponse(
                repayment.getId(),
                repayment.getTenantId(),
                repayment.getLoanId(),
                repayment.getMemberId(),
                repayment.getAmount(),
                repayment.getChannel(),
                repayment.getReference(),
                LoanRepayment.STATUS_POSTED.equals(repayment.getStatus())
                        ? com.methaltech.sacco.finance.ReceiptNumbers.fromReference(repayment.getReference())
                        : null,
                repayment.getNarration(),
                repayment.getReceivedByUserId(),
                repayment.getStatus(),
                repayment.getApprovedByUserId(),
                repayment.getApprovedAt(),
                repayment.getOriginalRepaymentId(),
                repayment.getReversalReason() == null && linkedReversal != null
                        ? linkedReversal.getReversalReason()
                        : repayment.getReversalReason(),
                linkedReversal == null ? null : linkedReversal.getReference(),
                repayment.getSourceFinancialTransactionId(),
                repayment.getReceivedAt(),
                repayment.getCreatedAt());
    }
}
