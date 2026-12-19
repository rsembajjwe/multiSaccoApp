package com.methaltech.sacco.governance;

import jakarta.persistence.Column;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(name = "governance_meetings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class GovernanceMeeting {

    @Id
    private String id;

    @Column(name = "tenant_id")
    private String tenantId;

    private String title;

    @Column(name = "meeting_type")
    private String meetingType;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "chair_user_id")
    private String chairUserId;

    @Column(name = "chair_member_id")
    private String chairMemberId;

    private String status;
    private String minutes;

    @Column(name = "minutes_state")
    private String minutesState = "draft";
    @Column(name = "minutes_submitted_by")
    private String minutesSubmittedBy;
    @Column(name = "minutes_reviewed_by")
    private String minutesReviewedBy;
    @Column(name = "minutes_reviewed_at")
    private Instant minutesReviewedAt;
    @Column(name = "minutes_review_note")
    private String minutesReviewNote;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "governance_meeting_attendance", joinColumns = @JoinColumn(name = "meeting_id"))
    @MapKeyColumn(name = "member_id")
    @Column(name = "attendance_status")
    private Map<String, String> attendance = new HashMap<>();

    @Column(name = "created_by_user_id")
    private String createdByUserId;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    GovernanceMeeting(
            String id,
            String tenantId,
            String title,
            String meetingType,
            Instant scheduledAt,
            String chairUserId,
            String chairMemberId,
            String status,
            String minutes,
            String createdByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.title = title;
        this.meetingType = meetingType;
        this.scheduledAt = scheduledAt;
        this.chairUserId = chairUserId;
        this.chairMemberId = chairMemberId;
        this.status = status;
        this.minutes = minutes;
        this.createdByUserId = createdByUserId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void update(
            String title,
            String meetingType,
            Instant scheduledAt,
            String chairMemberId,
            String status,
            String minutes) {
        this.title = title;
        this.meetingType = meetingType;
        this.scheduledAt = scheduledAt;
        this.chairMemberId = chairMemberId;
        this.status = status;
        if ("legacy".equals(minutesState) && !Objects.equals(this.minutes, minutes)) {
            minutesState = "draft";
        }
        this.minutes = minutes;
        touch();
    }

    void touch() {
        this.updatedAt = Instant.now();
    }

    boolean minutesLocked() {
        return "submitted".equals(minutesState) || "published".equals(minutesState);
    }

    String memberVisibleMinutes() {
        return "published".equals(minutesState) || "legacy".equals(minutesState) ? minutes : "";
    }

    void recordAttendance(Map<String, String> entries) {
        attendance.clear();
        attendance.putAll(entries);
        touch();
    }

    void submitMinutes(String userId) {
        minutesState = "submitted";
        minutesSubmittedBy = userId;
        touch();
    }

    void reviewMinutes(String userId, boolean publish, String note) {
        minutesState = publish ? "published" : "draft";
        minutesReviewedBy = userId;
        minutesReviewedAt = Instant.now();
        minutesReviewNote = note;
        touch();
    }
}
