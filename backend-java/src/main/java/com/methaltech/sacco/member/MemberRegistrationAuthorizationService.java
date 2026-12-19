package com.methaltech.sacco.member;

import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.tenant.SaccoOfficialAssignment;
import com.methaltech.sacco.tenant.SaccoOfficialAssignmentRepository;
import org.springframework.stereotype.Service;

/**
 * Keeps member intake bound to the person currently assigned as the SACCO Secretary.
 * A permission grant alone is intentionally insufficient because protected/custom roles
 * can outlive an official transfer.
 */
@Service
class MemberRegistrationAuthorizationService {

    private final AuthService authService;
    private final MemberRepository memberRepository;
    private final SaccoOfficialAssignmentRepository officialAssignmentRepository;

    MemberRegistrationAuthorizationService(
            AuthService authService,
            MemberRepository memberRepository,
            SaccoOfficialAssignmentRepository officialAssignmentRepository) {
        this.authService = authService;
        this.memberRepository = memberRepository;
        this.officialAssignmentRepository = officialAssignmentRepository;
    }

    boolean canRegisterMembers(User user) {
        if (user == null || authService.isPlatform(user)
                || !authService.hasPermission(user, "members:create")) {
            return false;
        }
        String tenantId = user.getTenantId();
        if (tenantId == null || tenantId.isBlank()) return false;

        return memberRepository.findFirstByTenantIdAndLinkedUserId(tenantId, user.getId())
                .flatMap(member -> officialAssignmentRepository.findByTenantIdAndMemberId(tenantId, member.getId()))
                .map(SaccoOfficialAssignment::getOffice)
                .filter(SaccoOfficialAssignment.SECRETARY::equals)
                .isPresent();
    }
}
