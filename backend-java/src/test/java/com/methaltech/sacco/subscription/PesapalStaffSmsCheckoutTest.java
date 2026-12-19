package com.methaltech.sacco.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberAuthService;
import com.methaltech.sacco.member.MemberRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PesapalStaffSmsCheckoutTest {
    private final PesapalMemberPurchaseService purchases = mock(PesapalMemberPurchaseService.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final AuthService staffAuth = mock(AuthService.class);
    private final User staff = mock(User.class);
    private final PesapalMemberPurchaseController controller = new PesapalMemberPurchaseController(
            purchases, members, mock(MemberAuthService.class), staffAuth, branches);

    @BeforeEach
    void authenticatedStaffWithoutSubscriptionPermission() {
        when(staffAuth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, staff));
        when(staffAuth.permissionRequired("subscriptions:manage")).thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
        when(staff.getId()).thenReturn("staff-1");
        when(staff.getTenantId()).thenReturn("tenant-hoim");
        when(staff.getFullName()).thenReturn("Staff Example");
    }

    @Test
    void allStaffCanOpenSaccoSmsCheckout() {
        var request = request("sacco_sms", "tenant-hoim");
        assertThat(controller.staffCheckout("Bearer staff", "key", request).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(purchases).create(null, "tenant-hoim", request, "key", "staff", "staff-1", "Staff Example", null, null);
    }

    @Test
    void allStaffCanOpenMemberSmsCheckoutForAnActiveMember() {
        Member member = activeMember();
        var request = request("member_sms", null);
        assertThat(controller.staffCheckout("Bearer staff", "key", request).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(purchases).create(member, "tenant-hoim", request, "key", "staff", "staff-1", "Staff Example", null, null);
    }

    @Test
    void anotherSaccoIsRejectedBeforeBeneficiaryLookup() {
        assertThat(controller.staffCheckout("Bearer staff", "key", request("member_sms", "tenant-other")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(members, purchases);
    }

    @Test
    void branchScopedStaffCannotBuyForAMemberOutsideTheirBranch() {
        activeMember();
        var branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch-other");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant-hoim", "staff-1")).thenReturn(List.of(branch));
        assertThat(controller.staffCheckout("Bearer staff", "key", request("member_sms", null)).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        verifyNoInteractions(purchases);
    }

    @Test
    void subscriptionCheckoutStillRequiresSubscriptionPermission() {
        assertThat(controller.staffCheckout("Bearer staff", "key", request("member_subscription", null)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(purchases);
    }

    private Member activeMember() {
        var member = mock(Member.class);
        when(member.getStatus()).thenReturn("active");
        when(member.getBranchId()).thenReturn("branch-1");
        when(members.findFirstByTenantIdAndMembershipNoIgnoreCase("tenant-hoim", "HOIM-001"))
                .thenReturn(Optional.of(member));
        return member;
    }

    private PesapalMemberPurchaseService.PurchaseRequest request(String purchaseType, String tenantId) {
        return new PesapalMemberPurchaseService.PurchaseRequest(purchaseType, 20, "HOIM-001", null, tenantId);
    }
}
