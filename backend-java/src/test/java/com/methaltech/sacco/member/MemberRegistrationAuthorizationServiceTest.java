package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.tenant.SaccoOfficialAssignment;
import com.methaltech.sacco.tenant.SaccoOfficialAssignmentRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MemberRegistrationAuthorizationServiceTest {

    private final AuthService authService = mock(AuthService.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final SaccoOfficialAssignmentRepository assignmentRepository =
            mock(SaccoOfficialAssignmentRepository.class);
    private final MemberRegistrationAuthorizationService service =
            new MemberRegistrationAuthorizationService(authService, memberRepository, assignmentRepository);

    @Test
    void assignedSecretaryWithCreatePermissionCanRegisterMembers() {
        User user = user("user_secretary", "tenant_one");
        Member member = member("member_secretary", "tenant_one", "user_secretary");
        when(authService.hasPermission(user, "members:create")).thenReturn(true);
        when(memberRepository.findFirstByTenantIdAndLinkedUserId("tenant_one", "user_secretary"))
                .thenReturn(Optional.of(member));
        when(assignmentRepository.findByTenantIdAndMemberId("tenant_one", "member_secretary"))
                .thenReturn(Optional.of(new SaccoOfficialAssignment(
                        "assignment_secretary",
                        "tenant_one",
                        SaccoOfficialAssignment.SECRETARY,
                        "member_secretary",
                        "system")));

        assertTrue(service.canRegisterMembers(user));
    }

    @Test
    void permissionGrantCannotReplaceSecretaryAssignment() {
        User user = user("user_chair", "tenant_one");
        Member member = member("member_chair", "tenant_one", "user_chair");
        when(authService.hasPermission(user, "members:create")).thenReturn(true);
        when(memberRepository.findFirstByTenantIdAndLinkedUserId("tenant_one", "user_chair"))
                .thenReturn(Optional.of(member));
        when(assignmentRepository.findByTenantIdAndMemberId("tenant_one", "member_chair"))
                .thenReturn(Optional.of(new SaccoOfficialAssignment(
                        "assignment_chair",
                        "tenant_one",
                        SaccoOfficialAssignment.CHAIRPERSON,
                        "member_chair",
                        "system")));

        assertFalse(service.canRegisterMembers(user));
    }

    @Test
    void platformAccountCannotRegisterTenantMembers() {
        User user = user("platform_admin", "tenant_platform");
        when(authService.isPlatform(user)).thenReturn(true);

        assertFalse(service.canRegisterMembers(user));
    }

    private User user(String id, String tenantId) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.getTenantId()).thenReturn(tenantId);
        return user;
    }

    private Member member(String id, String tenantId, String linkedUserId) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(id);
        when(member.getTenantId()).thenReturn(tenantId);
        when(member.getLinkedUserId()).thenReturn(linkedUserId);
        return member;
    }
}
