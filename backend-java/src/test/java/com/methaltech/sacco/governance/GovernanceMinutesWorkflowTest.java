package com.methaltech.sacco.governance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GovernanceMinutesWorkflowTest {
    private final GovernanceMeeting meeting = new GovernanceMeeting(
            "meeting-1", "tenant-hoim", "General meeting", "general", Instant.EPOCH,
            "chair", "member-1", "completed", "Annual report reviewed.", "secretary");

    @Test
    void completionRequiresTheScheduledTimeToHaveArrived() {
        var now = Instant.parse("2026-12-06T11:00:00Z");
        assertThat(GovernanceController.completionAllowed("completed", now.plusSeconds(1), now)).isFalse();
        assertThat(GovernanceController.completionAllowed("completed", null, now)).isFalse();
        assertThat(GovernanceController.completionAllowed("completed", now, now)).isTrue();
        assertThat(GovernanceController.completionAllowed("completed", now.minusSeconds(1), now)).isTrue();
        assertThat(GovernanceController.completionAllowed("scheduled", now.plusSeconds(1), now)).isTrue();
    }

    @Test
    void publishedMeetingRejectsEditsAndNewResolutions() {
        meeting.submitMinutes("secretary");
        meeting.reviewMinutes("chair", true, "");
        var meetings = mock(GovernanceMeetingRepository.class);
        var resolutions = mock(GovernanceResolutionRepository.class);
        var auth = mock(AuthService.class);
        var staff = mock(User.class);
        when(staff.getTenantId()).thenReturn("tenant-hoim");
        when(auth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, staff));
        when(auth.hasPermission(staff, "governance:manage")).thenReturn(true);
        when(meetings.lockById("meeting-1")).thenReturn(Optional.of(meeting));
        var controller = new GovernanceController(meetings, resolutions, mock(BranchRepository.class),
                mock(MemberRepository.class), auth, mock(AuditService.class));
        var request = mock(HttpServletRequest.class);

        assertThat(controller.updateMeeting("Bearer staff", "meeting-1",
                new GovernanceController.CreateGovernanceMeetingRequest(null, "Revised", "general",
                        Instant.EPOCH, null, "member-1", "completed", "Changed."), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(controller.createResolution("Bearer staff", "meeting-1",
                new GovernanceController.CreateGovernanceResolutionRequest("Late resolution", "Decision",
                        null, null, "Secretary", null, null, null), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(meeting.getMinutes()).isEqualTo("Annual report reviewed.");
        verifyNoInteractions(resolutions);
    }

    @Test
    void membersSeeMinutesOnlyAfterTheChairpersonPublishes() {
        var repository = mock(GovernanceMeetingRepository.class);
        when(repository.findByTenantIdOrderByScheduledAtDesc("tenant-hoim")).thenReturn(List.of(meeting));
        var memberMeetings = new MemberGovernanceService(repository);
        meeting.recordAttendance(Map.of("member-1", "present"));
        assertThat(memberMeetings.memberVisibleMeetings("tenant-hoim").get(0).minutes()).isEmpty();

        meeting.submitMinutes("secretary");
        assertThat(meeting.minutesLocked()).isTrue();
        assertThat(memberMeetings.memberVisibleMeetings("tenant-hoim").get(0).minutes()).isEmpty();

        meeting.reviewMinutes("chair", false, "Include the vote count.");
        assertThat(meeting.minutesLocked()).isFalse();
        assertThat(meeting.getMinutesReviewNote()).isEqualTo("Include the vote count.");
        assertThat(memberMeetings.memberVisibleMeetings("tenant-hoim").get(0).minutes()).isEmpty();

        meeting.submitMinutes("secretary");
        meeting.reviewMinutes("chair", true, "");
        assertThat(meeting.minutesLocked()).isTrue();
        assertThat(meeting.getMinutesReviewedBy()).isEqualTo("chair");
        assertThat(meeting.getMinutesReviewedAt()).isNotNull();
        assertThat(memberMeetings.memberVisibleMeetings("tenant-hoim").get(0).minutes())
                .isEqualTo("Annual report reviewed.");
        assertThat(GovernanceMeetingResponse.from(meeting, List.of()).attendance())
                .containsExactlyEntriesOf(Map.of("member-1", "present"));
    }
}
