package com.methaltech.sacco.governance;

import java.time.Instant;
import java.util.List;
import java.util.Map;

record GovernanceMeetingResponse(
        String id,
        String tenantId,
        String title,
        String meetingType,
        Instant scheduledAt,
        String chairUserId,
        String chairMemberId,
        String status,
        String minutes,
        String createdByUserId,
        Instant createdAt,
        Instant updatedAt,
        String minutesState,
        String minutesSubmittedBy,
        String minutesReviewedBy,
        Instant minutesReviewedAt,
        String minutesReviewNote,
        Map<String, String> attendance,
        List<GovernanceResolutionResponse> resolutions,
        int openResolutions) {

    static GovernanceMeetingResponse from(GovernanceMeeting meeting, List<GovernanceResolution> resolutions) {
        List<GovernanceResolutionResponse> responseResolutions = resolutions.stream()
                .map(GovernanceResolutionResponse::from)
                .toList();
        return new GovernanceMeetingResponse(
                meeting.getId(),
                meeting.getTenantId(),
                meeting.getTitle(),
                meeting.getMeetingType(),
                meeting.getScheduledAt(),
                meeting.getChairUserId(),
                meeting.getChairMemberId(),
                meeting.getStatus(),
                meeting.getMinutes(),
                meeting.getCreatedByUserId(),
                meeting.getCreatedAt(),
                meeting.getUpdatedAt(),
                meeting.getMinutesState(),
                meeting.getMinutesSubmittedBy(),
                meeting.getMinutesReviewedBy(),
                meeting.getMinutesReviewedAt(),
                meeting.getMinutesReviewNote(),
                Map.copyOf(meeting.getAttendance()),
                responseResolutions,
                (int) resolutions.stream().filter(resolution -> !"closed".equals(resolution.getStatus())).count());
    }
}
