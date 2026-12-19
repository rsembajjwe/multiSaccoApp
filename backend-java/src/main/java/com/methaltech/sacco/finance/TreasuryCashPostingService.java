package com.methaltech.sacco.finance;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.money.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class TreasuryCashPostingService {

    private final TreasuryCashEntryRepository repository;
    private final AuditService auditService;

    public TreasuryCashPostingService(
            TreasuryCashEntryRepository repository,
            AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    public void recordCollection(
            String tenantId,
            String memberId,
            BigDecimal amount,
            String reference,
            String description,
            User recordedBy,
            String remoteAddress) {
        record(
                tenantId,
                memberId,
                amount,
                reference,
                description,
                "collection",
                TreasuryCashEntry.IN,
                recordedBy,
                remoteAddress);
    }

    public void recordMemberPayout(
            String tenantId,
            String memberId,
            BigDecimal amount,
            String reference,
            String description,
            User recordedBy,
            String remoteAddress) {
        record(
                tenantId,
                memberId,
                amount,
                reference,
                description,
                "member_payout",
                TreasuryCashEntry.OUT,
                recordedBy,
                remoteAddress);
    }

    public void recordLoanDisbursement(
            String tenantId,
            String memberId,
            BigDecimal amount,
            String reference,
            User recordedBy,
            String remoteAddress) {
        record(tenantId, memberId, amount, reference, "Cash loan disbursement", "loan_disbursement",
                TreasuryCashEntry.OUT, recordedBy, remoteAddress);
    }

    public void recordPaidLoanForm(String tenantId, String memberId, BigDecimal amount,
            String reference, LocalDate paidOn, User recordedBy, String remoteAddress) {
        record(tenantId, memberId, amount, reference, "Cash loan disbursement recorded from signed form",
                "loan_disbursement", TreasuryCashEntry.OUT, recordedBy, remoteAddress, paidOn);
    }

    boolean recordTransactionReversal(FinancialTransaction original, FinancialTransaction reversal,
            User recordedBy, String remoteAddress) {
        boolean withdrawal = "withdrawal".equals(original.getType());
        String originalPurpose = withdrawal ? "member_payout" : "collection";
        return recordLinkedEntryReversal(
                original.getTenantId(),
                original.getMemberId(),
                original.getReference(),
                originalPurpose,
                reversal.getReference(),
                recordedBy,
                remoteAddress);
    }

    public boolean recordCollectionReversal(String tenantId, String memberId, String originalReference,
            String reversalReference, User recordedBy, String remoteAddress) {
        return recordLinkedEntryReversal(tenantId, memberId, originalReference, "collection",
                reversalReference, recordedBy, remoteAddress);
    }

    private boolean recordLinkedEntryReversal(String tenantId, String memberId, String originalReference,
            String originalPurpose, String reversalReference, User recordedBy, String remoteAddress) {
        var linkedEntries = repository.findByTenantIdAndMemberIdAndReferenceAndPurpose(
                tenantId, memberId, originalReference, originalPurpose);
        if (linkedEntries.isEmpty()) return false;
        if (linkedEntries.size() != 1) return false;
        TreasuryCashEntry entry = linkedEntries.get(0);
        record(tenantId, memberId, entry.getAmount(), reversalReference,
                "Reversal of " + originalReference, "transaction_reversal",
                TreasuryCashEntry.IN.equals(entry.getDirection()) ? TreasuryCashEntry.OUT : TreasuryCashEntry.IN,
                recordedBy, remoteAddress);
        return true;
    }

    private void record(
            String tenantId,
            String memberId,
            BigDecimal amount,
            String reference,
            String description,
            String purpose,
            String direction,
            User recordedBy,
            String remoteAddress) {
        record(tenantId, memberId, amount, reference, description, purpose, direction,
                recordedBy, remoteAddress, LocalDate.now());
    }

    private void record(String tenantId, String memberId, BigDecimal amount, String reference,
            String description, String purpose, String direction, User recordedBy, String remoteAddress,
            LocalDate entryDate) {
        BigDecimal normalizedAmount = Money.normalize(amount);
        TreasuryCashEntry entry = repository.save(new TreasuryCashEntry(
                "cash_" + UUID.randomUUID(),
                tenantId,
                direction,
                purpose,
                normalizedAmount,
                reference,
                description,
                memberId,
                entryDate,
                recordedBy.getId()));
        auditService.record(
                tenantId,
                recordedBy,
                (TreasuryCashEntry.IN.equals(direction) ? "Cash in - " : "Cash out - ")
                        + purpose + " " + normalizedAmount,
                "treasury_cash_entry",
                entry.getId(),
                remoteAddress);
    }
}
