package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/platform-kyc")
class PlatformKycController {

    private static final Set<String> REQUIRED_OFFICES = Set.of(
            SaccoOfficialAssignment.CHAIRPERSON,
            SaccoOfficialAssignment.VICE_CHAIRPERSON,
            SaccoOfficialAssignment.SECRETARY,
            SaccoOfficialAssignment.TREASURER);

    private final TenantRepository tenantRepository;
    private final MemberRepository memberRepository;
    private final SaccoOfficialAssignmentRepository officialRepository;
    private final SaccoPaymentAccountRepository paymentAccountRepository;
    private final TenantKycDocumentRepository tenantKycDocumentRepository;
    private final AuthService authService;

    PlatformKycController(
            TenantRepository tenantRepository,
            MemberRepository memberRepository,
            SaccoOfficialAssignmentRepository officialRepository,
            SaccoPaymentAccountRepository paymentAccountRepository,
            TenantKycDocumentRepository tenantKycDocumentRepository,
            AuthService authService) {
        this.tenantRepository = tenantRepository;
        this.memberRepository = memberRepository;
        this.officialRepository = officialRepository;
        this.paymentAccountRepository = paymentAccountRepository;
        this.tenantKycDocumentRepository = tenantKycDocumentRepository;
        this.authService = authService;
    }

    @GetMapping("/saccos")
    ResponseEntity<?> saccos(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        ResponseEntity<?> denied = requirePlatformKycAccess(session);
        if (denied != null) return denied;

        List<Tenant> tenants = tenantRepository.findAllByOrderByNameAsc().stream()
                .filter(tenant -> !"tenant_platform".equals(tenant.getId()))
                .toList();
        List<String> tenantIds = tenants.stream().map(Tenant::getId).toList();
        Map<String, MemberRepository.MemberKycCountView> counts = memberRepository.summarizeKycByTenant().stream()
                .collect(Collectors.toMap(MemberRepository.MemberKycCountView::getTenantId, Function.identity()));
        List<SaccoOfficialAssignment> assignments = officialRepository
                .findByTenantIdInOrderByTenantIdAscOfficeAsc(tenantIds);
        Map<String, Set<String>> offices = assignments.stream()
                .collect(Collectors.groupingBy(
                        SaccoOfficialAssignment::getTenantId,
                        Collectors.mapping(SaccoOfficialAssignment::getOffice, Collectors.toSet())));
        Map<String, Member> leaders = memberRepository.findAllById(assignments.stream()
                        .map(SaccoOfficialAssignment::getMemberId).distinct().toList()).stream()
                .collect(Collectors.toMap(Member::getId, Function.identity()));
        Map<String, Set<String>> leadersWithContact = assignments.stream()
                .filter(assignment -> hasContact(leaders.get(assignment.getMemberId())))
                .collect(Collectors.groupingBy(
                        SaccoOfficialAssignment::getTenantId,
                        Collectors.mapping(SaccoOfficialAssignment::getOffice, Collectors.toSet())));
        Map<String, List<SaccoPaymentAccount>> bankAccounts = paymentAccountRepository
                .findByTenantIdInAndActiveTrueOrderByTenantIdAscCreatedAtAsc(tenantIds).stream()
                .filter(SaccoPaymentAccount::isBank)
                .filter(account -> "confirmed".equals(account.getVerificationStatus()))
                .collect(Collectors.groupingBy(SaccoPaymentAccount::getTenantId));
        Map<String, Set<String>> verifiedOrganizationEvidence = tenantKycDocumentRepository
                .findByTenantIdInOrderByTenantIdAscCreatedAtDesc(tenantIds).stream()
                .filter(document -> "verified".equals(document.getVerificationStatus()))
                .filter(document -> !document.isExpired(java.time.LocalDate.now()))
                .filter(document -> SaccoKycReadinessService.ORGANIZATION_EVIDENCE_TYPES.contains(document.getDocumentType()))
                .collect(Collectors.groupingBy(
                        TenantKycDocument::getTenantId,
                        Collectors.mapping(TenantKycDocument::getDocumentType, Collectors.toSet())));

        return ResponseEntity.ok(ApiResponse.of(tenants.stream()
                .map(tenant -> SaccoKycSummary.from(
                        tenant,
                        counts.get(tenant.getId()),
                        offices.getOrDefault(tenant.getId(), Set.of()),
                        leadersWithContact.getOrDefault(tenant.getId(), Set.of()),
                        bankAccounts.getOrDefault(tenant.getId(), List.of()),
                        verifiedOrganizationEvidence.getOrDefault(tenant.getId(), Set.of())))
                .toList()));
    }

    @GetMapping("/saccos/{tenantId}/members")
    ResponseEntity<?> members(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String tenantId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "30") int size) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        ResponseEntity<?> denied = requirePlatformKycAccess(session);
        if (denied != null) return denied;
        if ("tenant_platform".equals(tenantId) || !tenantRepository.existsById(tenantId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SACCO_NOT_FOUND", "The requested SACCO was not found."));
        }
        if (page < 0 || size < 1 || size > 100) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAGE", "Page must be non-negative and size must be between 1 and 100."));
        }
        String term = search == null ? "" : search.trim();
        PageRequest pageable = PageRequest.of(page, size, Sort.by("membershipNo").ascending());
        Page<Member> result = term.isEmpty()
                ? memberRepository.findByTenantId(tenantId, pageable)
                : memberRepository.searchByTenantId(tenantId, term, pageable);
        return ResponseEntity.ok(PagedResponse.of(
                result.getContent().stream().map(MemberKycItem::from).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
    }

    private ResponseEntity<?> requirePlatformKycAccess(AuthService.CurrentSession session) {
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user())
                || !authService.hasPermission(session.user(), "tenants:view")
                || !authService.hasPermission(session.user(), "members:view")) {
            return authService.permissionRequired("tenants:view and members:view");
        }
        return null;
    }

    record SaccoKycSummary(
            String tenantId,
            String saccoCode,
            String name,
            String lifecycleStatus,
            String registrationNo,
            String district,
            String country,
            String kycStatus,
            int officialsAssigned,
            int officialsRequired,
            int leadersWithContact,
            boolean registrationCertificatePresent,
            boolean bylawsPresent,
            boolean bankAccountPresent,
            boolean bankConfirmationDocumentPresent,
            boolean bankAccountInGroupName,
            long totalMembers,
            long verifiedMembers,
            long pendingMembers,
            long rejectedMembers,
            long expiredMembers,
            List<String> missingGroupEvidence) {

        static SaccoKycSummary from(
                Tenant tenant,
                MemberRepository.MemberKycCountView counts,
                Set<String> assignedOffices,
                Set<String> leadersWithContact,
                List<SaccoPaymentAccount> bankAccounts,
                Set<String> verifiedDocumentTypes) {
            List<String> missing = new java.util.ArrayList<>();
            boolean registrationCertificatePresent = verifiedDocumentTypes
                    .contains(SaccoKycReadinessService.REGISTRATION_CERTIFICATE);
            boolean bylawsPresent = verifiedDocumentTypes.contains(SaccoKycReadinessService.BYLAWS);
            if (!registrationCertificatePresent) missing.add("Verified registration certificate");
            if (!bylawsPresent) missing.add("Verified SACCO bylaws");
            REQUIRED_OFFICES.stream()
                    .filter(office -> !assignedOffices.contains(office))
                    .sorted()
                    .forEach(office -> missing.add("Group leader: " + office));
            REQUIRED_OFFICES.stream()
                    .filter(assignedOffices::contains)
                    .filter(office -> !leadersWithContact.contains(office))
                    .sorted()
                    .forEach(office -> missing.add("Leader contact: " + office));
            boolean bankAccountPresent = !bankAccounts.isEmpty();
            boolean bankConfirmationDocumentPresent = bankAccounts.stream()
                    .anyMatch(account -> !blank(account.getBankDocumentStorageKey()));
            boolean bankAccountInGroupName = bankAccounts.stream()
                    .filter(account -> !blank(account.getBankDocumentStorageKey()))
                    .anyMatch(account -> sameName(account.getAccountName(), tenant.getName()));
            if (!bankConfirmationDocumentPresent) missing.add("Confirmed bank confirmation document");
            if (bankConfirmationDocumentPresent && !bankAccountInGroupName) {
                missing.add("Bank account in SACCO name");
            }
            long total = counts == null ? 0 : counts.getTotalMembers();
            long verified = counts == null ? 0 : counts.getVerifiedMembers();
            long pending = counts == null ? 0 : counts.getPendingMembers();
            long rejected = counts == null ? 0 : counts.getRejectedMembers();
            long expired = counts == null ? 0 : counts.getExpiredMembers();
            long evidenceComplete = counts == null ? 0 : counts.getEvidenceCompleteMembers();
            if (evidenceComplete < total) missing.add("Member identity or contact evidence");
            String status = !missing.isEmpty() || rejected > 0 || expired > 0
                    ? "attention_required"
                    : total == 0 || pending > 0 || verified < total
                    ? "pending_review"
                    : "verified";
            return new SaccoKycSummary(
                    tenant.getId(), tenant.getAbbreviation(), tenant.getName(), tenant.getStatus(),
                    tenant.getRegistrationNo(), tenant.getDistrict(), tenant.getCountry(), status,
                    (int) assignedOffices.stream().filter(REQUIRED_OFFICES::contains).count(), REQUIRED_OFFICES.size(),
                    (int) leadersWithContact.stream().filter(REQUIRED_OFFICES::contains).count(),
                    registrationCertificatePresent, bylawsPresent, bankAccountPresent,
                    bankConfirmationDocumentPresent, bankAccountInGroupName,
                    total, verified, pending, rejected, expired, List.copyOf(missing));
        }

        private static boolean blank(String value) {
            return value == null || value.isBlank();
        }

        private static boolean sameName(String accountName, String saccoName) {
            return normalize(accountName).equals(normalize(saccoName));
        }

        private static String normalize(String value) {
            return value == null ? "" : value.toLowerCase().replaceAll("[^a-z0-9]", "");
        }
    }

    record MemberKycItem(
            String memberId,
            String membershipNo,
            String fullName,
            String memberType,
            String memberStatus,
            String kycStatus,
            boolean namePresent,
            boolean identityDocumentPresent,
            boolean phonePresent,
            boolean emailPresent,
            boolean contactPresent,
            List<String> missingEvidence,
            Instant reviewedAt,
            LocalDate reviewDueAt,
            LocalDate joiningDate) {

        static MemberKycItem from(Member member) {
            boolean namePresent = !blank(member.getFullName());
            boolean identityDocumentPresent = member.hasIdentityEvidence();
            boolean phonePresent = !blank(member.getPhone());
            boolean emailPresent = !blank(member.getEmail());
            boolean contactPresent = phonePresent || emailPresent;
            List<String> missing = new java.util.ArrayList<>();
            if (!namePresent) missing.add("Name");
            if (!identityDocumentPresent) missing.add("National ID or passport");
            if (!contactPresent) missing.add("Telephone or email");
            return new MemberKycItem(
                    member.getId(), member.getMembershipNo(), member.getFullName(), member.getMemberType(),
                    member.getStatus(), member.getKycStatus(), namePresent, identityDocumentPresent,
                    phonePresent, emailPresent, contactPresent, List.copyOf(missing), member.getKycReviewedAt(),
                    member.getKycReviewDueAt(), member.getJoiningDate());
        }

        private static boolean blank(String value) {
            return value == null || value.isBlank();
        }
    }

    private static boolean hasContact(Member member) {
        return member != null && (!blank(member.getPhone()) || !blank(member.getEmail()));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
