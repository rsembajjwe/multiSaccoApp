package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.identity.OfficialStaffAccountService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.tenant.SaccoOfficialAssignmentRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class SaccoOfficialOnboardingServiceTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final SaccoOfficialAssignmentRepository assignmentRepository = mock(SaccoOfficialAssignmentRepository.class);
    private final OfficialStaffAccountService staffAccountService = mock(OfficialStaffAccountService.class);
    private final PasswordHasher passwordHasher = mock(PasswordHasher.class);
    private final SaccoOfficialOnboardingService service = new SaccoOfficialOnboardingService(
            memberRepository, assignmentRepository, staffAccountService, passwordHasher);

    @Test
    void createsFourMembersAssignmentsAndStaffAccounts() {
        Branch branch = mock(Branch.class);
        User user = mock(User.class);
        when(branch.getId()).thenReturn("branch_main");
        when(user.getId()).thenReturn("user_official");
        when(memberRepository.save(any(Member.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(passwordHasher.hash(anyString())).thenReturn(new PasswordHasher.PasswordHash("hash", "salt"));
        when(staffAccountService.create(anyString(), anyString(), anyString(), any(), anyString(), anyString(), anyString()))
                .thenReturn(user);

        List<Member> members = service.onboard(
                "tenant_new", "NEWC", "Kampala", branch, validOfficials(), "platform_admin");

        assertEquals(4, members.size());
        verify(assignmentRepository, org.mockito.Mockito.times(4)).save(any());
        verify(staffAccountService, org.mockito.Mockito.times(4))
                .create(anyString(), anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void selfRegistrationCreatesOnlyTheFourOfficialsStartingAtMembershipNumberOne() {
        Branch branch = mock(Branch.class);
        User user = mock(User.class);
        when(branch.getId()).thenReturn("branch_main");
        when(user.getId()).thenReturn("user_official");
        when(memberRepository.countByTenantId("tenant_new")).thenReturn(0L);
        when(memberRepository.existsByTenantIdAndMembershipNoIgnoreCase(anyString(), anyString()))
                .thenReturn(false);
        when(memberRepository.save(any(Member.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(passwordHasher.hash(anyString())).thenReturn(new PasswordHasher.PasswordHash("hash", "salt"));
        when(staffAccountService.createForSelfRegistration(
                anyString(), anyString(), anyString(), any(), anyString())).thenReturn(user);

        List<Member> members = service.onboardSelfRegistered(
                "tenant_new", "NEWC", "Kampala", branch, validOfficials());

        assertEquals(4, members.size());
        assertEquals(List.of("NEWC-0001", "NEWC-0002", "NEWC-0003", "NEWC-0004"),
                members.stream().map(Member::getMembershipNo).toList());
        assertTrue(members.stream().allMatch(member -> "individual".equals(member.getMemberType())));
        assertTrue(members.stream().allMatch(member -> "active".equals(member.getStatus())));
        verify(assignmentRepository, org.mockito.Mockito.times(4)).save(any());
        verify(staffAccountService, org.mockito.Mockito.times(4))
                .createForSelfRegistration(anyString(), anyString(), anyString(), any(), anyString());
    }

    @Test
    void rejectsOfficialWithoutReachableDeliveryContact() {
        List<SaccoOfficialOnboardingService.OfficialInput> invalid = List.of(
                new SaccoOfficialOnboardingService.OfficialInput("chairperson", "Chair", "", "", "email"),
                validOfficials().get(1),
                validOfficials().get(2),
                validOfficials().get(3));

        assertThrows(IllegalArgumentException.class, () -> service.onboard(
                "tenant_new", "NEWC", "Kampala", mock(Branch.class), invalid, "platform_admin"));
        verify(memberRepository, never()).save(any());
    }

    @Test
    void rejectsEmailOnlyOfficialBecauseAnActiveTelephoneIsMandatory() {
        List<SaccoOfficialOnboardingService.OfficialInput> invalid = List.of(
                new SaccoOfficialOnboardingService.OfficialInput(
                        "chairperson", "Chair", "chair@example.com", "", "email"),
                validOfficials().get(1),
                validOfficials().get(2),
                validOfficials().get(3));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.onboard(
                "tenant_new", "NEWC", "Kampala", mock(Branch.class), invalid, "platform_admin"));

        assertEquals("Every official requires a name and an active Ugandan mobile number.", error.getMessage());
        verify(memberRepository, never()).save(any());
    }

    private List<SaccoOfficialOnboardingService.OfficialInput> validOfficials() {
        return List.of(
                new SaccoOfficialOnboardingService.OfficialInput("chairperson", "Chair", "chair@example.com", "+256700000001", "email"),
                new SaccoOfficialOnboardingService.OfficialInput("vice-chairperson", "Vice Chair", "vice@example.com", "+256700000004", "email"),
                new SaccoOfficialOnboardingService.OfficialInput("treasurer", "Treasurer", "", "+256700000002", "sms"),
                new SaccoOfficialOnboardingService.OfficialInput("secretary", "Secretary", "secretary@example.com", "+256700000003", "email"));
    }
}
