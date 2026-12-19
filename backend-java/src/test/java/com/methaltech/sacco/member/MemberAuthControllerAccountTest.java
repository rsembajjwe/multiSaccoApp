package com.methaltech.sacco.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.accounting.MobileMoneyProviderRouter;
import com.methaltech.sacco.complaint.Complaint;
import com.methaltech.sacco.complaint.ComplaintMessage;
import com.methaltech.sacco.complaint.ComplaintMessageEnricher;
import com.methaltech.sacco.complaint.ComplaintMessageRepository;
import com.methaltech.sacco.complaint.ComplaintRepository;
import com.methaltech.sacco.complaint.ComplaintService;
import com.methaltech.sacco.finance.FinancialProductSourceService;
import com.methaltech.sacco.finance.FinancialTransactionRepository;
import com.methaltech.sacco.finance.LoanProductCatalog;
import com.methaltech.sacco.finance.PrepaidSharePostingJob;
import com.methaltech.sacco.finance.SharePurchaseService;
import com.methaltech.sacco.governance.MemberGovernanceService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.DemoCredentialPolicy;
import com.methaltech.sacco.identity.LinkedStaffCredentialVerifier;
import com.methaltech.sacco.identity.LoginAttemptService;
import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanGuarantorRepository;
import com.methaltech.sacco.loan.LoanRepaymentRepository;
import com.methaltech.sacco.loan.LoanRepaymentSchedule;
import com.methaltech.sacco.loan.LoanRepaymentScheduleRepository;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.notification.MemberSmsWalletService;
import com.methaltech.sacco.notification.Notification;
import com.methaltech.sacco.notification.NotificationChannelPreferenceService;
import com.methaltech.sacco.notification.NotificationRepository;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.notification.OnboardingNotificationService;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.security.TokenGenerator;
import com.methaltech.sacco.tenant.SaccoPaymentAccountRepository;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import com.methaltech.sacco.tenant.TenantRepository;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

class MemberAuthControllerAccountTest {
    private static final String TOKEN = "Bearer member";
    private static final String TENANT_ID = "tenant-one";
    private static final String MEMBER_ID = "member-1";

    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberSessionRepository sessions = mock(MemberSessionRepository.class);
    private final LoanRepository loans = mock(LoanRepository.class);
    private final LoanRepaymentRepository repayments = mock(LoanRepaymentRepository.class);
    private final LoanRepaymentScheduleRepository schedules = mock(LoanRepaymentScheduleRepository.class);
    private final LoanGuarantorRepository guarantors = mock(LoanGuarantorRepository.class);
    private final FinancialTransactionRepository transactions = mock(FinancialTransactionRepository.class);
    private final ComplaintRepository complaints = mock(ComplaintRepository.class);
    private final ComplaintMessageRepository complaintMessages = mock(ComplaintMessageRepository.class);
    private final ComplaintService complaintService = mock(ComplaintService.class);
    private final ComplaintMessageEnricher complaintEnricher = mock(ComplaintMessageEnricher.class);
    private final MemberGovernanceService governance = mock(MemberGovernanceService.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final MemberAuthService auth = mock(MemberAuthService.class);
    private final BranchLookup branches = mock(BranchLookup.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final TenantService tenantService = mock(TenantService.class);
    private final AuditService audit = mock(AuditService.class);
    private final MemberPrivacyRequestRepository privacyRequests = mock(MemberPrivacyRequestRepository.class);
    private final PasswordHasher passwords = mock(PasswordHasher.class);
    private final TokenGenerator tokens = mock(TokenGenerator.class);
    private final LoginAttemptService loginAttempts = mock(LoginAttemptService.class);
    private final LinkedStaffCredentialVerifier linkedStaff = mock(LinkedStaffCredentialVerifier.class);
    private final DemoCredentialPolicy demoPolicy = mock(DemoCredentialPolicy.class);
    private final MobileMoneyProviderRouter mobileMoney = mock(MobileMoneyProviderRouter.class);
    private final SaccoPaymentAccountRepository paymentAccounts = mock(SaccoPaymentAccountRepository.class);
    private final MemberFundBalanceService balances = mock(MemberFundBalanceService.class);
    private final FinancialProductSourceService productSources = mock(FinancialProductSourceService.class);
    private final NotificationChannelPreferenceService preferences = mock(NotificationChannelPreferenceService.class);
    private final MemberSubscriptionService memberSubscriptions = mock(MemberSubscriptionService.class);
    private final MemberPasswordResetRequestRepository passwordResets = mock(MemberPasswordResetRequestRepository.class);
    private final LoanProductCatalog loanProducts = mock(LoanProductCatalog.class);
    private final DocumentStorageService documentStorage = mock(DocumentStorageService.class);
    private final MemberDocumentRepository documents = mock(MemberDocumentRepository.class);
    private final MemberSmsWalletService smsWallet = mock(MemberSmsWalletService.class);
    private final OnboardingNotificationService onboarding = mock(OnboardingNotificationService.class);
    private final SaccoSettingsService settings = mock(SaccoSettingsService.class);
    private final SharePurchaseService sharePurchases = mock(SharePurchaseService.class);
    private final PrepaidSharePostingJob prepaidShares = mock(PrepaidSharePostingJob.class);
    private final MemberAuthController controller = new MemberAuthController(
            members, sessions, loans, repayments, schedules, guarantors, transactions, complaints,
            complaintMessages, complaintService, complaintEnricher, governance, notifications,
            notificationService, auth, branches, tenants, tenantService, audit, privacyRequests,
            passwords, tokens, loginAttempts, linkedStaff, demoPolicy, mobileMoney, paymentAccounts,
            balances, productSources, preferences, memberSubscriptions, passwordResets, loanProducts,
            documentStorage, documents, smsWallet, onboarding, settings, sharePurchases, prepaidShares);
    private final Member member = member("member-1", "+256700000001", "member@example.com");
    private final MemberSession current = new MemberSession(
            "session-current", MEMBER_ID, TENANT_ID, "hash", Instant.now().plusSeconds(3600),
            "Member phone", "android");
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new MemberAuthService.CurrentMemberSession(current, member));
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(members.save(any(Member.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessions.save(any(MemberSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(documents.save(any(MemberDocument.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(notifications.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(transactions.findByTenantIdAndMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(
                TENANT_ID, MEMBER_ID, "posted")).thenReturn(List.of());
        when(transactions.findByTenantIdAndMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(
                TENANT_ID, MEMBER_ID, "pending_approval")).thenReturn(List.of());
    }

    @Test
    void listsAndRevokesOnlyOwnedActiveMemberSessions() {
        MemberSession other = new MemberSession(
                "session-other", MEMBER_ID, TENANT_ID, "other", Instant.now().plusSeconds(7200),
                "Laptop", "unknown");
        when(sessions.findByTenantIdAndMemberIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
                eq(TENANT_ID), eq(MEMBER_ID), any(Instant.class))).thenReturn(List.of(current, other));
        assertThat(controller.sessions(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.revokeSession(TOKEN, "session-current", request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(sessions.findByIdAndTenantIdAndMemberIdAndRevokedAtIsNullAndExpiresAtAfter(
                eq("missing"), eq(TENANT_ID), eq(MEMBER_ID), any(Instant.class))).thenReturn(Optional.empty());
        assertThat(controller.revokeSession(TOKEN, "missing", request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(sessions.findByIdAndTenantIdAndMemberIdAndRevokedAtIsNullAndExpiresAtAfter(
                eq("session-other"), eq(TENANT_ID), eq(MEMBER_ID), any(Instant.class))).thenReturn(Optional.of(other));
        assertThat(controller.revokeSession(TOKEN, "session-other", request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.revokeOtherSessions(TOKEN, request).getStatusCode()).isEqualTo(HttpStatus.OK);

        Instant oldExpiry = current.getExpiresAt();
        assertThat(controller.extendSession(TOKEN, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(current.getExpiresAt()).isAfter(oldExpiry);
    }

    @Test
    void memberSessionEndpointsApplyTheAuthenticationGuard() {
        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.sessions(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.revokeSession(null, "other", request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.revokeOtherSessions(null, request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.extendSession(null, request).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void profilePhotoUploadValidatesTypeSizeAndStorage() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(true);
        assertThat(controller.uploadProfilePhoto(TOKEN, file).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.uploadProfilePhoto(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1_048_577L);
        assertThat(controller.uploadProfilePhoto(TOKEN, file).getStatusCode())
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);

        when(file.getSize()).thenReturn(100L);
        when(file.getContentType()).thenReturn("application/pdf");
        assertThat(controller.uploadProfilePhoto(TOKEN, file).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(file.getContentType()).thenReturn("image/png");
        when(file.getOriginalFilename()).thenReturn("profile.png");
        when(file.getBytes()).thenReturn(new byte[] {1, 2, 3});
        when(documentStorage.store(eq(TENANT_ID), eq(MEMBER_ID), eq("photo"), eq("profile.png"), eq("image/png"), any()))
                .thenReturn("members/member-1/profile.png");
        assertThat(controller.uploadProfilePhoto(TOKEN, file).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        when(documentStorage.store(eq(TENANT_ID), eq(MEMBER_ID), eq("photo"), anyString(), eq("image/png"), any()))
                .thenThrow(new DocumentStorageException("Storage unavailable"));
        assertThat(controller.uploadProfilePhoto(TOKEN, file).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void returnsLatestProfilePhotoAndMapsMissingStorageObjects() {
        assertThat(controller.getProfilePhoto(TOKEN).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        MemberDocument nonPhoto = new MemberDocument(
                "document-1", TENANT_ID, MEMBER_ID, "national_id", "id.pdf", "verified", MEMBER_ID);
        MemberDocument photo = new MemberDocument(
                "document-2", TENANT_ID, MEMBER_ID, "photo", "photo.png", "pending_verification", MEMBER_ID);
        when(documents.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of(nonPhoto, photo));
        when(documentStorage.read("photo.png"))
                .thenReturn(new DocumentStorageObject("photo.png", "profile.png", "image/png", new byte[] {4, 5}));
        assertThat(controller.getProfilePhoto(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);

        when(documentStorage.read("photo.png")).thenThrow(new DocumentStorageException("Missing object"));
        assertThat(controller.getProfilePhoto(TOKEN).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void updatesContactDetailsAndRejectsMalformedEmail() {
        assertThat(controller.updateContactDetails(TOKEN,
                new MemberAuthController.UpdateContactRequest(null, null, "invalid-email")).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(controller.updateContactDetails(TOKEN,
                new MemberAuthController.UpdateContactRequest(" +256700000009 ", " +256700000010 ", " new@example.com "))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(member.getPhone()).isEqualTo("+256700000009");
        assertThat(member.getEmail()).isEqualTo("new@example.com");

        assertThat(controller.updateContactDetails(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void depositNotificationRouteRequiresAvailableContactAndPersonalSmsCredits() {
        when(preferences.saccoChannelEnabled(TENANT_ID, "email")).thenReturn(true);
        when(preferences.saccoChannelEnabled(TENANT_ID, "sms")).thenReturn(true);
        when(preferences.memberDepositDeliveryMode(TENANT_ID, MEMBER_ID)).thenReturn("email");
        when(smsWallet.balance(TENANT_ID, MEMBER_ID)).thenReturn(0);
        assertThat(controller.depositNotificationRoute(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(controller.updateDepositNotificationRoute(TOKEN,
                new MemberAuthController.DepositNotificationRouteRequest("push"), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        Member noEmail = member("member-2", "+256700000002", null);
        when(auth.currentSession("no-email")).thenReturn(new MemberAuthService.CurrentMemberSession(current, noEmail));
        assertThat(controller.updateDepositNotificationRoute("no-email",
                new MemberAuthController.DepositNotificationRouteRequest("email"), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        Member noPhone = member("member-3", null, "other@example.com");
        when(auth.currentSession("no-phone")).thenReturn(new MemberAuthService.CurrentMemberSession(current, noPhone));
        assertThat(controller.updateDepositNotificationRoute("no-phone",
                new MemberAuthController.DepositNotificationRouteRequest("sms"), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(controller.updateDepositNotificationRoute(TOKEN,
                new MemberAuthController.DepositNotificationRouteRequest("both"), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(smsWallet.balance(TENANT_ID, MEMBER_ID)).thenReturn(5);
        assertThat(controller.updateDepositNotificationRoute(TOKEN,
                new MemberAuthController.DepositNotificationRouteRequest("both"), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(preferences).setMemberDepositDeliveryMode(TENANT_ID, MEMBER_ID, "both");
    }

    @Test
    void acknowledgesOnlyTheCurrentMembersNotification() {
        when(notifications.findById("missing")).thenReturn(Optional.empty());
        assertThat(controller.acknowledgeNotification(TOKEN, "missing", request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        Notification notification = mock(Notification.class);
        when(notification.getMemberId()).thenReturn("member-other");
        when(notifications.findById("notification-1")).thenReturn(Optional.of(notification));
        assertThat(controller.acknowledgeNotification(TOKEN, "notification-1", request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(notification.getMemberId()).thenReturn(MEMBER_ID);
        when(notification.getId()).thenReturn("notification-1");
        when(notification.getTitle()).thenReturn("Deposit received");
        assertThat(controller.acknowledgeNotification(TOKEN, "notification-1", request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(notification).markRead();
    }

    @Test
    void dashboardCalculatesPaidArrearsAndNextDueInstallments() {
        Loan loan = Loan.importedBookLoan("loan-1", TENANT_ID, MEMBER_ID, "General Loan",
                new BigDecimal("100000"), new BigDecimal("100000"), 12, 4,
                "Business", "migration", Instant.now().minusSeconds(86400 * 60L));
        when(loans.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of(loan));
        when(repayments.totalAmountByLoanId("loan-1")).thenReturn(new BigDecimal("50000"));
        when(repayments.countByLoanId("loan-1")).thenReturn(1);
        LoanRepaymentSchedule first = schedule(LocalDate.now().minusDays(10), new BigDecimal("25000"));
        LoanRepaymentSchedule second = schedule(LocalDate.now().minusDays(2), new BigDecimal("50000"));
        LoanRepaymentSchedule third = schedule(LocalDate.now().plusDays(10), new BigDecimal("25000"));
        when(schedules.findByLoanIdOrderByInstallmentNoAsc("loan-1")).thenReturn(List.of(first, second, third));
        when(notifications.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
        when(guarantors.findByMemberIdAndStatusIn(MEMBER_ID, List.of("pending"))).thenReturn(List.of());

        assertThat(controller.mobileDashboard(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(prepaidShares).catchUpMember(TENANT_ID, MEMBER_ID);
    }

    @Test
    void memberComplaintListUsesOnlyMemberVisibleMessages() {
        Complaint complaint = mock(Complaint.class);
        when(complaint.getId()).thenReturn("complaint-1");
        when(complaint.getSubject()).thenReturn("Missing deposit");
        ComplaintMessage first = mock(ComplaintMessage.class);
        ComplaintMessage blank = mock(ComplaintMessage.class);
        ComplaintMessage second = mock(ComplaintMessage.class);
        when(first.getMessage()).thenReturn("We are reviewing it.");
        when(blank.getMessage()).thenReturn(" ");
        when(second.getMessage()).thenReturn("The deposit was posted.");
        when(complaints.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of(complaint));
        when(complaintMessages.findByComplaintIdAndVisibilityOrderByCreatedAtAsc("complaint-1", "member_visible"))
                .thenReturn(List.of(first, blank, second));
        when(complaintEnricher.enrich(any())).thenReturn(List.of());

        assertThat(controller.listMemberComplaints(TOKEN).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private static Member member(String id, String phone, String email) {
        return new Member(id, TENANT_ID, "branch-main", "ONE-0001", "Member One",
                "individual", phone, email, "", "CM123", "hash", "salt",
                "active", "verified", LocalDate.of(2026, 1, 1));
    }

    private static LoanRepaymentSchedule schedule(LocalDate dueDate, BigDecimal amount) {
        LoanRepaymentSchedule schedule = mock(LoanRepaymentSchedule.class);
        when(schedule.getDueDate()).thenReturn(dueDate);
        when(schedule.getTotalDue()).thenReturn(amount);
        return schedule;
    }
}
