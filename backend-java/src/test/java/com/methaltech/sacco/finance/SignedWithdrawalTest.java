package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.loan.LoanGuaranteeLiabilityService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberFundBalanceService;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.tenant.SavingsWithdrawalPolicyService;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

class SignedWithdrawalTest {
    private static final BigDecimal AMOUNT = new BigDecimal("80.00");
    private final FinancialTransactionRepository transactions = mock(FinancialTransactionRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final Member member = mock(Member.class);
    private final User treasurer = mock(User.class);
    private final User chair = mock(User.class);
    private final LoanGuaranteeLiabilityService guarantees = mock(LoanGuaranteeLiabilityService.class);
    private final WithdrawalFeeService fees = mock(WithdrawalFeeService.class);
    private final TreasuryCashPostingService cash = mock(TreasuryCashPostingService.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private FinancialTransactionController controller;

    @BeforeEach
    void setUp() {
        var access = mock(SubscriptionAccessService.class);
        var window = mock(SavingsWithdrawalPolicyService.class);
        var products = mock(FinancialProductSourceService.class);
        when(access.memberDepositAccess(member))
                .thenReturn(new SubscriptionAccessService.MemberDepositAccess(true, "", "", 1, 1));
        when(window.current("tenant"))
                .thenReturn(new SavingsWithdrawalPolicyService.WithdrawalWindow(true, "anytime", null, null, null));
        when(products.sourceTransactionType("tenant", "withdrawal")).thenReturn("withdrawal");
        controller = new FinancialTransactionController(transactions, members, branches, mock(TenantService.class),
                null, auth, mock(AuditService.class), mock(AccountingPeriodService.class), null, null,
                mock(MemberFundBalanceService.class), products, mock(NotificationService.class), access, null, cash,
                window, guarantees, fees);
        when(auth.currentSession("treasurer")).thenReturn(new AuthService.CurrentSession(null, treasurer));
        when(auth.currentSession("chair")).thenReturn(new AuthService.CurrentSession(null, chair));
        when(auth.canPostSaccoFunds(treasurer)).thenReturn(true);
        when(auth.isTreasurer(treasurer)).thenReturn(true);
        when(auth.isChairperson(chair)).thenReturn(true);
        when(auth.hasPermission(treasurer, "transactions:create")).thenReturn(true);
        when(treasurer.getId()).thenReturn("treasurer");
        when(treasurer.getTenantId()).thenReturn("tenant");
        when(chair.getId()).thenReturn("chair");
        when(chair.getTenantId()).thenReturn("tenant");

        when(member.getId()).thenReturn("member");
        when(member.getTenantId()).thenReturn("tenant");
        when(member.getBranchId()).thenReturn("branch");
        when(member.getStatus()).thenReturn("active");
        when(member.getAvailableSavings()).thenReturn(AMOUNT);
        when(guarantees.withdrawableSavings(member)).thenReturn(AMOUNT);
        when(members.lockWithdrawalMember("member", "tenant")).thenReturn(Optional.of(member));
        Branch branch = mock(Branch.class);
        when(branch.getTenantId()).thenReturn("tenant");
        when(branches.findById("branch")).thenReturn(Optional.of(branch));
        when(transactions.save(any(FinancialTransaction.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void cashSubmissionReservesSavingsAndOnlyChairCanPost() {
        var withdrawal = submit();
        assertEquals("pending_approval", withdrawal.getStatus());
        assertEquals("FORM-1", withdrawal.getWithdrawalAuthorizationReference());
        verify(member).placeSavingsHold(AMOUNT);
        verify(member, never()).applyPostedTransaction(any(), any());
        verify(cash, never()).recordMemberPayout(any(), any(), any(), any(), any(), any(), any());

        var approve = new FinancialTransactionController.UpdateTransactionStatusRequest("posted", null);
        assertEquals(HttpStatus.FORBIDDEN,
                controller.updateTransactionStatus("treasurer", withdrawal.getId(), approve, request).getStatusCode());
        assertEquals(HttpStatus.OK,
                controller.updateTransactionStatus("chair", withdrawal.getId(), approve, request).getStatusCode());
        assertEquals("posted", withdrawal.getStatus());
        verify(member).releaseSavingsHold(AMOUNT);
        verify(member).applyPostedTransaction("withdrawal", AMOUNT);
        verify(cash).recordMemberPayout(eq("tenant"), eq("member"), eq(AMOUNT),
                eq(withdrawal.getReference()), any(), eq(chair), any());
    }

    @Test
    void rejectionReleasesSavingsWithoutPosting() {
        var withdrawal = submit();
        var reject = new FinancialTransactionController.UpdateTransactionStatusRequest("rejected", "Incorrect form");
        assertEquals(HttpStatus.OK,
                controller.updateTransactionStatus("chair", withdrawal.getId(), reject, request).getStatusCode());
        assertEquals("rejected", withdrawal.getStatus());
        verify(member).releaseSavingsHold(AMOUNT);
        verify(member, never()).applyPostedTransaction(any(), any());
    }

    @Test
    void missingFormAndAmountsAboveLiabilityAdjustedBalanceAreRejected() {
        assertEquals(HttpStatus.BAD_REQUEST, create(AMOUNT, "").getStatusCode());
        assertEquals(HttpStatus.CONFLICT, create(AMOUNT.add(BigDecimal.ONE), "FORM-1").getStatusCode());
        verify(member, never()).placeSavingsHold(any());
        verify(transactions, never()).save(any());
    }

    @Test
    void bulkRefusesChangedPreviewAndReservesTheReviewedMaximum() {
        when(members.withdrawalMemberIds("tenant")).thenReturn(java.util.List.of("member"));
        var stale = new FinancialTransactionController.BulkWithdrawalRequest(
                "REGISTER-1", "cash", java.util.Map.of("member", AMOUNT.add(BigDecimal.ONE)));
        assertEquals(HttpStatus.CONFLICT, controller.bulkWithdrawals("treasurer", stale, request).getStatusCode());
        verify(member, never()).placeSavingsHold(any());

        var reviewed = new FinancialTransactionController.BulkWithdrawalRequest(
                "REGISTER-1", "cash", java.util.Map.of("member", AMOUNT));
        assertEquals(HttpStatus.CREATED, controller.bulkWithdrawals("treasurer", reviewed, request).getStatusCode());
        verify(member).placeSavingsHold(AMOUNT);
        verify(member, never()).applyPostedTransaction(any(), any());
    }

    @Test
    void reviewedFeeIsReservedAndStaysFixedThroughApproval() {
        var fee = new BigDecimal("5.00");
        var payout = new BigDecimal("75.00");
        when(fees.tiers("tenant")).thenReturn(java.util.List.of(
                new WithdrawalFeeService.Tier(BigDecimal.ZERO, null, fee)));
        assertEquals(HttpStatus.CONFLICT, create(payout, "FORM-FEE").getStatusCode());
        verify(member, never()).placeSavingsHold(any());

        assertEquals(HttpStatus.CREATED, controller.createTransaction("treasurer",
                new FinancialTransactionController.CreateTransactionRequest(null, null, "member", "withdrawal",
                        "cash", payout, "", "FORM-FEE", fee), request).getStatusCode());
        var captured = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactions).save(captured.capture());
        FinancialTransaction withdrawal = captured.getValue();
        assertEquals(fee, withdrawal.getWithdrawalFee());
        verify(member).placeSavingsHold(AMOUNT);

        when(fees.tiers("tenant")).thenReturn(java.util.List.of());
        when(transactions.lockDecision(withdrawal.getId())).thenReturn(Optional.of(withdrawal));
        var approve = new FinancialTransactionController.UpdateTransactionStatusRequest("posted", null);
        assertEquals(HttpStatus.OK,
                controller.updateTransactionStatus("chair", withdrawal.getId(), approve, request).getStatusCode());
        verify(member).releaseSavingsHold(AMOUNT);
        verify(member).applyPostedTransaction("withdrawal", AMOUNT);
        verify(cash).recordMemberPayout(eq("tenant"), eq("member"), eq(payout),
                eq(withdrawal.getReference()), any(), eq(chair), any());
    }

    private FinancialTransaction submit() {
        assertEquals(HttpStatus.CREATED, create(AMOUNT, "FORM-1").getStatusCode());
        var captured = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactions).save(captured.capture());
        FinancialTransaction withdrawal = captured.getValue();
        when(transactions.lockDecision(withdrawal.getId())).thenReturn(Optional.of(withdrawal));
        return withdrawal;
    }

    private org.springframework.http.ResponseEntity<?> create(BigDecimal amount, String form) {
        return controller.createTransaction("treasurer",
                new FinancialTransactionController.CreateTransactionRequest(null, null, "member", "withdrawal",
                        "cash", amount, "", form, null), request);
    }
}
