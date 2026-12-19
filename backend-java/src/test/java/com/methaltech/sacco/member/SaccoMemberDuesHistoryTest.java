package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SaccoMemberDuesHistoryTest {
    private final AuthService auth = mock(AuthService.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final SaccoMemberDuesService dues = mock(SaccoMemberDuesService.class);
    private final SaccoMemberDuesController controller =
            new SaccoMemberDuesController(auth, mock(MemberAuthService.class), members, branches, dues, mock(AuditService.class));
    private final User user = mock(User.class);
    private final Member member = mock(Member.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession("token")).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getId()).thenReturn("secretary");
        when(user.getTenantId()).thenReturn("sacco");
        when(auth.isSecretary(user)).thenReturn(true);
        when(auth.hasPermission(user, "members:create")).thenReturn(true);
        when(members.findById("member")).thenReturn(Optional.of(member));
        when(member.getTenantId()).thenReturn("sacco");
        when(member.getBranchId()).thenReturn("main");
    }

    @Test
    void secretaryCanReadDuesForAMemberInTheirBranch() {
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("main");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("sacco", "secretary")).thenReturn(List.of(branch));
        assertEquals(200, controller.memberDuesHistory("token", "member").getStatusCode().value());
        verify(dues).list(member);
    }

    @Test
    void hidesMembersOutsideTheTenantOrBranch() {
        when(member.getTenantId()).thenReturn("other-sacco");
        assertEquals(404, controller.memberDuesHistory("token", "member").getStatusCode().value());
        when(member.getTenantId()).thenReturn("sacco");
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("other-branch");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("sacco", "secretary")).thenReturn(List.of(branch));
        assertEquals(404, controller.memberDuesHistory("token", "member").getStatusCode().value());
        verifyNoInteractions(dues);
    }

    @Test
    void rejectsStaffWithoutDuesAccessBeforeLookingUpTheMember() {
        when(auth.hasPermission(user, "members:create")).thenReturn(false);
        assertEquals(403, controller.memberDuesHistory("token", "member").getStatusCode().value());
        verifyNoInteractions(members, dues);
    }

    @Test
    void cashDuesRequireOnlyTheAmountBecauseTheReceiptIsGeneratedByTheService() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        BigDecimal amount = BigDecimal.valueOf(15_000);
        var recorded = new SaccoMemberDuesService.Dues(
                "dues-one", 2026, "annual", amount, "cash", "paid", "RCT-SACCO-DUES-ABC123", Instant.now());
        when(member.getStatus()).thenReturn("active");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(dues.record(member, "cash", amount, user, "127.0.0.1")).thenReturn(recorded);

        var response = controller.registerDues(
                "token", "member", new SaccoMemberDuesController.PaymentChoice("cash", null, amount), request);

        assertEquals(200, response.getStatusCode().value());
        verify(dues).record(member, "cash", amount, user, "127.0.0.1");
    }
}
