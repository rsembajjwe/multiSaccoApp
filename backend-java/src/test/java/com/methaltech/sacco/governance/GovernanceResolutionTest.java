package com.methaltech.sacco.governance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GovernanceResolutionTest {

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
