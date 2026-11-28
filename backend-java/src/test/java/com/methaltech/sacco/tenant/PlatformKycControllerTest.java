package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PlatformKycControllerTest {

    private final TenantRepository tenantRepository = mock(TenantRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final SaccoOfficialAssignmentRepository officialRepository = mock(SaccoOfficialAssignmentRepository.class);
    private final SaccoPaymentAccountRepository paymentAccountRepository = mock(SaccoPaymentAccountRepository.class);
    private final TenantKycDocumentRepository tenantKycDocumentRepository = mock(TenantKycDocumentRepository.class);
    private final AuthService authService = mock(AuthService.class);
    private final User platformUser = mock(User.class);
    private final PlatformKycController controller = new PlatformKycController(
            tenantRepository, memberRepository, officialRepository, paymentAccountRepository,
            tenantKycDocumentRepository, authService);

    @BeforeEach
    void configure() {
        when(authService.authRequired()).thenReturn(ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiErrorResponse.of(401, "AUTH_REQUIRED", "Authentication required.")));
        when(authService.permissionRequired(any())).thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "PERMISSION_REQUIRED", "Permission required.")));
        when(authService.isPlatform(platformUser)).thenReturn(true);
    }

    @Test
    void requiresPlatformTenantAndMemberPermissions() {
        assertEquals(HttpStatus.UNAUTHORIZED, controller.saccos(null).getStatusCode());
        when(authService.currentSession("Bearer denied")).thenReturn(new AuthService.CurrentSession(null, platformUser));
        assertEquals(HttpStatus.FORBIDDEN, controller.saccos("Bearer denied").getStatusCode());
    }

    @Test
    void summarizesSaccoIdentityOfficialsAndEvidenceBackedMemberKyc() {
        allow("Bearer allowed");
        Tenant platform = new Tenant("tenant_platform", "Platform", "PLAT", "P-1", "Kampala", null, "pkg");
        Tenant sacco = new Tenant("tenant_one", "One SACCO", "ONE", "REG-1", "Wakiso", null, "pkg");
        MemberRepository.MemberKycCountView counts = mock(MemberRepository.MemberKycCountView.class);
        when(counts.getTenantId()).thenReturn("tenant_one");
        when(counts.getTotalMembers()).thenReturn(5L);
        when(counts.getVerifiedMembers()).thenReturn(3L);
        when(counts.getPendingMembers()).thenReturn(2L);
        when(counts.getEvidenceCompleteMembers()).thenReturn(5L);
        when(tenantRepository.findAllByOrderByNameAsc()).thenReturn(List.of(platform, sacco));
        when(memberRepository.summarizeKycByTenant()).thenReturn(List.of(counts));
        when(officialRepository.findByTenantIdInOrderByTenantIdAscOfficeAsc(List.of("tenant_one"))).thenReturn(List.of(
                official("chairperson"), official("vice-chairperson"), official("secretary"), official("treasurer")));
        List<Member> leaders = List.of(
                leader("chairperson"), leader("vice-chairperson"), leader("secretary"), leader("treasurer"));
        when(memberRepository.findAllById(any())).thenReturn(leaders);
        SaccoPaymentAccount account = mock(SaccoPaymentAccount.class);
        when(account.isBank()).thenReturn(true);
        when(account.getTenantId()).thenReturn("tenant_one");
        when(account.getAccountName()).thenReturn("One SACCO");
        when(account.getVerificationStatus()).thenReturn("confirmed");
        when(account.getBankDocumentStorageKey()).thenReturn("tenant/one/bank-confirmation.pdf");
        when(paymentAccountRepository.findByTenantIdInAndActiveTrueOrderByTenantIdAscCreatedAtAsc(List.of("tenant_one")))
                .thenReturn(List.of(account));
        TenantKycDocument registrationCertificate = organizationDocument("registration_certificate");
        TenantKycDocument bylaws = organizationDocument("bylaws");
        when(tenantKycDocumentRepository.findByTenantIdInOrderByTenantIdAscCreatedAtDesc(List.of("tenant_one")))
                .thenReturn(List.of(registrationCertificate, bylaws));

        ResponseEntity<?> response = controller.saccos("Bearer allowed");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        List<?> data = (List<?>) ((ApiResponse<?>) response.getBody()).data();
        assertEquals(1, data.size());
        PlatformKycController.SaccoKycSummary summary = (PlatformKycController.SaccoKycSummary) data.get(0);
        assertEquals("pending_review", summary.kycStatus());
        assertEquals(4, summary.officialsAssigned());
        assertEquals(4, summary.leadersWithContact());
        assertEquals(true, summary.registrationCertificatePresent());
        assertEquals(true, summary.bylawsPresent());
        assertEquals(true, summary.bankConfirmationDocumentPresent());
        assertEquals(true, summary.bankAccountInGroupName());
        assertEquals(5, summary.totalMembers());
        assertEquals(3, summary.verifiedMembers());
        assertFalse(summary.missingGroupEvidence().iterator().hasNext());
    }

    @Test
    void paginatesMinimalMemberKycDataAndRejectsUnknownSaccos() {
        allow("Bearer allowed");
        when(tenantRepository.existsById("missing")).thenReturn(false);
        assertEquals(HttpStatus.NOT_FOUND,
                controller.members("Bearer allowed", "missing", null, 0, 30).getStatusCode());

        Member member = mock(Member.class);
        when(member.getId()).thenReturn("member_one");
        when(member.getMembershipNo()).thenReturn("ONE-0001");
        when(member.getFullName()).thenReturn("Member One");
        when(member.getMemberType()).thenReturn("individual");
        when(member.getStatus()).thenReturn("active");
        when(member.getKycStatus()).thenReturn("verified");
        when(member.getFullName()).thenReturn("Member One");
        when(member.getPhone()).thenReturn("+256700000001");
        when(member.hasIdentityEvidence()).thenReturn(true);
        when(member.getJoiningDate()).thenReturn(LocalDate.of(2026, 1, 1));
        when(tenantRepository.existsById("tenant_one")).thenReturn(true);
        when(memberRepository.findByTenantId(any(String.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(member)));

        ResponseEntity<?> response = controller.members("Bearer allowed", "tenant_one", null, 0, 30);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        PagedResponse<?> body = (PagedResponse<?>) response.getBody();
        PlatformKycController.MemberKycItem item = (PlatformKycController.MemberKycItem) body.data().get(0);
        assertEquals("ONE-0001", item.membershipNo());
        assertEquals("verified", item.kycStatus());
        assertEquals(true, item.namePresent());
        assertEquals(true, item.identityDocumentPresent());
        assertEquals(true, item.contactPresent());
    }

    private SaccoOfficialAssignment official(String office) {
        return new SaccoOfficialAssignment("official_" + office, "tenant_one", office, "member_" + office, "user");
    }

    private Member leader(String office) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn("member_" + office);
        when(member.getPhone()).thenReturn("+256700000001");
        when(member.getEmail()).thenReturn("");
        return member;
    }

    private TenantKycDocument organizationDocument(String documentType) {
        TenantKycDocument document = mock(TenantKycDocument.class);
        when(document.getTenantId()).thenReturn("tenant_one");
        when(document.getDocumentType()).thenReturn(documentType);
        when(document.getVerificationStatus()).thenReturn("verified");
        return document;
    }

    private void allow(String token) {
        when(authService.currentSession(token)).thenReturn(new AuthService.CurrentSession(null, platformUser));
        when(authService.hasPermission(platformUser, "tenants:view")).thenReturn(true);
        when(authService.hasPermission(platformUser, "members:view")).thenReturn(true);
    }
}
