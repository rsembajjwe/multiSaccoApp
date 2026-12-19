package com.methaltech.sacco.loan;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import com.methaltech.sacco.finance.ReferenceNumbers;

public record LoanResponse(
        String id,
        String applicationNo,
        String tenantId,
        String memberId,
        String memberName,
        String membershipNo,
        String product,
        BigDecimal amount,
        BigDecimal balance,
        BigDecimal interestRate,
        BigDecimal interestAmount,
        BigDecimal chargeFee,
        BigDecimal totalPayable,
        BigDecimal monthlyInstallment,
        String status,
        String stage,
        int guarantors,
        int guarantorRequests,
        int pendingGuarantors,
        int repayments,
        BigDecimal repaymentTotal,
        int scheduledInstallments,
        int paidInstallments,
        int arrearsInstallments,
        BigDecimal arrearsAmount,
        BigDecimal currentDueAmount,
        BigDecimal arrears1To30Amount,
        BigDecimal arrears31To60Amount,
        BigDecimal arrears61To90Amount,
        BigDecimal arrearsOver90Amount,
        int oldestArrearsDays,
        LocalDate nextDueDate,
        String scheduleStatus,
        int dsr,
        int repaymentMonths,
        String purpose,
        String channel,
        String submittedByMemberId,
        String applicationSource,
        String signedFormReference,
        LocalDate signedFormReceivedAt,
        String signedFormFileName,
        String signedFormUploadedByUserId,
        boolean paperApprovedByChairperson,
        boolean paperApprovedByViceChairperson,
        boolean paperApprovedBySecretary,
        boolean paperApprovedByTreasurer,
        boolean paperApprovedByCommittee,
        String paperApprovalReference,
        String paperApprovalApprovers,
        String paperApprovalRecordedByUserId,
        Instant paperApprovalRecordedAt,
        String approvedByUserId,
        Instant approvedAt,
        String disbursedByUserId,
        Instant disbursedAt,
        String rejectionReason,
        Instant createdAt,
        Instant updatedAt) {

    public static LoanResponse from(Loan loan) {
        return from(loan, 0, BigDecimal.ZERO);
    }

    public static LoanResponse from(Loan loan, int repayments, BigDecimal repaymentTotal) {
        return from(loan, repayments, repaymentTotal, 0, 0, 0, BigDecimal.ZERO, null, "not_generated");
    }

    public static LoanResponse from(
            Loan loan,
            int repayments,
            BigDecimal repaymentTotal,
            int scheduledInstallments,
            int paidInstallments,
            int arrearsInstallments,
            BigDecimal arrearsAmount,
            LocalDate nextDueDate,
            String scheduleStatus) {
        return from(
                loan,
                repayments,
                repaymentTotal,
                scheduledInstallments,
                paidInstallments,
                arrearsInstallments,
                arrearsAmount,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                0,
                nextDueDate,
                scheduleStatus);
    }

    public static LoanResponse from(
            Loan loan,
            int repayments,
            BigDecimal repaymentTotal,
            int scheduledInstallments,
            int paidInstallments,
            int arrearsInstallments,
            BigDecimal arrearsAmount,
            BigDecimal currentDueAmount,
            BigDecimal arrears1To30Amount,
            BigDecimal arrears31To60Amount,
            BigDecimal arrears61To90Amount,
            BigDecimal arrearsOver90Amount,
            int oldestArrearsDays,
            LocalDate nextDueDate,
            String scheduleStatus) {
        return from(
                loan,
                repayments,
                repaymentTotal,
                scheduledInstallments,
                paidInstallments,
                arrearsInstallments,
                arrearsAmount,
                currentDueAmount,
                arrears1To30Amount,
                arrears31To60Amount,
                arrears61To90Amount,
                arrearsOver90Amount,
                oldestArrearsDays,
                nextDueDate,
                scheduleStatus,
                null,
                null);
    }

    public static LoanResponse from(
            Loan loan,
            int repayments,
            BigDecimal repaymentTotal,
            int scheduledInstallments,
            int paidInstallments,
            int arrearsInstallments,
            BigDecimal arrearsAmount,
            BigDecimal currentDueAmount,
            BigDecimal arrears1To30Amount,
            BigDecimal arrears31To60Amount,
            BigDecimal arrears61To90Amount,
            BigDecimal arrearsOver90Amount,
            int oldestArrearsDays,
            LocalDate nextDueDate,
            String scheduleStatus,
            String memberName,
            String membershipNo) {
        return new LoanResponse(
                loan.getId(),
                ReferenceNumbers.loanCode(loan.getId()),
                loan.getTenantId(),
                loan.getMemberId(),
                memberName,
                membershipNo,
                loan.getProduct(),
                loan.getAmount(),
                loan.getBalance(),
                loan.getInterestRate(),
                loan.getInterestAmount(),
                loan.getChargeFee(),
                loan.getTotalPayable(),
                loan.getMonthlyInstallment(),
                normalizedStatus(loan, arrearsInstallments),
                loan.getStage(),
                loan.getGuarantors(),
                0,
                0,
                repayments,
                repaymentTotal,
                scheduledInstallments,
                paidInstallments,
                arrearsInstallments,
                arrearsAmount,
                currentDueAmount,
                arrears1To30Amount,
                arrears31To60Amount,
                arrears61To90Amount,
                arrearsOver90Amount,
                oldestArrearsDays,
                nextDueDate,
                scheduleStatus,
                loan.getDsr(),
                loan.getRepaymentMonths(),
                loan.getPurpose(),
                loan.getChannel(),
                loan.getSubmittedByMemberId(),
                loan.getApplicationSource(),
                loan.getSignedFormReference(),
                loan.getSignedFormReceivedAt(),
                loan.getSignedFormFileName(),
                loan.getSignedFormUploadedByUserId(),
                loan.isPaperApprovedByChairperson(),
                loan.isPaperApprovedByViceChairperson(),
                loan.isPaperApprovedBySecretary(),
                loan.isPaperApprovedByTreasurer(),
                loan.isPaperApprovedByCommittee(),
                loan.getPaperApprovalReference(),
                loan.getPaperApprovalApprovers(),
                loan.getPaperApprovalRecordedByUserId(),
                loan.getPaperApprovalRecordedAt(),
                loan.getApprovedByUserId(),
                loan.getApprovedAt(),
                loan.getDisbursedByUserId(),
                loan.getDisbursedAt(),
                loan.getRejectionReason(),
                loan.getCreatedAt(),
                loan.getUpdatedAt());
    }

    private static String normalizedStatus(Loan loan, int arrearsInstallments) {
        String status = loan.getStatus();
        if ("submitted".equals(status) || "under_review".equals(status) || "approved".equals(status) || "rejected".equals(status)) {
            return status;
        }
        if (loan.getBalance().compareTo(BigDecimal.ZERO) == 0) return "paid";
        if (arrearsInstallments > 0) return "overdue";
        return status == null || status.isBlank() ? "active" : status;
    }
}
