package com.methaltech.sacco.accounting;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

record AssetLifecycleEventResponse(
        String id,
        String assetId,
        String action,
        BigDecimal previousValue,
        BigDecimal newValue,
        BigDecimal amount,
        String settlementChannel,
        String idempotencyKey,
        String previousLocation,
        String newLocation,
        String previousCustodianUserId,
        String newCustodianUserId,
        String notes,
        LocalDate effectiveDate,
        String recordedByUserId,
        Instant createdAt) {

    static AssetLifecycleEventResponse from(AssetLifecycleEvent event) {
        return new AssetLifecycleEventResponse(
                event.getId(),
                event.getAssetId(),
                event.getAction(),
                event.getPreviousValue(),
                event.getNewValue(),
                event.getAmount(),
                event.getSettlementChannel(),
                event.getIdempotencyKey(),
                event.getPreviousLocation(),
                event.getNewLocation(),
                event.getPreviousCustodianUserId(),
                event.getNewCustodianUserId(),
                event.getNotes(),
                event.getEffectiveDate(),
                event.getRecordedByUserId(),
                event.getCreatedAt());
    }
}
