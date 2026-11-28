package com.methaltech.sacco.accounting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "asset_lifecycle_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class AssetLifecycleEvent {

    @Id
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "asset_id", nullable = false)
    private String assetId;

    @Column(nullable = false)
    private String action;

    @Column(name = "previous_value")
    private BigDecimal previousValue;

    @Column(name = "new_value")
    private BigDecimal newValue;

    private BigDecimal amount;

    @Column(name = "settlement_channel")
    private String settlementChannel;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "previous_location")
    private String previousLocation;

    @Column(name = "new_location")
    private String newLocation;

    @Column(name = "previous_custodian_user_id")
    private String previousCustodianUserId;

    @Column(name = "new_custodian_user_id")
    private String newCustodianUserId;

    @Column(nullable = false)
    private String notes;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "recorded_by_user_id", nullable = false)
    private String recordedByUserId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    AssetLifecycleEvent(
            String id,
            String tenantId,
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
            String recordedByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.assetId = assetId;
        this.action = action;
        this.previousValue = previousValue;
        this.newValue = newValue;
        this.amount = amount;
        this.settlementChannel = settlementChannel;
        this.idempotencyKey = idempotencyKey;
        this.previousLocation = previousLocation;
        this.newLocation = newLocation;
        this.previousCustodianUserId = previousCustodianUserId;
        this.newCustodianUserId = newCustodianUserId;
        this.notes = notes;
        this.effectiveDate = effectiveDate;
        this.recordedByUserId = recordedByUserId;
        this.createdAt = Instant.now();
    }
}
