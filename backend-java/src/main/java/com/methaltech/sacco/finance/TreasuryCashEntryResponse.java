package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

record TreasuryCashEntryResponse(
        String id,
        String direction,
        String purpose,
        BigDecimal amount,
        String reference,
        String description,
        String memberId,
        String memberName,
        LocalDate entryDate,
        String recordedByUserId,
        Instant createdAt) {

    static TreasuryCashEntryResponse from(TreasuryCashEntry e) {
        return from(e, null);
    }

    static TreasuryCashEntryResponse from(TreasuryCashEntry e, String memberName) {
        return new TreasuryCashEntryResponse(
                e.getId(),
                e.getDirection(),
                e.getPurpose(),
                e.getAmount(),
                displayReference(e),
                e.getDescription(),
                e.getMemberId(),
                memberName,
                e.getEntryDate(),
                e.getRecordedByUserId(),
                e.getCreatedAt());
    }

    private static String displayReference(TreasuryCashEntry entry) {
        String reference = entry.getReference();
        if (!"loan_disbursement".equals(entry.getPurpose()) || reference == null || reference.isBlank()) {
            return reference;
        }
        String loanId;
        if (reference.startsWith("loan-payout-loan_")) {
            loanId = reference.substring("loan-payout-".length());
        } else if (reference.startsWith("loan_")) {
            loanId = reference;
        } else {
            return reference;
        }
        return ReferenceNumbers.loanCode(loanId);
    }
}
