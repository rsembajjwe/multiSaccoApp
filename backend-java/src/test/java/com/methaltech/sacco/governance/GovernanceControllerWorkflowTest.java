package com.methaltech.sacco.governance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class GovernanceControllerWorkflowTest {
    private static final String TOKEN = "Bearer official";
    private static final String TENANT = "tenant-one";

    private final GovernanceMeetingRepository meetings = mock(GovernanceMeetingRepository.class);
    private final GovernanceResolutionRepository resolutions = mock(GovernanceResolutionRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final GovernanceController controller =
            new GovernanceController(meetings, resolutions, branches, members, auth, audit);
    private final User user = mock(User.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(auth.permissionRequired(any())).thenReturn(ResponseEntity.status(403).build());
        when(user.getId()).thenReturn("official-1");
        when(user.getTenantId()).thenReturn(TENANT);
        when(user.getFullName()).thenReturn("Official One");
        when(auth.hasPermission(user, "governance:view")).thenReturn(true);
        when(auth.hasPermission(user, "governance:manage")).thenReturn(true);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(true);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(meetings.save(any(GovernanceMeeting.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(resolutions.save(any(GovernanceResolution.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(resolutions.findByMeetingIdOrderByCreatedAtDesc(any())).thenReturn(List.of());
    }

    @Test
    void updatesResolutionOnlyWithinTenantAndPreservesConfirmedDecisionText() {
        GovernanceMeeting meeting = meeting();
        GovernanceResolution resolution = resolution("official-2", "Original decision");
        when(meetings.findById("meeting-1")).thenReturn(Optional.of(meeting));
        when(resolutions.findByIdAndTenantIdAndMeetingId("resolution-1", TENANT, "meeting-1"))
                .thenReturn(Optional.of(resolution));

        assertThat(controller.updateResolution(TOKEN, "missing", "resolution-1", body("open", "Owner"), request)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(meetings.findById("other")).thenReturn(Optional.of(new GovernanceMeeting(
                "other", "tenant-other", "Other", "general", Instant.now().minusSeconds(3600),
                "official", "member-1", "completed", "Minutes", "official")));
        assertThat(controller.updateResolution(TOKEN, "other", "resolution-1", body("open", "Owner"), request)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        when(resolutions.findByIdAndTenantIdAndMeetingId("missing", TENANT, "meeting-1"))
                .thenReturn(Optional.empty());
        assertThat(controller.updateResolution(TOKEN, "meeting-1", "missing", body("open", "Owner"), request)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        resolution.getConfirmations().put("official-3",
                new GovernanceResolution.Confirmation("Official Three", Instant.now()));
        assertThat(controller.updateResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.CreateGovernanceResolutionRequest(
                        "Changed", "Changed decision", null, null, "Owner", "Secretary", null, "open"), request)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        resolution.getConfirmations().clear();

        assertThat(controller.updateResolution(TOKEN, "meeting-1", "resolution-1", body("invalid", "Owner"), request)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.updateResolution(TOKEN, "meeting-1", "resolution-1", body("open", " "), request)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.updateResolution(TOKEN, "meeting-1", "resolution-1", body("in_progress", "Secretary"), request)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(audit).record(TENANT, user, "Updated governance resolution Resolution",
                "governance_resolution", "resolution-1", "127.0.0.1");
    }

    @Test
    void confirmationRequiresAnIndependentEligibleOfficialAndCurrentReviewTimestamp() {
        GovernanceResolution resolution = resolution("creator-1", "Approved budget");
        when(auth.canConfirmGovernanceResolution(user)).thenReturn(false);
        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.ConfirmResolutionRequest(resolution.getUpdatedAt()), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.canConfirmGovernanceResolution(user)).thenReturn(true);
        when(resolutions.findByIdAndTenantIdAndMeetingId("resolution-1", TENANT, "meeting-1"))
                .thenReturn(Optional.of(resolution));
        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "missing",
                new GovernanceController.ConfirmResolutionRequest(Instant.now()), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(user.getId()).thenReturn("creator-1");
        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.ConfirmResolutionRequest(resolution.getUpdatedAt()), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(user.getId()).thenReturn("official-1");
        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.ConfirmResolutionRequest(Instant.EPOCH), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.ConfirmResolutionRequest(resolution.getUpdatedAt()), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(resolution.getConfirmations()).containsKey("official-1");
        assertThat(controller.confirmResolution(TOKEN, "meeting-1", "resolution-1",
                new GovernanceController.ConfirmResolutionRequest(resolution.getUpdatedAt()), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void attendanceAndMinutesWorkflowUsesTheSharedSecurityAndTenantGuard() {
        GovernanceMeeting meeting = meeting();
        when(meetings.lockById("meeting-1")).thenReturn(Optional.of(meeting));
        Member attendee = mock(Member.class);
        when(attendee.getTenantId()).thenReturn(TENANT);
        when(members.findAllById(any())).thenReturn(List.of(attendee));

        assertThat(controller.saveAttendance(TOKEN, "meeting-1",
                new GovernanceController.AttendanceRequest(Map.of("member-1", "unknown")), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.saveAttendance(TOKEN, "meeting-1",
                new GovernanceController.AttendanceRequest(Map.of("member-1", "present")), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(controller.submitMinutes(TOKEN, "meeting-1", request).getStatusCode()).isEqualTo(HttpStatus.OK);
        when(auth.isChairperson(user)).thenReturn(false);
        assertThat(controller.reviewMinutes(TOKEN, "meeting-1",
                new GovernanceController.ReviewMinutesRequest(true, ""), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.saveAttendance(null, "meeting-1",
                new GovernanceController.AttendanceRequest(Map.of()), request).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.currentSession("branch")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(false);
        Branch branch = mock(Branch.class);
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(TENANT, "official-1"))
                .thenReturn(List.of(branch));
        assertThat(controller.saveAttendance("branch", "meeting-1",
                new GovernanceController.AttendanceRequest(Map.of()), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    private static GovernanceMeeting meeting() {
        return new GovernanceMeeting("meeting-1", TENANT, "General meeting", "general",
                Instant.now().minusSeconds(3600), "official-1", "member-1", "completed",
                "The members approved the annual plan.", "official-1");
    }

    private static GovernanceResolution resolution(String creator, String decision) {
        return new GovernanceResolution("resolution-1", TENANT, "meeting-1", "Resolution", decision,
                creator, null, "Secretary", "Secretary", LocalDate.now().plusDays(30), "open", creator);
    }

    private static GovernanceController.CreateGovernanceResolutionRequest body(String status, String owner) {
        return new GovernanceController.CreateGovernanceResolutionRequest(
                "Resolution", "Original decision", null, null, owner, null,
                LocalDate.now().plusDays(30), status);
    }
}
