package com.methaltech.sacco.governance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

record GovernanceResolutionResponse(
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
        String createdByUserId,
        Instant createdAt,
        Instant updatedAt,
        List<ConfirmationResponse> confirmations) {

    record ConfirmationResponse(String userId, String name, Instant confirmedAt) {}

    static GovernanceResolutionResponse from(GovernanceResolution resolution) {
        return new GovernanceResolutionResponse(
                resolution.getId(),
                resolution.getTenantId(),
                resolution.getMeetingId(),
                resolution.getTitle(),
                resolution.getDecision(),
                resolution.getOwnerUserId(),
                resolution.getOwnerMemberId(),
                resolution.getOwnerName(),
                resolution.getOwnerTitle(),
                resolution.getDueDate(),
                resolution.getStatus(),
                resolution.getCreatedByUserId(),
                resolution.getCreatedAt(),
                resolution.getUpdatedAt(),
                resolution.getConfirmations().entrySet().stream()
                        .map(entry -> new ConfirmationResponse(entry.getKey(), entry.getValue().name(), entry.getValue().confirmedAt()))
                        .sorted(Comparator.comparing(ConfirmationResponse::confirmedAt))
                        .toList());
    }
}
