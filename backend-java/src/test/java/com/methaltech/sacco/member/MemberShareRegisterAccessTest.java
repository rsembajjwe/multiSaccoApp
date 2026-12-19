package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.finance.PrepaidSharePostingJob;
import com.methaltech.sacco.finance.SharePurchaseService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class MemberShareRegisterAccessTest {
    @Mock private MemberRepository members;
    @Mock private BranchLookup branches;
    @Mock private AuthService auth;
    @Mock private SharePurchaseService shares;
    @Mock private PrepaidSharePostingJob prepaidSharePosting;
    @Mock private User user;
    @Mock private Member member;
    @InjectMocks private MemberController controller;

    @BeforeEach
    void staffSession() {
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));
    }

    @Test
    void rejectsStaffWithoutTransactionViewBeforeLookingUpMember() {
        when(auth.permissionRequired("transactions:view")).thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
        assertEquals(HttpStatus.FORBIDDEN, controller.getMemberShareRegister("staff", "member", null).getStatusCode());
        verifyNoInteractions(members, shares);
    }

    @Test
    void hidesMemberFromAnotherSacco() {
        when(auth.hasPermission(user, "transactions:view")).thenReturn(true);
        when(user.getTenantId()).thenReturn("staff-tenant");
        when(members.findByIdAndTenantId("member", "staff-tenant")).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, controller.getMemberShareRegister("staff", "member", null).getStatusCode());
        verifyNoInteractions(shares);
    }

    @Test
    void enforcesManagedBranchesAndPassesTheSelectedMonth() {
        when(auth.hasPermission(user, "transactions:view")).thenReturn(true);
        when(user.getTenantId()).thenReturn("sacco");
        when(user.getId()).thenReturn("user");
        when(member.getTenantId()).thenReturn("sacco");
        when(member.getBranchId()).thenReturn("branch");
        when(members.findByIdAndTenantId("member", "sacco")).thenReturn(Optional.of(member));
        when(branches.managedBranchIds("sacco", "user")).thenReturn(List.of("different-branch"), List.of("branch"));
        assertEquals(HttpStatus.FORBIDDEN, controller.getMemberShareRegister("staff", "member", "2026-11").getStatusCode());
        verifyNoInteractions(shares);
        assertEquals(HttpStatus.OK, controller.getMemberShareRegister("staff", "member", "2026-11").getStatusCode());
        verify(shares).register(member, YearMonth.of(2026, 11));
    }
}
