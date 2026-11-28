package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.DocumentStorageService;
import com.methaltech.sacco.notification.NotificationService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;

class TenantKycDocumentControllerTest {

    private final TenantKycDocumentRepository documentRepository = mock(TenantKycDocumentRepository.class);
    private final TenantRepository tenantRepository = mock(TenantRepository.class);
    private final DocumentStorageService storageService = mock(DocumentStorageService.class);
    private final AuthService authService = mock(AuthService.class);
    private final AuditService auditService = mock(AuditService.class);
    private final SaccoKycReadinessService readinessService = mock(SaccoKycReadinessService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final User staffUser = mock(User.class);
    private final User platformUser = mock(User.class);
    private final TenantKycDocumentController controller = new TenantKycDocumentController(
            documentRepository, tenantRepository, storageService, authService, auditService,
            readinessService, notificationService);

    @BeforeEach
    void configure() {
        when(authService.permissionRequired(any())).thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "PERMISSION_REQUIRED", "Permission required.")));
        when(staffUser.getTenantId()).thenReturn("tenant_one");
        when(documentRepository.findByTenantIdOrderByCreatedAtDesc("tenant_one")).thenReturn(List.of());
    }

    @Test
    void tenantStaffWithProfileManagementCanListOwnOrganizationDocuments() {
        when(authService.currentSession("Bearer staff"))
                .thenReturn(new AuthService.CurrentSession(null, staffUser));
        when(authService.hasPermission(staffUser, "sacco-profile:manage")).thenReturn(true);

        ResponseEntity<?> response = controller.list("Bearer staff", "another_tenant");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(List.of(), ((ApiResponse<?>) response.getBody()).data());
    }

    @Test
    void platformUserStillRequiresTenantViewPermission() {
        when(authService.currentSession("Bearer platform"))
                .thenReturn(new AuthService.CurrentSession(null, platformUser));
        when(authService.isPlatform(platformUser)).thenReturn(true);
        when(authService.hasPermission(platformUser, "sacco-profile:manage")).thenReturn(true);

        assertEquals(HttpStatus.FORBIDDEN,
                controller.list("Bearer platform", "tenant_one").getStatusCode());
    }

    @Test
    void replacementImmediatelySupersedesPreviouslyVerifiedEvidence() throws Exception {
        when(authService.currentSession("Bearer staff"))
                .thenReturn(new AuthService.CurrentSession(null, staffUser));
        when(authService.hasPermission(staffUser, "sacco-profile:manage")).thenReturn(true);
        when(staffUser.getId()).thenReturn("staff_user");
        when(tenantRepository.existsById("tenant_one")).thenReturn(true);
        when(documentRepository.existsByTenantIdAndDocumentTypeAndContentSha256(
                anyString(), anyString(), anyString())).thenReturn(false);
        when(storageService.storeTenantEvidence(anyString(), anyString(), anyString(), any(), any(), any()))
                .thenReturn("tenants/tenant_one/kyc/replacement.pdf");
        when(documentRepository.save(any(TenantKycDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        TenantKycDocument previous = new TenantKycDocument(
                "previous", "tenant_one", "registration_certificate", "old-key", "old.pdf",
                "application/pdf", "staff_user", "OLD-1", "Registrar", java.time.LocalDate.of(2020, 1, 1),
                null, "old-hash");
        previous.review("verified", "", "platform_user");
        when(documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
                "tenant_one", "registration_certificate")).thenReturn(List.of(previous));
        MockMultipartFile file = new MockMultipartFile(
                "file", "replacement.pdf", "application/pdf", "%PDF-1.7 evidence".getBytes());

        ResponseEntity<?> response = controller.upload(
                "Bearer staff", null, "registration_certificate", "NEW-2", "Registrar",
                "2026-01-01", "", file, new MockHttpServletRequest());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals("superseded", previous.getVerificationStatus());
        assertTrue(previous.getSupersededByDocumentId().startsWith("tenant_kyc_document_"));
    }

    @Test
    void reviewDecisionCannotBeChangedAfterVerification() {
        when(authService.currentSession("Bearer platform"))
                .thenReturn(new AuthService.CurrentSession(null, platformUser));
        when(authService.isPlatform(platformUser)).thenReturn(true);
        when(authService.hasPermission(platformUser, "tenants:manage")).thenReturn(true);
        when(platformUser.getId()).thenReturn("platform_user");
        TenantKycDocument document = new TenantKycDocument(
                "document", "tenant_one", "bylaws", "key", "bylaws.pdf", "application/pdf",
                "staff_user", null, null, null, null, "hash");
        document.review("verified", "", "first_reviewer");
        when(documentRepository.findByIdAndTenantId("document", "tenant_one"))
                .thenReturn(java.util.Optional.of(document));

        ResponseEntity<?> response = controller.review(
                "Bearer platform", "tenant_one", "document",
                new TenantKycDocumentController.ReviewRequest("rejected", "Changed decision"),
                new MockHttpServletRequest());

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("verified", document.getVerificationStatus());
    }
}
