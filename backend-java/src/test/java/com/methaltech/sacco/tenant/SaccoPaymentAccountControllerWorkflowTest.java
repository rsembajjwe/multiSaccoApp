package com.methaltech.sacco.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.DocumentStorageException;
import com.methaltech.sacco.member.DocumentStorageObject;
import com.methaltech.sacco.member.DocumentStorageService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

class SaccoPaymentAccountControllerWorkflowTest {
    private static final String TOKEN = "Bearer manager";
    private static final String TENANT_ID = "tenant-one";

    private final SaccoPaymentAccountRepository accounts = mock(SaccoPaymentAccountRepository.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final DocumentStorageService storage = mock(DocumentStorageService.class);
    private final SaccoPaymentAccountController controller =
            new SaccoPaymentAccountController(accounts, tenants, auth, audit, storage);
    private final User user = mock(User.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final Tenant tenant = new Tenant(
            TENANT_ID, "One SACCO", "ONE", "REG-1", "Kampala", LocalDate.now().plusYears(1), "starter");

    @BeforeEach
    void setUp() {
        tenant.updateAllowedCollectionMode(CollectionMode.BOTH);
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        when(auth.permissionRequired(anyString())).thenReturn(ResponseEntity.status(403).build());
        when(auth.hasPermission(user, "tenants:view")).thenReturn(true);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(true);
        when(user.getId()).thenReturn("manager-1");
        when(user.getTenantId()).thenReturn(TENANT_ID);
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));
        when(accounts.save(any(SaccoPaymentAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
    }

    @Test
    void updatesActiveAndInactiveAccountsWithinTheResolvedTenant() {
        SaccoPaymentAccount bank = bankAccount();
        when(accounts.findByIdAndTenantId("account-1", TENANT_ID)).thenReturn(Optional.of(bank));

        assertThat(controller.update(TOKEN, null, "missing", bankRequest(true), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        tenant.updateAllowedCollectionMode(CollectionMode.MOBILE_MONEY_ONLY);
        assertThat(controller.update(TOKEN, null, "account-1", bankRequest(true), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(controller.update(TOKEN, null, "account-1", bankRequest(false), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        tenant.updateAllowedCollectionMode(CollectionMode.BOTH);
        assertThat(controller.update(TOKEN, null, "account-1", bankRequest(true), request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(bank.isActive()).isTrue();
    }

    @Test
    void bankEvidenceUploadValidatesAccountFileAndStorageFailures() throws Exception {
        SaccoPaymentAccount mobile = new SaccoPaymentAccount(
                "mobile-1", TENANT_ID, "mobile_money", "mtn", "One SACCO", "+256772000000",
                null, null, null, null);
        when(accounts.findByIdAndTenantId("mobile-1", TENANT_ID)).thenReturn(Optional.of(mobile));
        MultipartFile file = mock(MultipartFile.class);
        assertThat(controller.submitBankDocument(TOKEN, null, "mobile-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        SaccoPaymentAccount bank = bankAccount();
        when(accounts.findByIdAndTenantId("account-1", TENANT_ID)).thenReturn(Optional.of(bank));
        when(file.isEmpty()).thenReturn(true);
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(10L * 1024L * 1024L + 1);
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(file.getSize()).thenReturn(100L);
        when(file.getContentType()).thenReturn("text/plain");
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(file.getContentType()).thenReturn("application/pdf");
        when(file.getOriginalFilename()).thenReturn("evidence.pdf");
        doReturn(new byte[] {1, 2}).when(file).getBytes();
        when(storage.storeTenantEvidence(eq(TENANT_ID), eq("bank-account"), eq("account-1"),
                eq("evidence.pdf"), eq("application/pdf"), any())).thenReturn("bank/evidence.pdf");
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(bank.getVerificationStatus()).isEqualTo("pending_review");

        when(file.getBytes()).thenThrow(new IOException("Unreadable"));
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        doReturn(new byte[] {1, 2}).when(file).getBytes();
        when(storage.storeTenantEvidence(eq(TENANT_ID), eq("bank-account"), eq("account-1"),
                eq("evidence.pdf"), eq("application/pdf"), any()))
                .thenThrow(new DocumentStorageException("Rejected"));
        assertThat(controller.submitBankDocument(TOKEN, null, "account-1", file, request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void bankDocumentDownloadReturnsStoredContentAndSafeFilename() {
        SaccoPaymentAccount bank = bankAccount();
        when(accounts.findByIdAndTenantId("account-1", TENANT_ID)).thenReturn(Optional.of(bank));
        assertThat(controller.bankDocument(TOKEN, null, "account-1").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        bank.submitBankDocument("bank/evidence.pdf", "evidence\r\n\".pdf", "submitter-1");
        when(storage.read("bank/evidence.pdf")).thenReturn(
                new DocumentStorageObject("bank/evidence.pdf", "evidence.pdf", "application/pdf", new byte[] {1, 2}));
        assertThat(controller.bankDocument(TOKEN, null, "account-1").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void proprietorReviewEnforcesPlatformMakerCheckerStatusAndReason() {
        when(auth.isPlatform(user)).thenReturn(true);
        SaccoPaymentAccount bank = bankAccount();
        when(accounts.findByIdAndTenantId("account-1", TENANT_ID)).thenReturn(Optional.of(bank));
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "missing",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        SaccoPaymentAccount mobile = new SaccoPaymentAccount(
                "mobile-1", TENANT_ID, "mobile_money", "mtn", "One SACCO", "+256772000000",
                null, null, null, null);
        when(accounts.findByIdAndTenantId("mobile-1", TENANT_ID)).thenReturn(Optional.of(mobile));
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "mobile-1",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        bank.submitBankDocument("bank/evidence.pdf", "evidence.pdf", "manager-1");
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(user.getId()).thenReturn("reviewer-1");
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("pending", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("rejected", " "), request).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", "Ownership verified"), request)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bank.getVerificationStatus()).isEqualTo("confirmed");
    }

    @Test
    void paymentAccountWorkflowsApplyAuthenticationAndPlatformTenantSelection() {
        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.update(null, null, "account-1", bankRequest(true), request).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.submitBankDocument(null, null, "account-1", null, request).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.isPlatform(user)).thenReturn(true);
        assertThat(controller.update(TOKEN, null, "account-1", bankRequest(true), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.hasPermission(user, "tenants:manage")).thenReturn(false);
        assertThat(controller.reviewBankAccount(TOKEN, TENANT_ID, "account-1",
                new SaccoPaymentAccountController.BankVerificationRequest("confirmed", ""), request).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    private static SaccoPaymentAccount bankAccount() {
        return new SaccoPaymentAccount("account-1", TENANT_ID, "bank", null, "One SACCO", "00112233",
                "Tereka Bank", "Main", "TEREUGKA", "Use reference");
    }

    private static SaccoPaymentAccountController.PaymentAccountRequest bankRequest(boolean active) {
        return new SaccoPaymentAccountController.PaymentAccountRequest(
                "bank", null, "One SACCO", "00112233", "Tereka Bank",
                "Main", "TEREUGKA", "Use reference", active);
    }
}
