package com.methaltech.sacco.governance;

import jakarta.persistence.Column;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "governance_resolutions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class GovernanceResolution {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "meeting_id")
    private String meetingId;

    private String title;
    private String decision;

    @Column(name = "owner_user_id")
    private String ownerUserId;

    @Column(name = "owner_member_id")
    private String ownerMemberId;

    @Column(name = "owner_name")
    private String ownerName;

    @Column(name = "owner_title")
    private String ownerTitle;

    @Column(name = "due_date")
    private LocalDate dueDate;

    private String status;

    @Column(name = "created_by_user_id")
    private String createdByUserId;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "governance_resolution_confirmations", joinColumns = @JoinColumn(name = "resolution_id"))
    @MapKeyColumn(name = "user_id")
    private Map<String, Confirmation> confirmations = new HashMap<>();

    @Embeddable
    record Confirmation(
            @Column(name = "confirmed_by_name") String name,
            @Column(name = "confirmed_at") Instant confirmedAt) {}

    GovernanceResolution(
            String id,
            String tenantId,
            String meetingId,
            String title,
            String decision,
            String ownerUserId,
            String ownerMemberId,
            String ownerName,
            String ownerTitle,
            LocalDate dueDate,
            String status,
            String createdByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.meetingId = meetingId;
        this.title = title;
        this.decision = decision;
        this.ownerUserId = ownerUserId;
        this.ownerMemberId = ownerMemberId;
        this.ownerName = ownerName;
        this.ownerTitle = ownerTitle;
        this.dueDate = dueDate;
        this.status = status;
        this.createdByUserId = createdByUserId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void update(String title, String decision, String ownerName, String ownerTitle, LocalDate dueDate, String status) {
        this.title = title;
        this.decision = decision;
        this.ownerName = ownerName;
        this.ownerTitle = ownerTitle;
        this.dueDate = dueDate;
        this.status = status;
        this.updatedAt = Instant.now();
    }
}
