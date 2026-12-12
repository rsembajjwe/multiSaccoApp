package com.methaltech.sacco.tenant;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.security.PhoneNumberNormalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
class SaccoKycReadinessService {

    static final String REGISTRATION_CERTIFICATE = "registration_certificate";
    static final String BYLAWS = "bylaws";
    static final Set<String> ORGANIZATION_EVIDENCE_TYPES = Set.of(
            REGISTRATION_CERTIFICATE, BYLAWS, "local_authority_letter");
    private static final List<String> REQUIRED_OFFICES = List.of(
            SaccoOfficialAssignment.CHAIRPERSON,
            SaccoOfficialAssignment.VICE_CHAIRPERSON,
            SaccoOfficialAssignment.SECRETARY,
            SaccoOfficialAssignment.TREASURER);

    private final TenantKycDocumentRepository documentRepository;
    private final SaccoOfficialAssignmentRepository officialRepository;
    private final MemberRepository memberRepository;
    private final SaccoPaymentAccountRepository paymentAccountRepository;

    SaccoKycReadinessService(
            TenantKycDocumentRepository documentRepository,
            SaccoOfficialAssignmentRepository officialRepository,
            MemberRepository memberRepository,
            SaccoPaymentAccountRepository paymentAccountRepository) {
        this.documentRepository = documentRepository;
        this.officialRepository = officialRepository;
        this.memberRepository = memberRepository;
        this.paymentAccountRepository = paymentAccountRepository;
    }

    Readiness assess(Tenant tenant) {
        List<String> missing = new ArrayList<>();
        if (!hasVerifiedDocument(tenant.getId(), REGISTRATION_CERTIFICATE)) {
            missing.add("verified registration certificate");
        }
        if (!hasVerifiedDocument(tenant.getId(), BYLAWS)) {
            missing.add("verified SACCO bylaws");
        }

        List<SaccoOfficialAssignment> assignments = officialRepository.findByTenantIdOrderByOfficeAsc(tenant.getId());
        for (String office : REQUIRED_OFFICES) {
            SaccoOfficialAssignment assignment = assignments.stream()
                    .filter(candidate -> office.equals(candidate.getOffice()))
                    .findFirst().orElse(null);
            Member member = assignment == null ? null : memberRepository.findById(assignment.getMemberId()).orElse(null);
            boolean ready = member != null
                    && tenant.getId().equals(member.getTenantId())
                    && "active".equals(member.getStatus())
                    && member.hasCurrentVerifiedKyc(LocalDate.now())
                    && PhoneNumberNormalizer.isUgandanMobile(member.getPhone());
            if (!ready) missing.add("active, KYC-verified " + office + " with an active Ugandan telephone");
        }

        List<SaccoPaymentAccount> confirmedBankAccounts = paymentAccountRepository
                .findByTenantIdAndActiveTrueOrderByChannelAscCreatedAtAsc(tenant.getId()).stream()
                .filter(SaccoPaymentAccount::isBank)
                .filter(account -> "confirmed".equals(account.getVerificationStatus()))
                .filter(account -> !blank(account.getBankDocumentStorageKey()))
                .toList();
        if (confirmedBankAccounts.isEmpty()) {
            missing.add("confirmed bank confirmation document");
        } else if (confirmedBankAccounts.stream()
                .noneMatch(account -> normalize(account.getAccountName()).equals(normalize(tenant.getName())))) {
            missing.add("confirmed bank account in the SACCO name");
        }
        return new Readiness(missing.isEmpty(), List.copyOf(missing));
    }

    private boolean hasVerifiedDocument(String tenantId, String documentType) {
        return documentRepository.findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(tenantId, documentType)
                .stream()
                .anyMatch(document -> "verified".equals(document.getVerificationStatus())
                        && !document.isExpired(LocalDate.now()));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    record Readiness(boolean ready, List<String> missingRequirements) {
    }
}
