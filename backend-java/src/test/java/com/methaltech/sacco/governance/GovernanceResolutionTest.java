package com.methaltech.sacco.governance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GovernanceResolutionTest {

    @Test
    void responseListsConfirmationsInTimeOrder() {
        var resolution = new GovernanceResolution("resolution_1", "tenant_green", "meeting_1",
                "Approve budget", "Approved", "user_secretary", null,
                "Treasurer", "Treasurer", null, "open", "user_secretary");
        resolution.getConfirmations().put("user_treasurer", new GovernanceResolution.Confirmation(
                "Treasurer", Instant.parse("2026-12-06T09:00:00Z")));
        resolution.getConfirmations().put("user_chair", new GovernanceResolution.Confirmation(
                "Chairperson", Instant.parse("2026-12-06T08:00:00Z")));

        assertThat(GovernanceResolutionResponse.from(resolution).confirmations())
                .extracting(GovernanceResolutionResponse.ConfirmationResponse::userId)
                .containsExactly("user_chair", "user_treasurer");
    }

    @Test
    void resolutionCanBeAssignedProgressedAndClosed() {
        GovernanceResolution resolution = new GovernanceResolution(
                "resolution_1", "tenant_green", "meeting_1", "Approve budget", "",
                "user_secretary", null, "Treasurer", "Treasurer",
                LocalDate.now().plusDays(7), "open", "user_secretary");

        resolution.update(
                "Approve budget", "Budget approved with amendments", "Treasurer", "Treasurer",
                LocalDate.now().plusDays(14), "closed");

        assertThat(resolution.getStatus()).isEqualTo("closed");
        assertThat(resolution.getDecision()).isEqualTo("Budget approved with amendments");
        assertThat(resolution.getUpdatedAt()).isNotNull();
    }
}
