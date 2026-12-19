package com.methaltech.sacco.governance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/governance-meetings")
@RequiredArgsConstructor
class GovernanceController {

    private static final Set<String> MEETING_TYPES = Set.of("board", "agm", "general", "credit_committee", "audit_committee", "management");
    private static final Set<String> MEETING_STATUSES = Set.of("scheduled", "completed", "cancelled");
    private static final Set<String> RESOLUTION_STATUSES = Set.of("open", "in_progress", "closed");

    private final GovernanceMeetingRepository meetingRepository;
    private final GovernanceResolutionRepository resolutionRepository;
    private final BranchRepository branchRepository;
    private final MemberRepository memberRepository;
    private final AuthService authService;
    private final AuditService auditService;

    @GetMapping
    ResponseEntity<?> listMeetings(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "governance:view")) {
            return authService.permissionRequired("governance:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();
        if (tenantId != null && branchScoped(currentSession, tenantId)) return branchAccessDenied();

        List<GovernanceMeeting> meetings = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? meetingRepository.findAllByOrderByTenantIdAscScheduledAtDesc()
                : meetingRepository.findByTenantIdOrderByScheduledAtDesc(tenantId);
        return ResponseEntity.ok(ApiResponse.of(meetings.stream().map(this::meetingResponse).toList()));
    }

    @PostMapping
    ResponseEntity<?> createMeeting(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateGovernanceMeetingRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "governance:manage")) {
            return authService.permissionRequired("governance:manage");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();
        if (branchScoped(currentSession, tenantId)) return branchAccessDenied();

        MeetingSetup setup = validateMeetingSetup(tenantId, body.meetingType(), body.status(), body.chairMemberId());
        if (setup.error() != null) return setup.error();
        Instant now = Instant.now();
        if (!completionAllowed(setup.status(), body.scheduledAt(), now)) return completionConflict();

        GovernanceMeeting meeting = meetingRepository.save(new GovernanceMeeting(
                "meeting_" + UUID.randomUUID(),
                tenantId,
                body.title().trim(),
                setup.meetingType(),
                body.scheduledAt() == null ? now : body.scheduledAt(),
                currentSession.user().getId(),
                setup.chairMemberId(),
                setup.status(),
                body.minutes() == null ? "" : body.minutes().trim(),
                currentSession.user().getId()));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Created governance meeting " + meeting.getTitle(),
                "governance_meeting",
                meeting.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(meetingResponse(meeting)));
    }

    @PatchMapping("/{meetingId}")
    @Transactional
    ResponseEntity<?> updateMeeting(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @Valid @RequestBody CreateGovernanceMeetingRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "governance:manage")) {
            return authService.permissionRequired("governance:manage");
        }

        return meetingRepository.lockById(meetingId)
                .<ResponseEntity<?>>map(meeting -> {
                    if (!canAccess(currentSession, meeting.getTenantId())) return tenantAccessDenied();
                    if (branchScoped(currentSession, meeting.getTenantId())) return branchAccessDenied();
                    if (meeting.minutesLocked()) return minutesConflict("Submitted and published meeting records cannot be edited.");
                    MeetingSetup setup = validateMeetingSetup(
                            meeting.getTenantId(),
                            body.meetingType(),
                            body.status(),
                            body.chairMemberId());
                    if (setup.error() != null) return setup.error();
                    Instant scheduledAt = body.scheduledAt() == null ? meeting.getScheduledAt() : body.scheduledAt();
                    if (!completionAllowed(setup.status(), scheduledAt, Instant.now())) return completionConflict();
                    meeting.update(
                            body.title().trim(),
                            setup.meetingType(),
                            scheduledAt,
                            setup.chairMemberId(),
                            setup.status(),
                            body.minutes() == null ? "" : body.minutes().trim());
                    GovernanceMeeting saved = meetingRepository.save(meeting);
                    auditService.record(
                            meeting.getTenantId(),
                            currentSession.user(),
                            "Updated governance meeting " + saved.getTitle(),
                            "governance_meeting",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(meetingResponse(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEETING_NOT_FOUND", "Governance meeting not found.")));
    }

    @PatchMapping("/{meetingId}/attendance")
    @Transactional
    ResponseEntity<?> saveAttendance(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @Valid @RequestBody AttendanceRequest body,
            HttpServletRequest request) {
        return updateMeetingRecord(authorization, meetingId, "governance:manage", request, (session, meeting) -> {
            if (meeting.minutesLocked()) return minutesConflict("Attendance is locked while minutes are submitted or published.");
            var entries = body.entries();
            if (entries.values().stream().anyMatch(status -> status == null || !Set.of("present", "absent", "excused").contains(status))) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_ATTENDANCE", "Select a valid attendance status."));
            }
            var selected = memberRepository.findAllById(entries.keySet());
            if (selected.size() != entries.size() || selected.stream().anyMatch(member -> !meeting.getTenantId().equals(member.getTenantId()))) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_ATTENDEE", "Select members from this SACCO."));
            }
            meeting.recordAttendance(entries);
            return null;
        }, "Updated meeting attendance");
    }

    @PostMapping("/{meetingId}/minutes/submit")
    @Transactional
    ResponseEntity<?> submitMinutes(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            HttpServletRequest request) {
        return updateMeetingRecord(authorization, meetingId, "governance:manage", request, (session, meeting) -> {
            if (!completionAllowed("completed", meeting.getScheduledAt(), Instant.now())) return completionConflict();
            if (meeting.minutesLocked() || !"completed".equals(meeting.getStatus())
                    || meeting.getMinutes() == null || meeting.getMinutes().isBlank()) {
                return minutesConflict("Complete the meeting and record the minutes before submitting for review.");
            }
            meeting.submitMinutes(session.user().getId());
            return null;
        }, "Submitted meeting minutes");
    }

    @PostMapping("/{meetingId}/minutes/review")
    @Transactional
    ResponseEntity<?> reviewMinutes(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @Valid @RequestBody ReviewMinutesRequest body,
            HttpServletRequest request) {
        return updateMeetingRecord(authorization, meetingId, "governance:view", request, (session, meeting) -> {
            var user = session.user();
            if (!authService.isChairperson(user) || user.getId().equals(meeting.getMinutesSubmittedBy())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                        403, "MINUTES_REVIEWER_REQUIRED", "The Chairperson must review minutes submitted by another official."));
            }
            if (!"submitted".equals(meeting.getMinutesState())) return minutesConflict("Only submitted minutes can be reviewed.");
            if (body.publish() && !completionAllowed("completed", meeting.getScheduledAt(), Instant.now())) return completionConflict();
            String note = body.note() == null ? "" : body.note().trim();
            if (!body.publish() && note.isBlank()) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "MINUTES_REVIEW_NOTE_REQUIRED", "Enter the changes required."));
            }
            meeting.reviewMinutes(user.getId(), body.publish(), note);
            return null;
        }, body.publish() ? "Approved and published meeting minutes" : "Returned meeting minutes for changes");
    }

    private ResponseEntity<?> updateMeetingRecord(String authorization, String meetingId, String permission,
            HttpServletRequest request, java.util.function.BiFunction<AuthService.CurrentSession, GovernanceMeeting, ResponseEntity<?>> update,
            String auditAction) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), permission)) return authService.permissionRequired(permission);
        var meeting = meetingRepository.lockById(meetingId).orElse(null);
        if (meeting == null) return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(404, "MEETING_NOT_FOUND", "Governance meeting not found."));
        if (!canAccess(session, meeting.getTenantId())) return tenantAccessDenied();
        if (branchScoped(session, meeting.getTenantId())) return branchAccessDenied();
        var error = update.apply(session, meeting);
        if (error != null) return error;
        auditService.record(meeting.getTenantId(), session.user(), auditAction,
                "governance_meeting", meetingId, request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(meetingResponse(meeting)));
    }

    private ResponseEntity<ApiErrorResponse> minutesConflict(String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "MINUTES_STATE_CONFLICT", message));
    }

    static boolean completionAllowed(String status, Instant scheduledAt, Instant now) {
        return !"completed".equals(status) || (scheduledAt != null && !scheduledAt.isAfter(now));
    }

    private ResponseEntity<ApiErrorResponse> completionConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                409, "MEETING_NOT_DUE", "A meeting can be completed once its scheduled time has arrived."));
    }

    record AttendanceRequest(@jakarta.validation.constraints.NotNull Map<String, String> entries) {}
    record ReviewMinutesRequest(@jakarta.validation.constraints.NotNull Boolean publish,
            @jakarta.validation.constraints.Size(max = 2000) String note) {}

    @PostMapping("/{meetingId}/resolutions")
    @Transactional
    ResponseEntity<?> createResolution(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @Valid @RequestBody CreateGovernanceResolutionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "governance:manage")) {
            return authService.permissionRequired("governance:manage");
        }

        return meetingRepository.lockById(meetingId)
                .<ResponseEntity<?>>map(meeting -> {
                    if (!canAccess(currentSession, meeting.getTenantId())) return tenantAccessDenied();
                    if (branchScoped(currentSession, meeting.getTenantId())) return branchAccessDenied();
                    if ("published".equals(meeting.getMinutesState())) {
                        return minutesConflict("Resolutions cannot be added after the Chairperson approves the minutes.");
                    }
                    String status = body.status() == null || body.status().isBlank() ? "open" : body.status().trim();
                    if (!RESOLUTION_STATUSES.contains(status)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_RESOLUTION_STATUS", "Unsupported resolution status."));
                    }
                    String ownerName = body.ownerName() == null ? "" : body.ownerName().trim();
                    if (ownerName.isBlank()) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "RESOLUTION_OWNER_REQUIRED", "Enter the responsible person for this resolution."));
                    }
                    String ownerTitle = body.ownerTitle() == null || body.ownerTitle().isBlank() ? "Responsible person" : body.ownerTitle().trim();
                    GovernanceResolution resolution = resolutionRepository.save(new GovernanceResolution(
                            "resolution_" + UUID.randomUUID(),
                            meeting.getTenantId(),
                            meeting.getId(),
                            body.title().trim(),
                            body.decision() == null ? "" : body.decision().trim(),
                            currentSession.user().getId(),
                            null,
                            ownerName,
                            ownerTitle,
                            body.dueDate(),
                            status,
                            currentSession.user().getId()));
                    meeting.touch();
                    meetingRepository.save(meeting);
                    auditService.record(
                            meeting.getTenantId(),
                            currentSession.user(),
                            "Recorded governance resolution " + resolution.getTitle(),
                            "governance_resolution",
                            resolution.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(GovernanceResolutionResponse.from(resolution)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEETING_NOT_FOUND", "Governance meeting not found.")));
    }

    @PatchMapping("/{meetingId}/resolutions/{resolutionId}")
    @Transactional
    ResponseEntity<?> updateResolution(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @PathVariable String resolutionId,
            @Valid @RequestBody CreateGovernanceResolutionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "governance:manage")) {
            return authService.permissionRequired("governance:manage");
        }
        GovernanceMeeting meeting = meetingRepository.findById(meetingId).orElse(null);
        if (meeting == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "MEETING_NOT_FOUND", "Governance meeting not found."));
        }
        if (!canAccess(currentSession, meeting.getTenantId())) return tenantAccessDenied();
        if (branchScoped(currentSession, meeting.getTenantId())) return branchAccessDenied();
        GovernanceResolution resolution = resolutionRepository
                .findByIdAndTenantIdAndMeetingId(resolutionId, meeting.getTenantId(), meetingId).orElse(null);
        if (resolution == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "RESOLUTION_NOT_FOUND", "Governance resolution not found."));
        }
        String decision = body.decision() == null ? "" : body.decision().trim();
        if (!resolution.getConfirmations().isEmpty() && (!resolution.getTitle().equals(body.title().trim())
                || !Objects.equals(resolution.getDecision(), decision))) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "CONFIRMED_RESOLUTION", "Capture a new resolution to change a confirmed decision."));
        }
        String status = body.status() == null || body.status().isBlank() ? resolution.getStatus() : body.status().trim();
        if (!RESOLUTION_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_RESOLUTION_STATUS", "Unsupported resolution status."));
        }
        String ownerName = body.ownerName() == null ? "" : body.ownerName().trim();
        if (ownerName.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "RESOLUTION_OWNER_REQUIRED", "Enter the responsible person for this resolution."));
        }
        resolution.update(
                body.title().trim(),
                decision,
                ownerName,
                body.ownerTitle() == null || body.ownerTitle().isBlank() ? "Responsible person" : body.ownerTitle().trim(),
                body.dueDate(),
                status);
        GovernanceResolution saved = resolutionRepository.save(resolution);
        meeting.touch();
        meetingRepository.save(meeting);
        auditService.record(
                meeting.getTenantId(), currentSession.user(),
                "Updated governance resolution " + saved.getTitle(),
                "governance_resolution", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(GovernanceResolutionResponse.from(saved)));
    }

    @PostMapping("/{meetingId}/resolutions/{resolutionId}/confirm")
    @Transactional
    ResponseEntity<?> confirmResolution(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String meetingId,
            @PathVariable String resolutionId,
            @RequestBody ConfirmResolutionRequest body,
            HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        var user = session.user();
        if (!authService.hasPermission(user, "governance:view") || !authService.canConfirmGovernanceResolution(user)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "COMMITTEE_OFFICIAL_REQUIRED", "An eligible SACCO committee official must confirm the resolution."));
        }
        if (branchScoped(session, user.getTenantId())) return branchAccessDenied();
        var resolution = resolutionRepository.findByIdAndTenantIdAndMeetingId(
                resolutionId, user.getTenantId(), meetingId).orElse(null);
        if (resolution == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiErrorResponse.of(
                    404, "RESOLUTION_NOT_FOUND", "Governance resolution not found."));
        }
        if (user.getId().equals(resolution.getCreatedByUserId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "INDEPENDENT_CONFIRMATION_REQUIRED", "Another committee official must confirm this resolution."));
        }
        if (resolution.getConfirmations().containsKey(user.getId())) {
            return ResponseEntity.ok(ApiResponse.of(GovernanceResolutionResponse.from(resolution)));
        }
        if (resolution.getDecision() == null || resolution.getDecision().isBlank()
                || !resolution.getUpdatedAt().equals(body.reviewedAt())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "RESOLUTION_REVIEW_REQUIRED", "Refresh and review the recorded decision before confirming."));
        }
        resolution.getConfirmations().put(user.getId(),
                new GovernanceResolution.Confirmation(user.getFullName(), Instant.now()));
        auditService.record(user.getTenantId(), user, "Confirmed governance resolution " + resolution.getTitle(),
                "governance_resolution", resolution.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(GovernanceResolutionResponse.from(resolution)));
    }

    record ConfirmResolutionRequest(Instant reviewedAt) {}

    private GovernanceMeetingResponse meetingResponse(GovernanceMeeting meeting) {
        return GovernanceMeetingResponse.from(meeting, resolutionRepository.findByMeetingIdOrderByCreatedAtDesc(meeting.getId()));
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user()) && (requestedTenantId == null || requestedTenantId.isBlank())) {
            return null;
        }
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!authService.isPlatform(currentSession.user()) && !tenantId.equals(currentSession.user().getTenantId())) return null;
        return tenantId;
    }

    private boolean canAccess(AuthService.CurrentSession currentSession, String tenantId) {
        return authService.isPlatform(currentSession.user()) || tenantId.equals(currentSession.user().getTenantId());
    }

    private boolean branchScoped(AuthService.CurrentSession currentSession, String tenantId) {
        if (authService.isPlatform(currentSession.user()) || authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return false;
        }
        return !branchRepository.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, currentSession.user().getId()).isEmpty();
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access governance records for another tenant."));
    }

    private ResponseEntity<ApiErrorResponse> branchAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", "Cannot access SACCO-wide governance records from a branch-scoped account."));
    }

    private MeetingSetup validateMeetingSetup(String tenantId, String requestedMeetingType, String requestedStatus, String requestedChairMemberId) {
        String meetingType = requestedMeetingType == null || requestedMeetingType.isBlank()
                ? "management"
                : requestedMeetingType.trim();
        if (!MEETING_TYPES.contains(meetingType)) {
            return MeetingSetup.error(ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEETING_TYPE", "Unsupported meeting type.")));
        }
        String status = requestedStatus == null || requestedStatus.isBlank() ? "scheduled" : requestedStatus.trim();
        if (!MEETING_STATUSES.contains(status)) status = "scheduled";
        String chairMemberId = requestedChairMemberId == null ? "" : requestedChairMemberId.trim();
        if (chairMemberId.isBlank()) {
            return MeetingSetup.error(ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "CHAIR_MEMBER_REQUIRED", "Select a SACCO member as meeting chairperson.")));
        }
        Member chairMember = memberRepository.findById(chairMemberId).orElse(null);
        if (chairMember == null || !tenantId.equals(chairMember.getTenantId())) {
            return MeetingSetup.error(ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "INVALID_CHAIR_MEMBER", "The selected chairperson must be a member of this SACCO.")));
        }
        return new MeetingSetup(meetingType, status, chairMemberId, null);
    }

    record CreateGovernanceMeetingRequest(
            String tenantId,
            @NotBlank String title,
            String meetingType,
            Instant scheduledAt,
            String chairUserId,
            String chairMemberId,
            String status,
            String minutes) {
    }

    record MeetingSetup(
            String meetingType,
            String status,
            String chairMemberId,
            ResponseEntity<ApiErrorResponse> error) {
        static MeetingSetup error(ResponseEntity<ApiErrorResponse> error) {
            return new MeetingSetup(null, null, null, error);
        }
    }

    record CreateGovernanceResolutionRequest(
            @NotBlank String title,
            String decision,
            String ownerUserId,
            String ownerMemberId,
            String ownerName,
            String ownerTitle,
            LocalDate dueDate,
            String status) {
    }
}
