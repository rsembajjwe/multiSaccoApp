package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SaccoKycReadinessServiceTest {

    private final TenantKycDocumentRepository documentRepository = mock(TenantKycDocumentRepository.class);
    private final SaccoOfficialAssignmentRepository officialRepository = mock(SaccoOfficialAssignmentRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final SaccoPaymentAccountRepository paymentAccountRepository = mock(SaccoPaymentAccountRepository.class);
    private final SaccoKycReadinessService service = new SaccoKycReadinessService(
            documentRepository, officialRepository, memberRepository, paymentAccountRepository);

    @Test
    void reportsEveryMissingActivationRequirement() {
        Tenant tenant = tenant();
        when(officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId())).thenReturn(List.of());
        when(paymentAccountRepository.findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()))
                .thenReturn(List.of());

        SaccoKycReadinessService.Readiness readiness = service.assess(tenant);

        assertFalse(readiness.ready());
        assertTrue(readiness.missingRequirements().stream().anyMatch(value -> value.contains("registration certificate")));
        assertTrue(readiness.missingRequirements().stream().anyMatch(value -> value.contains("bylaws")));
        assertTrue(readiness.missingRequirements().stream().anyMatch(value -> value.contains("chairperson")));
        assertTrue(readiness.missingRequirements().stream().anyMatch(value -> value.contains("bank confirmation")));
    }

    @Test
    void approvesOnlyVerifiedEvidenceOfficialsAndBankOwnership() {
        Tenant tenant = tenant();
        when(documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
                tenant.getId(), SaccoKycReadinessService.REGISTRATION_CERTIFICATE))
                .thenReturn(List.of(verifiedDocument("certificate", "registration_certificate", null)));
        when(documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
                tenant.getId(), SaccoKycReadinessService.BYLAWS))
                .thenReturn(List.of(verifiedDocument("bylaws", "bylaws", null)));
        List<String> offices = List.of("chairperson", "vice-chairperson", "secretary", "treasurer");
        List<SaccoOfficialAssignment> assignments = offices.stream()
                .map(office -> new SaccoOfficialAssignment("assignment_" + office, tenant.getId(), office, "member_" + office, "platform"))
                .toList();
        when(officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId())).thenReturn(assignments);
        for (String office : offices) {
            Member member = mock(Member.class);
            when(member.getTenantId()).thenReturn(tenant.getId());
            when(member.getStatus()).thenReturn("active");
            when(member.hasCurrentVerifiedKyc(LocalDate.now())).thenReturn(true);
            when(member.getPhone()).thenReturn("+256700000001");
            when(memberRepository.findById("member_" + office)).thenReturn(Optional.of(member));
        }
        SaccoPaymentAccount bank = mock(SaccoPaymentAccount.class);
        when(bank.isBank()).thenReturn(true);
        when(bank.getVerificationStatus()).thenReturn("confirmed");
        when(bank.getAccountName()).thenReturn("Ready SACCO");
        when(bank.getBankDocumentStorageKey()).thenReturn("tenant/ready/bank-confirmation.pdf");
        when(paymentAccountRepository.findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()))
                .thenReturn(List.of(bank));

        assertTrue(service.assess(tenant).ready());
    }

    @Test
    void emailWithoutAnActiveTelephoneDoesNotSatisfyOfficialReadiness() {
        Tenant tenant = tenant();
        SaccoOfficialAssignment chairperson = new SaccoOfficialAssignment(
                "assignment_chairperson", tenant.getId(), "chairperson", "member_chairperson", "platform");
        when(officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId()))
                .thenReturn(List.of(chairperson));
        Member member = mock(Member.class);
        when(member.getTenantId()).thenReturn(tenant.getId());
        when(member.getStatus()).thenReturn("active");
        when(member.hasCurrentVerifiedKyc(LocalDate.now())).thenReturn(true);
        when(member.getEmail()).thenReturn("chairperson@example.com");
        when(member.getPhone()).thenReturn("");
        when(memberRepository.findById("member_chairperson")).thenReturn(Optional.of(member));
        when(paymentAccountRepository.findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()))
                .thenReturn(List.of());

        SaccoKycReadinessService.Readiness readiness = service.assess(tenant);

        assertFalse(readiness.ready());
        assertTrue(readiness.missingRequirements().contains(
                "active, KYC-verified chairperson with an active Ugandan telephone"));
    }

    @Test
    void rejectsSubstituteOrganizationEvidenceAndConfirmedBankWithoutDocument() {
        Tenant tenant = tenant();
        when(documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
                tenant.getId(), SaccoKycReadinessService.REGISTRATION_CERTIFICATE))
                .thenReturn(List.of(verifiedDocument("certificate", "registration_certificate", null)));
        when(officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId())).thenReturn(List.of());
        SaccoPaymentAccount bank = mock(SaccoPaymentAccount.class);
        when(bank.isBank()).thenReturn(true);
        when(bank.getVerificationStatus()).thenReturn("confirmed");
        when(paymentAccountRepository.findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()))
                .thenReturn(List.of(bank));

        SaccoKycReadinessService.Readiness readiness = service.assess(tenant);

        assertFalse(readiness.ready());
        assertTrue(readiness.missingRequirements().contains("verified SACCO bylaws"));
        assertTrue(readiness.missingRequirements().contains("confirmed bank confirmation document"));
    }

    @Test
    void expiredVerifiedDocumentDoesNotSatisfyReadiness() {
        Tenant tenant = tenant();
        when(documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
                tenant.getId(), SaccoKycReadinessService.REGISTRATION_CERTIFICATE))
                .thenReturn(List.of(verifiedDocument(
                        "expired", "registration_certificate", LocalDate.now().minusDays(1))));
        when(officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId())).thenReturn(List.of());
        when(paymentAccountRepository.findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()))
                .thenReturn(List.of());

        assertTrue(service.assess(tenant).missingRequirements().contains("verified registration certificate"));
    }

    private TenantKycDocument verifiedDocument(String id, String type, LocalDate expiryDate) {
        TenantKycDocument document = new TenantKycDocument(
                id, "tenant_ready", type, "key-" + id, id + ".pdf", "application/pdf", "user",
                null, null, LocalDate.now().minusYears(1), expiryDate, "hash-" + id);
        document.review("verified", "", "reviewer");
        return document;
    }

    private Tenant tenant() {
        return new Tenant("tenant_ready", "Ready SACCO", "READ", "", "Kampala", null, "starter");
    }
}
