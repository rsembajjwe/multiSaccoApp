package com.methaltech.sacco.member;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanGuaranteeRegisterService;
import com.methaltech.sacco.loan.LoanGuaranteeRegisterService.GuaranteeSummary;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.finance.FinancialTransaction;
import com.methaltech.sacco.finance.FinancialTransactionRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationProviderException;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import com.methaltech.sacco.finance.FinancialProductSourceService;
import com.methaltech.sacco.finance.PrepaidSharePostingJob;
import com.methaltech.sacco.finance.SharePurchaseService;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/members")
class MemberController {

    private static final long MAX_MEMBER_DOCUMENT_BYTES = 1_048_576L;
    private static final Set<String> ALLOWED_DOCUMENT_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp",
            "application/pdf");

    private static final List<String> MEMBER_IMPORT_HEADERS = List.of(
            "membershipNo",
            "branchId",
            "fullName",
            "memberType",
            "phone",
            "email",
            "nationalId",
            "kycStatus",
            "joiningDate",
            "password");
    private static final List<String> MEMBER_METADATA_IMPORT_HEADERS = List.of(
            "recordType",
            "membershipNo",
            "fullName",
            "relationship",
            "phone",
            "address",
            "primaryContact",
            "allocationPercent",
            "documentType",
            "storageKey",
            "verificationStatus",
            "kycStatus");
    private static final Set<String> ALLOWED_METADATA_RECORD_TYPES = Set.of(
            "next_of_kin",
            "beneficiary",
            "document",
            "kyc_status");
    private static final Set<String> ALLOWED_MEMBER_TYPES = Set.of("individual", "group", "institutional", "corporate");
    private static final Set<String> ALLOWED_MEMBER_GENDERS = Set.of("male", "female", "other", "prefer_not_to_say");
    private static final Set<String> ALLOWED_KYC_STATUSES = Set.of(
            "not_verified",
            "pending_verification",
            "verified",
            "rejected",
            "expired");
    private static final Set<String> ALLOWED_KYC_REVIEW_DECISIONS = Set.of(
            "pending_verification",
            "verified",
            "rejected",
            "expired");
    private static final Set<String> ALLOWED_MEMBER_STATUSES = Set.of(
            "applicant",
            "pending_approval",
            "active",
            "inactive",
            "dormant",
            "suspended",
            "exited");
    private static final Set<String> ALLOWED_DOCUMENT_TYPES = Set.of(
            "national_id",
            "passport",
            "photo",
            "signature",
            "signed_registration_form",
            "loan_application_form",
            "bylaws",
            "registration_certificate",
            "other");
    private static final Set<String> ALLOWED_DOCUMENT_RETENTION_STATUSES = Set.of(
            "active",
            "review_due",
            "retained",
            "disposal_pending",
            "disposed");

    // Loan statuses treated as outstanding for a member loan balance (mirrors the app).
    private static final Set<String> OPEN_LOAN_STATUSES = Set.of("active", "overdue");

    private final MemberRepository memberRepository;
    private final MemberRegistrationAuthorizationService memberRegistrationAuthorization;
    private final MemberDocumentRepository memberDocumentRepository;
    private final MemberNextOfKinRepository memberNextOfKinRepository;
    private final GroupOfficialRepository groupOfficialRepository;
    private final MemberBeneficiaryRepository memberBeneficiaryRepository;
    private final MemberPrivacyRequestRepository privacyRequestRepository;
    private final MemberFundBalanceRepository memberFundBalanceRepository;
    private final FinancialTransactionRepository financialTransactionRepository;
    private final LoanRepository loanRepository;
    private final LoanGuaranteeRegisterService loanGuaranteeRegisterService;
    private final BranchLookup branchLookup;
    private final TenantService tenantService;
    private final AuthService authService;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final PasswordHasher passwordHasher;
    private final DocumentStorageService documentStorageService;
    private final MemberSubscriptionService memberSubscriptionService;
    private final SaccoSettingsService saccoSettingsService;
    private final FinancialProductSourceService financialProductSourceService;
    private final SharePurchaseService sharePurchases;
    private final PrepaidSharePostingJob prepaidSharePosting;

    MemberController(
            MemberRepository memberRepository,
            MemberRegistrationAuthorizationService memberRegistrationAuthorization,
            MemberDocumentRepository memberDocumentRepository,
            MemberNextOfKinRepository memberNextOfKinRepository,
            GroupOfficialRepository groupOfficialRepository,
            MemberBeneficiaryRepository memberBeneficiaryRepository,
            MemberPrivacyRequestRepository privacyRequestRepository,
            MemberFundBalanceRepository memberFundBalanceRepository,
            FinancialTransactionRepository financialTransactionRepository,
            LoanRepository loanRepository,
            LoanGuaranteeRegisterService loanGuaranteeRegisterService,
            BranchLookup branchLookup,
            TenantService tenantService,
            AuthService authService,
            AuditService auditService,
            NotificationService notificationService,
            PasswordHasher passwordHasher,
            DocumentStorageService documentStorageService,
            MemberSubscriptionService memberSubscriptionService,
            SaccoSettingsService saccoSettingsService,
            FinancialProductSourceService financialProductSourceService,
            SharePurchaseService sharePurchases,
            PrepaidSharePostingJob prepaidSharePosting) {
        this.memberRepository = memberRepository;
        this.memberRegistrationAuthorization = memberRegistrationAuthorization;
        this.memberDocumentRepository = memberDocumentRepository;
        this.memberNextOfKinRepository = memberNextOfKinRepository;
        this.groupOfficialRepository = groupOfficialRepository;
        this.memberBeneficiaryRepository = memberBeneficiaryRepository;
        this.privacyRequestRepository = privacyRequestRepository;
        this.memberFundBalanceRepository = memberFundBalanceRepository;
        this.financialTransactionRepository = financialTransactionRepository;
        this.loanRepository = loanRepository;
        this.loanGuaranteeRegisterService = loanGuaranteeRegisterService;
        this.branchLookup = branchLookup;
        this.tenantService = tenantService;
        this.authService = authService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.passwordHasher = passwordHasher;
        this.documentStorageService = documentStorageService;
        this.memberSubscriptionService = memberSubscriptionService;
        this.saccoSettingsService = saccoSettingsService;
        this.financialProductSourceService = financialProductSourceService;
        this.sharePurchases = sharePurchases;
        this.prepaidSharePosting = prepaidSharePosting;
    }

    @GetMapping
    ResponseEntity<?> listMembers(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "sort", required = false) String sortBy,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        String searchTerm = searchTerm(search);
        List<String> branchScope = branchScope(currentSession, tenantId);
        boolean showFinancials = authService.isPlatform(currentSession.user())
                || authService.hasPermission(currentSession.user(), "finance-source:view");

        if (PageParams.requested(page, size)) {
            Sort sort = sortBy(platformAll, sortBy, direction, Map.of(
                    "membershipNo", "membershipNo",
                    "fullName", "fullName",
                    "phone", "phone",
                    "email", "email",
                    "kycStatus", "kycStatus",
                    "status", "status",
                    "joiningDate", "joiningDate",
                    "tenantId", "tenantId"), "membershipNo");
            Pageable pageable = PageParams.toPageable(page, size, sort);
            Page<Member> result = platformAll
                    ? (searchTerm == null ? memberRepository.findAll(pageable) : memberRepository.searchAll(searchTerm, pageable))
                    : (!branchScope.isEmpty()
                            ? (searchTerm == null
                                    ? memberRepository.findByTenantIdAndBranchIdIn(tenantId, branchScope, pageable)
                                    : memberRepository.searchByTenantIdAndBranchIds(tenantId, branchScope, searchTerm, pageable))
                            : (searchTerm == null
                                    ? memberRepository.findByTenantId(tenantId, pageable)
                                    : memberRepository.searchByTenantId(tenantId, searchTerm, pageable)));
            return ResponseEntity.ok(PagedResponse.of(
                    toSummaries(result.getContent(), showFinancials, branchScope),
                    result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
        }

        List<Member> members = platformAll
                ? memberRepository.findAllByOrderByTenantIdAscMembershipNoAsc()
                : (!branchScope.isEmpty()
                        ? memberRepository.findByTenantIdAndBranchIdInOrderByMembershipNoAsc(tenantId, branchScope)
                        : memberRepository.findByTenantIdOrderByMembershipNoAsc(tenantId));
        if (searchTerm != null) {
            String needle = searchTerm.toLowerCase(Locale.ROOT);
            members = members.stream()
                    .filter(member -> searchable(member.getMembershipNo(), member.getFullName(), member.getPhone(), member.getEmail(), member.getKycStatus(), member.getStatus()).contains(needle))
                    .toList();
        }

        return ResponseEntity.ok(ApiResponse.of(toSummaries(members, showFinancials, branchScope)));
    }

    /**
     * Lightweight member id -> name lookup for the whole tenant. Any authenticated staff member can
     * read it (no PII or balances are exposed). Used by list screens to label rows by member without
     * downloading full member records.
     */
    @GetMapping("/names")
    ResponseEntity<?> memberNames(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "activeOnly", required = false, defaultValue = "false") boolean activeOnly) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        List<String> scopedBranches = branchScope(currentSession, tenantId);
        List<MemberNameView> memberNames = !scopedBranches.isEmpty()
                ? memberRepository.findNamesByTenantAndBranches(tenantId, scopedBranches, activeOnly)
                : activeOnly
                ? memberRepository.findActiveNamesByTenantId(tenantId)
                : memberRepository.findNamesByTenantId(tenantId);
        List<MemberNameResponse> names = memberNames.stream()
                .map(view -> new MemberNameResponse(view.getId(), view.getFullName()))
                .toList();
        return ResponseEntity.ok(ApiResponse.of(names));
    }

    record MemberNameResponse(String id, String name) {
    }

    /**
     * Count of members who would receive an all-members SMS broadcast (those
     * with a phone number), so the SMS composer can estimate cost without
     * loading every member.
     */
    @GetMapping("/sms-recipient-count")
    ResponseEntity<?> smsRecipientCount(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        long count = memberRepository.countSmsRecipientsByTenantId(tenantId);
        return ResponseEntity.ok(ApiResponse.of(new SmsRecipientCountResponse(count)));
    }

    record SmsRecipientCountResponse(long count) {
    }

    // Member summaries add outstanding loan balances and guarantee exposure using batched queries.
    // Financial figures are withheld unless the viewer holds finance-source:view.
    private List<MemberResponse> toSummaries(
            List<Member> members,
            boolean financialsVisible,
            List<String> visibleBranchIds) {
        if (members.isEmpty()) return List.of();
        if (!financialsVisible) {
            return members.stream().map(MemberResponse::fromSummary).toList();
        }
        Map<String, BigDecimal> loanBalances = new HashMap<>();
        Map<String, String> loanStatuses = new HashMap<>();
        List<String> memberIds = members.stream().map(Member::getId).toList();
        for (Loan loan : loanRepository.findByMemberIdInAndStatusIn(memberIds, OPEN_LOAN_STATUSES)) {
            BigDecimal balance = loan.getBalance();
            if (balance != null) {
                loanBalances.merge(loan.getMemberId(), balance, BigDecimal::add);
            }
            loanStatuses.merge(
                    loan.getMemberId(),
                    loan.getStatus(),
                    (current, candidate) -> "overdue".equals(candidate) ? candidate : current);
        }
        Map<String, GuaranteeSummary> guaranteeSummaries =
                loanGuaranteeRegisterService.summarize(members, visibleBranchIds);
        return members.stream()
                .map(member -> MemberResponse.fromSummary(
                        member,
                        loanBalances.getOrDefault(member.getId(), BigDecimal.ZERO),
                        loanStatuses.getOrDefault(member.getId(), "none"),
                        true,
                        guaranteeSummaries.getOrDefault(member.getId(), GuaranteeSummary.empty())))
                .toList();
    }

    private MemberResponse withLoanSummary(Member member) {
        BigDecimal balance = BigDecimal.ZERO;
        String status = "none";
        for (Loan loan : loanRepository.findByMemberIdInAndStatusIn(List.of(member.getId()), OPEN_LOAN_STATUSES)) {
            if (loan.getBalance() != null) {
                balance = balance.add(loan.getBalance());
            }
            if ("overdue".equals(loan.getStatus()) || "none".equals(status)) {
                status = loan.getStatus();
            }
        }
        return MemberResponse.from(member, balance, status);
    }

    @GetMapping("/fund-balances")
    ResponseEntity<?> listMemberFundBalances(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        List<String> branchScope = branchScope(currentSession, tenantId);
        var balanceStream = memberFundBalanceRepository.findByTenantIdOrderByMemberIdAscFundCodeAsc(tenantId).stream();
        if (!branchScope.isEmpty()) {
            // Branch-scoped viewers only see their branches' members; full-tenant
            // viewers see everything, so no member load is needed there.
            Set<String> visibleMemberIds = memberRepository
                    .findByTenantIdAndBranchIdInOrderByMembershipNoAsc(tenantId, branchScope)
                    .stream().map(Member::getId).collect(Collectors.toSet());
            balanceStream = balanceStream.filter(balance -> visibleMemberIds.contains(balance.getMemberId()));
        }
        List<MemberFundBalanceExportResponse> balances = balanceStream
                .map(MemberFundBalanceExportResponse::from)
                .toList();
        return ResponseEntity.ok(ApiResponse.of(balances));
    }

    @GetMapping("/import-template")
    ResponseEntity<?> memberImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        String defaultBranchId = branchLookup.defaultBranchId(tenantId).orElse("");
        String nextMembershipNo = membershipNo(tenantId, null);
        List<MemberImportSampleRow> sampleRows = List.of(new MemberImportSampleRow(
                nextMembershipNo,
                defaultBranchId,
                "Sample Member",
                "individual",
                "+256700000000",
                "sample.member@example.local",
                "CM0000000SAMP",
                "pending_verification",
                LocalDate.now(),
                "+256700000000"));

        return ResponseEntity.ok(ApiResponse.of(new MemberImportTemplateResponse(
                tenantId,
                "member-import-template-" + tenantId + ".csv",
                "text/csv",
                MEMBER_IMPORT_HEADERS,
                sampleRows,
                csvTemplate(sampleRows))));
    }

    @PostMapping("/import")
    ResponseEntity<?> importMembers(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody MemberImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!memberRegistrationAuthorization.canRegisterMembers(currentSession.user())) {
            return memberRegistrationSecretaryRequired();
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        List<MemberImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<MemberImportError> errors = validateImportRows(tenantId, rows);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            for (int i = 0; i < rows.size(); i++) {
                String rowBranchId = rows.get(i).branchId() == null ? "" : rows.get(i).branchId().trim();
                if (!rowBranchId.isBlank() && !branchScope.contains(rowBranchId)) {
                    errors.add(new MemberImportError(i + 1, "branchId", "BRANCH_ACCESS_DENIED", "Branch is outside the user's assigned scope."));
                }
            }
        }
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new MemberImportResult(
                    tenantId,
                    dryRun,
                    false,
                    rows.size(),
                    0,
                    rows.size(),
                    errors,
                    List.of())));
        }

        if (dryRun) {
            return ResponseEntity.ok(ApiResponse.of(new MemberImportResult(
                    tenantId,
                    true,
                    true,
                    rows.size(),
                    0,
                    0,
                    List.of(),
                    List.of())));
        }

        List<Member> createdMembers = new ArrayList<>();
        for (MemberImportRow row : rows) {
            PasswordHasher.PasswordHash password = passwordHasher.hash(memberPassword(row.password(), row.phone()));
            Member member = new Member(
                    "member_" + UUID.randomUUID(),
                    tenantId,
                    row.branchId().trim(),
                    row.membershipNo().trim().toUpperCase(Locale.ROOT),
                    row.fullName().trim(),
                    normalizedOrDefault(row.memberType(), "individual"),
                    row.phone().trim(),
                    blankToDefault(row.email()),
                    "",
                    blankToDefault(row.nationalId()),
                    password.hash(),
                    password.salt(),
                    "pending_approval",
                    "pending_verification",
                    importJoiningDate(row.joiningDate()));
            member.recordCreatedBy(currentSession.user().getId());
            createdMembers.add(memberRepository.save(member));
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported " + createdMembers.size() + " members",
                "member_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new MemberImportResult(
                tenantId,
                false,
                true,
                rows.size(),
                createdMembers.size(),
                0,
                List.of(),
                createdMembers.stream().map(MemberResponse::from).toList())));
    }

    @GetMapping("/metadata-import-template")
    ResponseEntity<?> memberMetadataImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Member sampleMember = memberRepository.findFirstByTenantIdOrderByMembershipNoAsc(tenantId).orElse(null);
        String membershipNo = sampleMember == null ? "" : sampleMember.getMembershipNo();
        List<MemberMetadataImportRow> sampleRows = List.of(
                new MemberMetadataImportRow("kyc_status", membershipNo, "", "", "", "", "", "", "", "", "", "pending_verification"),
                new MemberMetadataImportRow("document", membershipNo, "", "", "", "", "", "", "national_id", "kyc/" + membershipNo + "/national-id.pdf", "pending_verification", ""),
                new MemberMetadataImportRow("next_of_kin", membershipNo, "Sample Next Of Kin", "spouse", "+256700111222", "Kampala", "true", "", "", "", "", ""),
                new MemberMetadataImportRow("beneficiary", membershipNo, "Sample Beneficiary", "daughter", "+256700333444", "", "", "50", "", "", "", ""));

        return ResponseEntity.ok(ApiResponse.of(new MemberMetadataImportTemplateResponse(
                tenantId,
                "member-metadata-import-template-" + tenantId + ".csv",
                "text/csv",
                MEMBER_METADATA_IMPORT_HEADERS,
                sampleRows,
                metadataCsvTemplate(sampleRows))));
    }

    @PostMapping("/metadata-import")
    @Transactional
    ResponseEntity<?> importMemberMetadata(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody MemberMetadataImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:create")) {
            return authService.permissionRequired("members:create");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        List<MemberMetadataImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<MemberMetadataImportError> errors = validateMetadataImportRows(tenantId, rows);
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new MemberMetadataImportResult(
                    tenantId,
                    dryRun,
                    false,
                    rows.size(),
                    0,
                    rows.size(),
                    errors,
                    List.of())));
        }

        if (dryRun) {
            return ResponseEntity.ok(ApiResponse.of(new MemberMetadataImportResult(
                    tenantId,
                    true,
                    true,
                    rows.size(),
                    0,
                    0,
                    List.of(),
                    List.of())));
        }

        List<MemberMetadataCreatedRecord> createdRecords = new ArrayList<>();
        for (MemberMetadataImportRow row : rows) {
            Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElseThrow();
            String recordType = normalizedOrDefault(row.recordType(), "");
            if ("kyc_status".equals(recordType)) {
                member.updateKycStatus("pending_verification");
                Member saved = memberRepository.save(member);
                createdRecords.add(new MemberMetadataCreatedRecord("kyc_status", saved.getId(), saved.getMembershipNo(), saved.getKycStatus()));
            } else if ("document".equals(recordType)) {
                MemberDocument document = memberDocumentRepository.save(new MemberDocument(
                        "member_document_" + UUID.randomUUID(),
                        tenantId,
                        member.getId(),
                        normalizedOrDefault(row.documentType(), "other"),
                        row.storageKey().trim(),
                        "pending_verification",
                        currentSession.user().getId()));
                createdRecords.add(new MemberMetadataCreatedRecord("document", document.getId(), member.getMembershipNo(), document.getVerificationStatus()));
            } else if ("next_of_kin".equals(recordType)) {
                MemberNextOfKin nextOfKin = memberNextOfKinRepository.save(new MemberNextOfKin(
                        "kin_" + UUID.randomUUID(),
                        tenantId,
                        member.getId(),
                        row.fullName().trim(),
                        row.relationship().trim().toLowerCase(Locale.ROOT),
                        row.phone().trim(),
                        blankToDefault(row.address()),
                        parseBoolean(row.primaryContact()),
                        currentSession.user().getId()));
                createdRecords.add(new MemberMetadataCreatedRecord("next_of_kin", nextOfKin.getId(), member.getMembershipNo(), nextOfKin.getRelationship()));
            } else if ("beneficiary".equals(recordType)) {
                MemberBeneficiary beneficiary = memberBeneficiaryRepository.save(new MemberBeneficiary(
                        "beneficiary_" + UUID.randomUUID(),
                        tenantId,
                        member.getId(),
                        row.fullName().trim(),
                        row.relationship().trim().toLowerCase(Locale.ROOT),
                        blankToDefault(row.phone()),
                        amount(row.allocationPercent()),
                        currentSession.user().getId()));
                createdRecords.add(new MemberMetadataCreatedRecord("beneficiary", beneficiary.getId(), member.getMembershipNo(), beneficiary.getAllocationPercent().toPlainString()));
            }
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported " + createdRecords.size() + " member metadata records",
                "member_metadata_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new MemberMetadataImportResult(
                tenantId,
                false,
                true,
                rows.size(),
                createdRecords.size(),
                0,
                List.of(),
                createdRecords)));
    }

    @PostMapping
    ResponseEntity<?> createMember(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateMemberRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!memberRegistrationAuthorization.canRegisterMembers(currentSession.user())) {
            return memberRegistrationSecretaryRequired();
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        if (!branchLookup.existsInTenant(body.branchId(), tenantId)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_BRANCH", "Branch does not exist for this tenant."));
        }
        if (!canAccessBranch(currentSession, tenantId, body.branchId().trim())) {
            return branchAccessDenied();
        }

        String memberType = normalizedOrDefault(body.memberType(), "individual");
        if (!ALLOWED_MEMBER_TYPES.contains(memberType)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER_TYPE", "Unsupported member type."));
        }
        String gender = normalizedOrDefault(body.gender(), "");
        if (!gender.isEmpty() && !ALLOWED_MEMBER_GENDERS.contains(gender)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER_GENDER", "Gender must be male, female, other, or prefer not to say."));
        }

        String nationalId = blankToDefault(body.nationalId());
        if (!isValidIdentityNumber(nationalId)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_NATIONAL_ID", "National ID must be 6 to 40 letters, numbers, or hyphens."));
        }

        String membershipNo = membershipNo(tenantId, body.membershipNo());
        if (memberRepository.existsByTenantIdAndMembershipNoIgnoreCase(tenantId, membershipNo)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_EXISTS", "A member with that membership number already exists."));
        }

        PasswordHasher.PasswordHash password = passwordHasher.hash(memberPassword(body.password(), body.phone()));
        Member member = new Member(
                "member_" + UUID.randomUUID(),
                tenantId,
                body.branchId().trim(),
                membershipNo,
                body.fullName().trim(),
                memberType,
                body.phone().trim(),
                blankToDefault(body.email()),
                blankToDefault(body.address()),
                nationalId,
                password.hash(),
                password.salt(),
                "pending_approval",
                "pending_verification",
                body.joiningDate() == null ? LocalDate.now() : body.joiningDate());
        member.updateGender(gender.isEmpty() ? null : gender);
        member.recordCreatedBy(currentSession.user().getId());
        member = memberRepository.save(member);
        memberSubscriptionService.ensureMandatorySubscription(member);

        auditService.record(
                tenantId,
                currentSession.user(),
                "Registered member " + member.getMembershipNo(),
                "member",
                member.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberResponse.from(member)));
    }

    @GetMapping("/{memberId}")
    ResponseEntity<?> getMember(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(withLoanSummary(member)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}")
    ResponseEntity<?> updateMember(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody UpdateMemberRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                && !authService.hasPermission(currentSession.user(), "members:create")
                && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:create");
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);

                    String branchId = body.branchId().trim();
                    if (!branchLookup.existsInTenant(branchId, member.getTenantId())) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_BRANCH", "Branch does not exist for this SACCO."));
                    }
                    if (!canAccessBranch(currentSession, member.getTenantId(), branchId)) {
                        return branchAccessDenied();
                    }

                    String memberType = normalizedOrDefault(body.memberType(), "individual");
                    if (!ALLOWED_MEMBER_TYPES.contains(memberType)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_MEMBER_TYPE", "Unsupported member type."));
                    }
                    String gender = normalizedOrDefault(body.gender(), "");
                    if (!gender.isEmpty() && !ALLOWED_MEMBER_GENDERS.contains(gender)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_MEMBER_GENDER", "Gender must be male, female, other, or prefer not to say."));
                    }

                    String status = normalizedOrDefault(body.status(), member.getStatus());
                    if (!ALLOWED_MEMBER_STATUSES.contains(status)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_MEMBER_STATUS", "Unsupported member status."));
                    }
                    if (!status.equals(member.getStatus())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(
                                        409,
                                        "MEMBER_STATUS_CONFIRMATION_REQUIRED",
                                        "Change membership status with the separate status action so it is explicitly confirmed and audited."));
                    }
                    if (!"active".equals(status) && hasActiveLinkedStaff(member)) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(
                                        409,
                                        "ACTIVE_STAFF_MEMBERSHIP_REQUIRED",
                                        "Suspend the staff account before suspending or deactivating its linked membership."));
                    }

                    String kycStatus = normalizedOrDefault(body.kycStatus(), member.getKycStatus());
                    if (!ALLOWED_KYC_STATUSES.contains(kycStatus)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_KYC_STATUS", "Unsupported KYC status."));
                    }
                    if (!kycStatus.equals(member.getKycStatus())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(
                                        409,
                                        "KYC_REVIEW_REQUIRED",
                                        "Change KYC status with the separate KYC review action so evidence and approval are checked."));
                    }

                    var phone = com.methaltech.sacco.security.PhoneNumberNormalizer.normalizeUgandan(body.phone());
                    var phoneVariants = com.methaltech.sacco.security.PhoneNumberNormalizer.loginVariants(phone);
                    if (memberRepository.existsByTenantIdAndIdNotAndPhoneIn(
                            member.getTenantId(), member.getId(), phoneVariants)) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "MEMBER_PHONE_EXISTS", "Another member already uses that phone number."));
                    }

                    String email = blankToDefault(body.email());
                    if (!email.isBlank() && memberRepository.existsByTenantIdAndIdNotAndEmailIgnoreCase(
                            member.getTenantId(), member.getId(), email)) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "MEMBER_EMAIL_EXISTS", "Another member already uses that email address."));
                    }

                    String nationalId = blankToDefault(body.nationalId());
                    if (!isValidIdentityNumber(nationalId)) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_NATIONAL_ID", "National ID must be 6 to 40 letters, numbers, or hyphens."));
                    }
                    boolean identityChanged = !member.getFullName().equals(body.fullName().trim())
                            || !member.getNationalId().equals(nationalId);
                    LocalDate joiningDate = body.joiningDate() == null ? member.getJoiningDate() : body.joiningDate();
                    member.updateProfile(
                            branchId,
                            body.fullName().trim(),
                            memberType,
                            gender.isEmpty() ? null : gender,
                            phone,
                            email,
                            blankToDefault(body.address()),
                            nationalId,
                            status,
                            joiningDate);
                    if (identityChanged && "verified".equals(member.getKycStatus())) {
                        member.resetKycForIdentityChange("Identity details changed after verification; KYC evidence must be reviewed again.");
                    }
                    Member saved = memberRepository.save(member);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            identityChanged
                                    ? "Updated identity details and reset KYC review for member " + saved.getMembershipNo()
                                    : "Updated member " + saved.getMembershipNo() + " profile",
                            "member",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(MemberResponse.from(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}/staff-link")
    ResponseEntity<?> linkMemberToStaffUser(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestBody StaffLinkRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }

        Member member = memberRepository.findById(memberId).orElse(null);
        if (member == null || !canAccessMember(currentSession, member)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found."));
        }

        String userId = body == null || body.userId() == null ? "" : body.userId().trim();
        if (userId.isBlank()) {
            member.unlinkStaffUser();
            Member saved = memberRepository.save(member);
            auditService.record(saved.getTenantId(), currentSession.user(),
                    "Unlinked staff user from member " + saved.getMembershipNo(),
                    "member", saved.getId(), request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(MemberResponse.from(saved)));
        }

        var staffUser = authService.findUser(userId).orElse(null);
        if (staffUser == null || !staffUser.getTenantId().equals(member.getTenantId())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_STAFF_USER", "Staff user does not exist in this SACCO."));
        }
        boolean linkedElsewhere = memberRepository.findFirstByLinkedUserId(userId)
                .map(existing -> !existing.getId().equals(member.getId()))
                .orElse(false);
        if (linkedElsewhere) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "STAFF_ALREADY_LINKED", "That staff user is already linked to another member."));
        }
        if ("active".equals(staffUser.getStatus()) && !"active".equals(member.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "ACTIVE_MEMBERSHIP_REQUIRED",
                            "Activate the membership explicitly before linking an active staff account."));
        }

        member.linkStaffUser(userId);
        Member saved = memberRepository.save(member);
        auditService.record(saved.getTenantId(), currentSession.user(),
                "Linked staff user " + userId + " to member " + saved.getMembershipNo(),
                "member", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(MemberResponse.from(saved)));
    }

    record StaffLinkRequest(String userId) {
    }

    /** Minimal staff directory for the member↔staff link picker, available to anyone who can
     *  manage members (so the picker works even without the broader users:view permission). */
    @GetMapping("/staff-directory")
    ResponseEntity<?> staffDirectory(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }
        List<StaffDirectoryEntry> staff = authService.tenantStaff(currentSession.user().getTenantId()).stream()
                .filter(user -> "active".equals(user.getStatus()))
                .map(user -> new StaffDirectoryEntry(user.getId(), user.getTenantId(), user.getFullName(), user.getEmail()))
                .toList();
        return ResponseEntity.ok(ApiResponse.of(staff));
    }

    record StaffDirectoryEntry(String id, String tenantId, String fullName, String email) {
    }

    @PostMapping("/{memberId}/activation-credentials")
    ResponseEntity<?> sendActivationCredentials(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody SendActivationCredentialsRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }

        String channel = normalizeCredentialChannel(body.channel());
        Member member = memberRepository.findById(memberId).orElse(null);
        if (member == null || !canAccessMember(currentSession, member)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found."));
        }
        if ("sms".equals(channel) && (member.getPhone() == null || member.getPhone().isBlank())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MEMBER_PHONE_REQUIRED", "Member phone is required before sending SMS credentials."));
        }
        if ("email".equals(channel) && (member.getEmail() == null || member.getEmail().isBlank())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MEMBER_EMAIL_REQUIRED", "Member email is required before sending email credentials."));
        }

        String password = member.getPhone().trim();
        PasswordHasher.PasswordHash hash = passwordHasher.hash(password);
        member.changePassword(hash.hash(), hash.salt());
        member.updateStatus("active");
        Member saved = memberRepository.save(member);
        String saccoCode = tenantService.findById(saved.getTenantId())
                .map(tenant -> tenant.abbreviation())
                .orElse(saved.getTenantId());
        try {
            notificationService.sendMemberActivationCredentials(saved, saccoCode, password, channel);
        } catch (NotificationProviderException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "CREDENTIAL_DELIVERY_UNAVAILABLE", exception.getMessage()));
        }
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                "Activated member " + saved.getMembershipNo() + " and sent credentials by " + channel,
                "member_activation_credentials",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(new ActivationCredentialsResponse(saved.getId(), saved.getMembershipNo(), saved.getStatus(), channel, true)));
    }

    record SendActivationCredentialsRequest(@NotBlank String channel) {
    }

    record ActivationCredentialsResponse(String memberId, String membershipNo, String status, String channel, boolean sent) {
    }

    @GetMapping("/{memberId}/fund-balances")
    ResponseEntity<?> getMemberFundBalances(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "transactions:view")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "PERMISSION_DENIED", "Member financial audit access is required."));
        }
        return memberRepository.findById(memberId).<ResponseEntity<?>>map(member -> {
            if (!canAccessMember(session, member)) return memberAccessDenied(session, member);
            var products = financialProductSourceService.fundProducts(member.getTenantId());
            var balances = memberFundBalanceRepository.findByMemberIdOrderByFundCodeAsc(memberId).stream()
                    .filter(balance -> member.getTenantId().equals(balance.getTenantId()))
                    .map(balance -> {
                        String code = balance.getFundCode();
                        var product = products.get(code);
                        return new AuditFundBalance(code, fundSource(code, product),
                                product == null ? code : product.name(), balance.getBalance());
                    }).toList();
            return ResponseEntity.ok(ApiResponse.of(balances));
        }).orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    record AuditFundBalance(String fundCode, String fundSource, String fundName, BigDecimal balance) {}

    @GetMapping("/{memberId}/share-register")
    ResponseEntity<?> getMemberShareRegister(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestParam(required = false) String month) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (authService.isPlatform(session.user()) || !authService.hasPermission(session.user(), "transactions:view")) {
            return authService.permissionRequired("transactions:view");
        }
        return memberRepository.findByIdAndTenantId(memberId, session.user().getTenantId())
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(session, member)) return memberAccessDenied(session, member);
                    prepaidSharePosting.catchUpMember(member.getTenantId(), member.getId());
                    return ResponseEntity.ok(ApiResponse.of(sharePurchases.register(member, SharePurchaseService.registerPeriod(month))));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/statement")
    ResponseEntity<?> getMemberStatement(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestParam(name = "from", required = false) LocalDate from,
            @RequestParam(name = "to", required = false) LocalDate to) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        if (from != null && to != null && from.isAfter(to)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_STATEMENT_RANGE", "Statement start date cannot be after end date."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(statementFor(member, from, to)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping(value = "/{memberId}/statement/export.csv", produces = "text/csv")
    ResponseEntity<?> exportMemberStatementCsv(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestParam(name = "from", required = false) LocalDate from,
            @RequestParam(name = "to", required = false) LocalDate to) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        if (from != null && to != null && from.isAfter(to)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_STATEMENT_RANGE", "Statement start date cannot be after end date."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    MemberStatementResponse statement = statementFor(member, from, to);
                    return ResponseEntity.ok()
                            .contentType(MediaType.parseMediaType("text/csv"))
                            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + statementFilename(member) + "\"")
                            .body(statement.csv());
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/next-of-kin")
    ResponseEntity<?> listNextOfKin(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(memberNextOfKinRepository.findByMemberIdOrderByCreatedAtDesc(memberId).stream()
                            .map(MemberNextOfKinResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/group-officials")
    ResponseEntity<?> listGroupOfficials(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    if (!"group".equals(member.getMemberType())) {
                        return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                                400, "NOT_GROUP_MEMBER", "Group officials are only available for group members."));
                    }
                    return ResponseEntity.ok(ApiResponse.of(groupOfficialRepository
                            .findByTenantIdAndMemberIdOrderByRoleAsc(member.getTenantId(), member.getId())
                            .stream()
                            .map(GroupOfficialResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    record GroupOfficialResponse(String id, String role, String fullName, String phone, String email) {
        static GroupOfficialResponse from(GroupOfficial official) {
            return new GroupOfficialResponse(
                    official.getId(), official.getRole(), official.getFullName(),
                    official.getPhone(), official.getEmail());
        }
    }

    @PostMapping("/{memberId}/next-of-kin")
    ResponseEntity<?> createNextOfKin(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody CreateNextOfKinRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                && !authService.hasPermission(currentSession.user(), "members:create")
                && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:create");
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    MemberNextOfKin nextOfKin = memberNextOfKinRepository.save(new MemberNextOfKin(
                            "kin_" + UUID.randomUUID(),
                            member.getTenantId(),
                            member.getId(),
                            body.fullName().trim(),
                            body.relationship().trim().toLowerCase(),
                            body.phone().trim(),
                            blankToDefault(body.address()),
                            body.primaryContact() != null && body.primaryContact(),
                            currentSession.user().getId()));
                    auditService.record(
                            member.getTenantId(),
                            currentSession.user(),
                            "Added next of kin for member " + member.getMembershipNo(),
                            "member_next_of_kin",
                            nextOfKin.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberNextOfKinResponse.from(nextOfKin)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/beneficiaries")
    ResponseEntity<?> listBeneficiaries(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(memberBeneficiaryRepository.findByMemberIdOrderByCreatedAtDesc(memberId).stream()
                            .map(MemberBeneficiaryResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PostMapping("/{memberId}/beneficiaries")
    ResponseEntity<?> createBeneficiary(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody CreateBeneficiaryRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                && !authService.hasPermission(currentSession.user(), "members:create")
                && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:create");
        }

        BigDecimal allocationPercent = body.allocationPercent().stripTrailingZeros();
        if (allocationPercent.compareTo(BigDecimal.ZERO) <= 0 || allocationPercent.compareTo(new BigDecimal("100")) > 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ALLOCATION", "Beneficiary allocation must be greater than 0 and not exceed 100."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    BigDecimal allocated = memberBeneficiaryRepository.findByMemberIdOrderByCreatedAtDesc(memberId).stream()
                            .map(MemberBeneficiary::getAllocationPercent)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (allocated.add(allocationPercent).compareTo(new BigDecimal("100")) > 0) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "ALLOCATION_EXCEEDED", "Beneficiary allocations cannot exceed 100 percent."));
                    }
                    MemberBeneficiary beneficiary = memberBeneficiaryRepository.save(new MemberBeneficiary(
                            "beneficiary_" + UUID.randomUUID(),
                            member.getTenantId(),
                            member.getId(),
                            body.fullName().trim(),
                            body.relationship().trim().toLowerCase(),
                            blankToDefault(body.phone()),
                            allocationPercent,
                            currentSession.user().getId()));
                    auditService.record(
                            member.getTenantId(),
                            currentSession.user(),
                            "Added beneficiary for member " + member.getMembershipNo(),
                            "member_beneficiary",
                            beneficiary.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberBeneficiaryResponse.from(beneficiary)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/documents")
    ResponseEntity<?> listMemberDocuments(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(memberDocumentRepository
                            .findByTenantIdAndMemberIdOrderByCreatedAtDesc(member.getTenantId(), memberId).stream()
                            .map(MemberDocumentResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PostMapping("/{memberId}/documents")
    ResponseEntity<?> createMemberDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody CreateMemberDocumentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                && !authService.hasPermission(currentSession.user(), "members:create")
                && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:create");
        }

        String documentType = normalizedOrDefault(body.documentType(), "");
        if (!ALLOWED_DOCUMENT_TYPES.contains(documentType)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_TYPE", "Unsupported member document type."));
        }
        String verificationStatus = normalizedOrDefault(body.verificationStatus(), "pending_verification");
        if (!ALLOWED_KYC_STATUSES.contains(verificationStatus)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_STATUS", "Unsupported member document status."));
        }
        if (!"pending_verification".equals(verificationStatus)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_REVIEW_REQUIRED", "New document evidence must start pending and be reviewed by another authorised user."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    MemberDocument document = memberDocumentRepository.save(new MemberDocument(
                            "member_document_" + UUID.randomUUID(),
                            member.getTenantId(),
                            member.getId(),
                            documentType,
                            body.storageKey().trim(),
                            verificationStatus,
                            currentSession.user().getId()));
                    auditService.record(
                            member.getTenantId(),
                            currentSession.user(),
                            "Uploaded " + document.getDocumentType() + " for member " + member.getMembershipNo(),
                            "member_document",
                            document.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberDocumentResponse.from(document)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PostMapping(path = "/{memberId}/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> uploadMemberDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestParam String documentType,
            @RequestParam(defaultValue = "pending_verification") String verificationStatus,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                && !authService.hasPermission(currentSession.user(), "members:create")
                && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:create");
        }
        String normalizedDocumentType = normalizedOrDefault(documentType, "");
        if (!ALLOWED_DOCUMENT_TYPES.contains(normalizedDocumentType)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_TYPE", "Unsupported member document type."));
        }
        String normalizedStatus = normalizedOrDefault(verificationStatus, "pending_verification");
        if (!ALLOWED_KYC_STATUSES.contains(normalizedStatus)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_STATUS", "Unsupported member document status."));
        }
        if (!"pending_verification".equals(normalizedStatus)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_REVIEW_REQUIRED", "New document evidence must start pending and be reviewed by another authorised user."));
        }
        byte[] content;
        try {
            content = file == null ? new byte[0] : file.getBytes();
        } catch (IOException ex) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_UPLOAD_FAILED", "Could not read the uploaded document."));
        }
        ResponseEntity<?> validation = validateUploadedMemberDocument(file, content);
        if (validation != null) return validation;

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    try {
                        String storageKey = documentStorageService.store(
                                member.getTenantId(),
                                member.getId(),
                                normalizedDocumentType,
                                file.getOriginalFilename(),
                                file.getContentType(),
                                content);
                        MemberDocument document = memberDocumentRepository.save(new MemberDocument(
                                "member_document_" + UUID.randomUUID(),
                                member.getTenantId(),
                                member.getId(),
                                normalizedDocumentType,
                                storageKey,
                                normalizedStatus,
                                currentSession.user().getId()));
                        auditService.record(
                                member.getTenantId(),
                                currentSession.user(),
                                "Uploaded soft-copy " + document.getDocumentType() + " for member " + member.getMembershipNo(),
                                "member_document",
                                document.getId(),
                                request.getRemoteAddr());
                        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberDocumentResponse.from(document)));
                    } catch (DocumentStorageException ex) {
                        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .body(ApiErrorResponse.of(400, "DOCUMENT_UPLOAD_FAILED", ex.getMessage()));
                    }
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @GetMapping("/{memberId}/documents/{documentId}/content")
    ResponseEntity<?> downloadMemberDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @PathVariable String documentId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return memberDocumentRepository.findByIdAndTenantIdAndMemberId(documentId, member.getTenantId(), member.getId())
                            .<ResponseEntity<?>>map(document -> {
                                try {
                                    DocumentStorageObject stored = documentStorageService.read(document.getStorageKey());
                                    return ResponseEntity.ok()
                                            .contentType(MediaType.parseMediaType(stored.contentType()))
                                            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + stored.filename().replace("\"", "") + "\"")
                                            .body(stored.content());
                                } catch (DocumentStorageException ex) {
                                    return ResponseEntity.status(HttpStatus.NOT_FOUND)
                                            .body(ApiErrorResponse.of(404, "DOCUMENT_FILE_NOT_FOUND", ex.getMessage()));
                                }
                            })
                            .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                    .body(ApiErrorResponse.of(404, "DOCUMENT_NOT_FOUND", "Member document not found.")));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    private ResponseEntity<?> validateUploadedMemberDocument(MultipartFile file, byte[] content) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_FILE_REQUIRED", "Select a soft-copy file to upload."));
        }
        if (file.getSize() > MAX_MEMBER_DOCUMENT_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                    .body(ApiErrorResponse.of(413, "DOCUMENT_FILE_TOO_LARGE", "Member documents must be 1 MB or smaller."));
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_DOCUMENT_CONTENT_TYPES.contains(contentType)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_FILE_TYPE_NOT_ALLOWED", "Upload JPG, PNG, WEBP or PDF files only."));
        }
        if (!hasExpectedFileSignature(contentType, content)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DOCUMENT_FILE_SIGNATURE_INVALID", "The file content does not match its declared JPG, PNG, WEBP or PDF type."));
        }
        return null;
    }

    @PatchMapping("/{memberId}/documents/{documentId}/verification")
    ResponseEntity<?> reviewMemberDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @PathVariable String documentId,
            @Valid @RequestBody ReviewMemberDocumentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }
        String decision = normalizedOrDefault(body.status(), "");
        if (!ALLOWED_KYC_REVIEW_DECISIONS.contains(decision)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_STATUS", "Unsupported document verification decision."));
        }
        if (("rejected".equals(decision) || "expired".equals(decision)) && blankToDefault(body.reason()).isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "KYC_REASON_REQUIRED", "A reason is required when evidence is rejected or expired."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return memberDocumentRepository.findByIdAndTenantIdAndMemberId(documentId, member.getTenantId(), member.getId())
                            .<ResponseEntity<?>>map(document -> {
                                if (currentSession.user().getId().equals(document.getUploadedByUserId())) {
                                    return ResponseEntity.status(HttpStatus.CONFLICT)
                                            .body(ApiErrorResponse.of(409, "MAKER_CHECKER_REQUIRED", "The user who uploaded KYC evidence cannot verify it."));
                                }
                                if ("verified".equals(decision)) {
                                    if (!body.hasCompleteManualAttestation()) {
                                        return ResponseEntity.badRequest()
                                                .body(ApiErrorResponse.of(
                                                        400,
                                                        "KYC_MANUAL_ATTESTATION_REQUIRED",
                                                        "Confirm consent, presence, original document inspection, identity details and photo match before verification."));
                                    }
                                    if (!isManagedEvidence(member, document)) {
                                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                                .body(ApiErrorResponse.of(409, "KYC_MANAGED_DOCUMENT_REQUIRED", "Upload the document soft copy through the managed KYC upload before verification."));
                                    }
                                    try {
                                        documentStorageService.read(document.getStorageKey());
                                    } catch (DocumentStorageException ex) {
                                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                                .body(ApiErrorResponse.of(409, "KYC_DOCUMENT_FILE_MISSING", "The KYC document file is missing from managed storage."));
                                    }
                                }
                                document.recordVerification(
                                        decision,
                                        truncate(body.reason(), 500),
                                        currentSession.user().getId(),
                                        normalizedOrDefault(body.verificationMethod(), ""),
                                        normalizedOrDefault(body.presenceMethod(), ""),
                                        body.consentIsConfirmed(),
                                        body.originalDocumentWasSeen(),
                                        body.identityDetailsDoMatch(),
                                        body.photoDoesMatch());
                                MemberDocument saved = memberDocumentRepository.save(document);
                                if ("verified".equals(member.getKycStatus())
                                        && isIdentityEvidenceFor(member, saved)
                                        && !"verified".equals(saved.getVerificationStatus())) {
                                    member.resetKycForIdentityChange("Uploaded identity evidence is no longer verified.");
                                    memberRepository.save(member);
                                }
                                auditService.record(
                                        member.getTenantId(),
                                        currentSession.user(),
                                        "Reviewed " + document.getDocumentType() + " KYC evidence as " + decision + " for " + member.getMembershipNo(),
                                        "member_document_verification",
                                        saved.getId(),
                                        request.getRemoteAddr());
                                return ResponseEntity.ok(ApiResponse.of(MemberDocumentResponse.from(saved)));
                            })
                            .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                    .body(ApiErrorResponse.of(404, "MEMBER_DOCUMENT_NOT_FOUND", "Member document not found.")));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}/documents/{documentId}/retention")
    ResponseEntity<?> updateMemberDocumentRetention(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @PathVariable String documentId,
            @Valid @RequestBody UpdateMemberDocumentRetentionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }

        String retentionStatus = normalizedOrDefault(body.retentionStatus(), "");
        if (!ALLOWED_DOCUMENT_RETENTION_STATUSES.contains(retentionStatus)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_DOCUMENT_RETENTION_STATUS", "Unsupported document retention status."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return memberDocumentRepository.findByIdAndTenantIdAndMemberId(documentId, member.getTenantId(), member.getId())
                            .<ResponseEntity<?>>map(document -> {
                                DocumentStorageActionResult storageAction = null;
                                if ("disposed".equals(retentionStatus)) {
                                    try {
                                        storageAction = documentStorageService.dispose(document.getStorageKey());
                                    } catch (DocumentStorageException ex) {
                                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                                .body(ApiErrorResponse.of(409, "DOCUMENT_STORAGE_DISPOSAL_FAILED", ex.getMessage()));
                                    }
                                }
                                document.updateRetention(
                                        retentionStatus,
                                        truncate(body.retentionReason(), 500),
                                        body.retentionReviewDueAt(),
                                        currentSession.user().getId());
                                if (storageAction != null) {
                                    document.recordStorageAction(storageAction);
                                }
                                MemberDocument saved = memberDocumentRepository.save(document);
                                auditService.record(
                                        member.getTenantId(),
                                        currentSession.user(),
                                        "Updated KYC document retention to " + retentionStatus + " for " + member.getMembershipNo(),
                                        "member_document_retention",
                                        saved.getId(),
                                        request.getRemoteAddr());
                                return ResponseEntity.ok(ApiResponse.of(MemberDocumentResponse.from(saved)));
                            })
                            .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                    .body(ApiErrorResponse.of(404, "MEMBER_DOCUMENT_NOT_FOUND", "Member document not found.")));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}/status")
    ResponseEntity<?> updateMemberStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody UpdateMemberStatusRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }

        String status = body.status().trim();
        if (!ALLOWED_MEMBER_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER_STATUS", "Unsupported member status."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    if ("active".equals(status)) {
                        if (member.getPhone() == null || member.getPhone().isBlank()) return phoneRequiredResponse();
                        var policy = saccoSettingsService.memberKycPolicy(member.getTenantId());
                        if (policy.kycRequired() && !member.hasCurrentVerifiedKyc(LocalDate.now())) {
                            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                                    409, "MEMBER_KYC_REQUIRED",
                                    "This SACCO requires a current KYC review before activating the member."));
                        }
                        if (policy.ninRequired() && lacksNin(member)) return ninRequiredResponse();
                    }
                    if (!"active".equals(status) && hasActiveLinkedStaff(member)) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(
                                        409,
                                        "ACTIVE_STAFF_MEMBERSHIP_REQUIRED",
                                        "Suspend the staff account before suspending or deactivating its linked membership."));
                    }
                    member.updateStatus(status);
                    Member saved = memberRepository.save(member);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            "Updated member " + saved.getMembershipNo() + " status to " + status,
                            "member",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(MemberResponse.from(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}/kyc-status")
    ResponseEntity<?> reviewMemberKyc(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody ReviewKycRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }
        String decision = normalizedOrDefault(body.status(), "");
        if (!ALLOWED_KYC_REVIEW_DECISIONS.contains(decision)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_KYC_STATUS", "Unsupported KYC review decision."));
        }
        String reason = truncate(body.reason(), 500);
        if (("rejected".equals(decision) || "expired".equals(decision)) && reason.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "KYC_REASON_REQUIRED", "A reason is required when KYC is rejected or expired."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    if (currentSession.user().getId().equals(member.getCreatedByUserId())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "MAKER_CHECKER_REQUIRED", "The user who registered the member cannot make the final KYC decision."));
                    }
                    if ("verified".equals(decision)) {
                        if (!Boolean.TRUE.equals(body.independentReviewConfirmed())) {
                            return ResponseEntity.badRequest()
                                    .body(ApiErrorResponse.of(
                                            400,
                                            "KYC_INDEPENDENT_REVIEW_REQUIRED",
                                            "Confirm the independent final review before approving member KYC."));
                        }
                        if (!body.hasCompleteManualAttestation()) {
                            return ResponseEntity.badRequest()
                                    .body(ApiErrorResponse.of(
                                            400,
                                            "KYC_MANUAL_ATTESTATION_REQUIRED",
                                            "Confirm consent, presence, original document inspection, identity details and photo match before approving member KYC."));
                        }
                        if ("pending_approval".equals(member.getStatus())
                                && (member.getPhone() == null || member.getPhone().isBlank())) {
                            return phoneRequiredResponse();
                        }
                        if (saccoSettingsService.memberKycPolicy(member.getTenantId()).ninRequired() && lacksNin(member)) {
                            return ninRequiredResponse();
                        }
                        if ("individual".equals(member.getMemberType()) && member.getNationalId().isBlank()) {
                            return ResponseEntity.status(HttpStatus.CONFLICT)
                                    .body(ApiErrorResponse.of(409, "KYC_IDENTITY_NUMBER_REQUIRED", "Enter the member's National ID, passport number, or other approved identity number before verification."));
                        }
                        if (hasUnresolvedIdentityEvidence(member)) {
                            return ResponseEntity.status(HttpStatus.CONFLICT)
                                    .body(ApiErrorResponse.of(409, "KYC_UPLOADED_EVIDENCE_UNRESOLVED", "Resolve all uploaded identity evidence before approving member KYC."));
                        }
                    }
                    LocalDate reviewDueAt = "verified".equals(decision)
                            ? (body.reviewDueAt() == null ? LocalDate.now().plusYears(1) : body.reviewDueAt())
                            : null;
                    if (reviewDueAt != null && reviewDueAt.isBefore(LocalDate.now())) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(
                                        400,
                                        "KYC_REVIEW_DATE_INVALID",
                                        "The KYC review due date cannot be in the past."));
                    }
                    String previousMembershipStatus = member.getStatus();
                    member.recordKycDecision(
                            decision,
                            reason,
                            reviewDueAt,
                            currentSession.user().getId(),
                            Boolean.TRUE.equals(body.independentReviewConfirmed()),
                            normalizedOrDefault(body.verificationMethod(), ""),
                            normalizedOrDefault(body.presenceMethod(), ""),
                            body.consentIsConfirmed(),
                            body.originalDocumentWasSeen(),
                            body.identityDetailsDoMatch(),
                            body.photoDoesMatch());
                    Member saved = memberRepository.save(member);
                    auditService.record(
                            member.getTenantId(),
                            currentSession.user(),
                            "Reviewed member " + member.getMembershipNo() + " KYC as " + decision
                                    + ("verified".equals(decision)
                                            && "pending_approval".equals(previousMembershipStatus)
                                            && "active".equals(saved.getStatus())
                                                    ? " and activated membership"
                                                    : ""),
                            "member_kyc_review",
                            member.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(MemberResponse.from(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    private boolean lacksNin(Member member) {
        String number = member.getNationalId();
        return "individual".equals(member.getMemberType())
                && (number == null || !number.matches("(?i)C[MF][A-Z0-9]{12}"));
    }

    private ResponseEntity<ApiErrorResponse> phoneRequiredResponse() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                409, "MEMBER_PHONE_REQUIRED", "Enter the member's telephone number before activating the membership."));
    }

    private ResponseEntity<ApiErrorResponse> ninRequiredResponse() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                409, "KYC_NIN_REQUIRED", "This SACCO requires a 14-character NIN starting with CM or CF. Check the number against the original National ID evidence."));
    }

    private boolean hasActiveLinkedStaff(Member member) {
        return member.getLinkedUserId() != null
                && authService.findUser(member.getLinkedUserId())
                        .filter(user -> member.getTenantId().equals(user.getTenantId()))
                        .filter(user -> "active".equals(user.getStatus()))
                        .isPresent();
    }

    private boolean hasUnresolvedIdentityEvidence(Member member) {
        return memberDocumentRepository
                .findByTenantIdAndMemberIdOrderByCreatedAtDesc(member.getTenantId(), member.getId())
                .stream()
                .filter(document -> !"disposed".equals(document.getRetentionStatus()))
                .filter(document -> isIdentityEvidenceFor(member, document))
                .anyMatch(document -> !"verified".equals(document.getVerificationStatus()));
    }

    private boolean isIdentityEvidenceFor(Member member, MemberDocument document) {
        return "individual".equals(member.getMemberType())
                ? Set.of("national_id", "passport").contains(document.getDocumentType())
                : "registration_certificate".equals(document.getDocumentType());
    }

    private boolean isManagedEvidence(Member member, MemberDocument document) {
        String expectedPrefix = "tenants/" + member.getTenantId() + "/members/" + member.getId() + "/";
        return document.getStorageKey() != null && document.getStorageKey().replace('\\', '/').startsWith(expectedPrefix);
    }

    private boolean isValidIdentityNumber(String value) {
        return value == null || value.isBlank() || value.matches("[A-Za-z0-9][A-Za-z0-9-]{5,39}");
    }

    private boolean hasExpectedFileSignature(String contentType, byte[] content) {
        if (content == null) return false;
        if ("application/pdf".equals(contentType)) {
            return content.length >= 5
                    && content[0] == '%'
                    && content[1] == 'P'
                    && content[2] == 'D'
                    && content[3] == 'F'
                    && content[4] == '-';
        }
        if ("image/jpeg".equals(contentType)) {
            return content.length >= 3
                    && (content[0] & 0xff) == 0xff
                    && (content[1] & 0xff) == 0xd8
                    && (content[2] & 0xff) == 0xff;
        }
        if ("image/png".equals(contentType)) {
            int[] signature = {0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
            if (content.length < signature.length) return false;
            for (int index = 0; index < signature.length; index++) {
                if ((content[index] & 0xff) != signature[index]) return false;
            }
            return true;
        }
        return "image/webp".equals(contentType)
                && content.length >= 12
                && content[0] == 'R'
                && content[1] == 'I'
                && content[2] == 'F'
                && content[3] == 'F'
                && content[8] == 'W'
                && content[9] == 'E'
                && content[10] == 'B'
                && content[11] == 'P';
    }

    @GetMapping("/{memberId}/privacy-requests")
    ResponseEntity<?> listMemberPrivacyRequests(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return ResponseEntity.ok(ApiResponse.of(privacyRequestRepository
                            .findByTenantIdAndMemberIdOrderByCreatedAtDesc(member.getTenantId(), member.getId())
                            .stream()
                            .map(MemberPrivacyRequestResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PostMapping("/{memberId}/privacy-requests")
    ResponseEntity<?> createMemberPrivacyRequest(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @Valid @RequestBody CreatePrivacyRequestRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String requestType = normalizedPrivacyType(body.requestType());
        if (!MemberPrivacyRequest.ALLOWED_TYPES.contains(requestType)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PRIVACY_REQUEST_TYPE", "Unsupported privacy request type."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    MemberPrivacyRequest privacyRequest = privacyRequestRepository.save(new MemberPrivacyRequest(
                            "member_privacy_request_" + UUID.randomUUID(),
                            member.getTenantId(),
                            member.getId(),
                            requestType,
                            truncate(body.reason(), 500),
                            null,
                            currentSession.user().getId()));
                    auditService.record(
                            member.getTenantId(),
                            currentSession.user(),
                            "Created member privacy request " + requestType + " for " + member.getMembershipNo(),
                            "member_privacy_request",
                            privacyRequest.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MemberPrivacyRequestResponse.from(privacyRequest)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    @PatchMapping("/{memberId}/privacy-requests/{privacyRequestId}/status")
    @Transactional
    ResponseEntity<?> updateMemberPrivacyRequestStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @PathVariable String privacyRequestId,
            @Valid @RequestBody UpdatePrivacyRequestStatusRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user()) && !authService.hasPermission(currentSession.user(), "members:approve")) {
            return authService.permissionRequired("members:approve");
        }

        String status = normalizedOrDefault(body.status(), "");
        if (!MemberPrivacyRequest.ALLOWED_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PRIVACY_REQUEST_STATUS", "Unsupported privacy request status."));
        }

        return memberRepository.findById(memberId)
                .<ResponseEntity<?>>map(member -> {
                    if (!canAccessMember(currentSession, member)) return memberAccessDenied(currentSession, member);
                    return privacyRequestRepository.findByIdAndTenantIdAndMemberId(privacyRequestId, member.getTenantId(), member.getId())
                            .<ResponseEntity<?>>map(privacyRequest -> {
                                privacyRequest.transition(status, truncate(body.resolutionNote(), 500), currentSession.user().getId());
                                MemberPrivacyRequest savedRequest = privacyRequestRepository.save(privacyRequest);
                                if ("completed".equals(status) && "erasure".equals(savedRequest.getRequestType())) {
                                    member.redactPersonalDataForErasure();
                                    memberRepository.save(member);
                                }
                                auditService.record(
                                        member.getTenantId(),
                                        currentSession.user(),
                                        "Updated member privacy request " + savedRequest.getRequestType() + " to " + status,
                                        "member_privacy_request",
                                        savedRequest.getId(),
                                        request.getRemoteAddr());
                                return ResponseEntity.ok(ApiResponse.of(MemberPrivacyRequestResponse.from(savedRequest)));
                            })
                            .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                    .body(ApiErrorResponse.of(404, "PRIVACY_REQUEST_NOT_FOUND", "Privacy request not found.")));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found.")));
    }

    private String membershipNo(String tenantId, String requestedMembershipNo) {
        if (requestedMembershipNo != null && !requestedMembershipNo.isBlank()) {
            return requestedMembershipNo.trim().toUpperCase();
        }
        String abbreviation = tenantService.findById(tenantId)
                .map(tenant -> tenant.abbreviation())
                .orElse("SACCO");
        return nextMembershipNo(tenantId, abbreviation);
    }

    private String nextMembershipNo(String tenantId, String abbreviation) {
        String prefix = abbreviation + "-";
        long next = memberRepository.findByTenantIdOrderByMembershipNoAsc(tenantId).stream()
                .map(Member::getMembershipNo)
                .filter(membershipNo -> membershipNo != null && membershipNo.toUpperCase(Locale.ROOT).startsWith(prefix))
                .map(membershipNo -> membershipNo.substring(prefix.length()))
                .filter(suffix -> suffix.matches("\\d+"))
                .mapToLong(Long::parseLong)
                .max()
                .orElse(0L) + 1;
        String membershipNo;
        do {
            membershipNo = prefix + String.format("%04d", next++);
        } while (memberRepository.existsByTenantIdAndMembershipNoIgnoreCase(tenantId, membershipNo));
        return membershipNo;
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!canAccess(currentSession, tenantId)) return null;
        return tenantId;
    }

    private boolean canAccess(AuthService.CurrentSession currentSession, String tenantId) {
        return authService.isPlatform(currentSession.user()) || tenantId.equals(currentSession.user().getTenantId());
    }

    private List<String> branchScope(AuthService.CurrentSession currentSession, String tenantId) {
        if (authService.isPlatform(currentSession.user()) || authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return List.of();
        }
        return branchLookup.managedBranchIds(tenantId, currentSession.user().getId());
    }

    private boolean canAccessMember(AuthService.CurrentSession currentSession, Member member) {
        return canAccess(currentSession, member.getTenantId())
                && canAccessBranch(currentSession, member.getTenantId(), member.getBranchId());
    }

    private boolean canAccessBranch(AuthService.CurrentSession currentSession, String tenantId, String branchId) {
        List<String> scopedBranchIds = branchScope(currentSession, tenantId);
        return scopedBranchIds.isEmpty() || scopedBranchIds.contains(branchId);
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access members for another tenant."));
    }

    private ResponseEntity<ApiErrorResponse> memberRegistrationSecretaryRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(
                        403,
                        "MEMBER_REGISTRATION_SECRETARY_REQUIRED",
                        "Only the currently assigned Secretary can register members."));
    }

    private ResponseEntity<ApiErrorResponse> memberAccessDenied(AuthService.CurrentSession currentSession, Member member) {
        return canAccess(currentSession, member.getTenantId()) ? branchAccessDenied() : tenantAccessDenied();
    }

    private ResponseEntity<ApiErrorResponse> branchAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", "Cannot access members outside assigned branch scope."));
    }

    private String searchTerm(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private String searchable(String... values) {
        return String.join(" ", java.util.Arrays.stream(values)
                .map(value -> value == null ? "" : value)
                .toList()).toLowerCase(Locale.ROOT);
    }

    private String memberPassword(String requestedPassword, String phone) {
        return requestedPassword == null || requestedPassword.isBlank() ? phone.trim() : requestedPassword.trim();
    }

    private String normalizeCredentialChannel(String channel) {
        String value = channel == null ? "" : channel.trim().toLowerCase(Locale.ROOT);
        return "sms".equals(value) ? "sms" : "email";
    }

    private Sort sortBy(boolean platformAll, String requestedSort, String requestedDirection, Map<String, String> allowed, String fallback) {
        String property = allowed.getOrDefault(requestedSort == null ? "" : requestedSort.trim(), fallback);
        Sort.Direction resolvedDirection = "desc".equalsIgnoreCase(requestedDirection) ? Sort.Direction.DESC : Sort.Direction.ASC;
        Sort sort = Sort.by(resolvedDirection, property);
        return platformAll && !"tenantId".equals(property) ? Sort.by(Sort.Direction.ASC, "tenantId").and(sort) : sort;
    }

    private String normalizedOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toLowerCase();
    }

    private String normalizedPrivacyType(String value) {
        return value == null ? "" : value.trim().toLowerCase().replace("-", "_");
    }

    private String blankToDefault(String value) {
        return value == null || value.isBlank() ? "" : value.trim();
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) return "";
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private String csvTemplate(List<MemberImportSampleRow> sampleRows) {
        String header = String.join(",", MEMBER_IMPORT_HEADERS);
        List<String> rows = sampleRows.stream()
                .map(row -> String.join(",",
                        csv(row.membershipNo()),
                        csv(row.branchId()),
                        csv(row.fullName()),
                        csv(row.memberType()),
                        csv(row.phone()),
                        csv(row.email()),
                        csv(row.nationalId()),
                        csv(row.kycStatus()),
                        csv(row.joiningDate().toString()),
                        csv(row.password())))
                .toList();
        return header + "\n" + String.join("\n", rows) + "\n";
    }

    private String metadataCsvTemplate(List<MemberMetadataImportRow> sampleRows) {
        String header = String.join(",", MEMBER_METADATA_IMPORT_HEADERS);
        List<String> rows = sampleRows.stream()
                .map(row -> String.join(",",
                        csv(row.recordType()),
                        csv(row.membershipNo()),
                        csv(row.fullName()),
                        csv(row.relationship()),
                        csv(row.phone()),
                        csv(row.address()),
                        csv(row.primaryContact()),
                        csv(row.allocationPercent()),
                        csv(row.documentType()),
                        csv(row.storageKey()),
                        csv(row.verificationStatus()),
                        csv(row.kycStatus())))
                .toList();
        return header + "\n" + String.join("\n", rows) + "\n";
    }

    private String csv(String value) {
        if (value == null) return "";
        if (!value.contains(",") && !value.contains("\"") && !value.contains("\n")) return value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private List<MemberImportError> validateImportRows(String tenantId, List<MemberImportRow> rows) {
        List<MemberImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new MemberImportError(0, "rows", "IMPORT_EMPTY", "At least one member row is required."));
            return errors;
        }
        if (rows.size() > 500) {
            errors.add(new MemberImportError(0, "rows", "IMPORT_TOO_LARGE", "A single member import cannot exceed 500 rows."));
            return errors;
        }

        Set<String> seenMembershipNos = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            MemberImportRow row = rows.get(index);
            if (row.membershipNo() == null || row.membershipNo().isBlank()) {
                errors.add(new MemberImportError(rowNumber, "membershipNo", "REQUIRED", "Membership number is required."));
            } else {
                String membershipNo = row.membershipNo().trim().toUpperCase(Locale.ROOT);
                if (!seenMembershipNos.add(membershipNo)) {
                    errors.add(new MemberImportError(rowNumber, "membershipNo", "DUPLICATE_IN_FILE", "Membership number is repeated in this import."));
                }
                if (memberRepository.existsByTenantIdAndMembershipNoIgnoreCase(tenantId, membershipNo)) {
                    errors.add(new MemberImportError(rowNumber, "membershipNo", "MEMBER_EXISTS", "A member with that membership number already exists."));
                }
            }
            if (row.branchId() == null || row.branchId().isBlank()) {
                errors.add(new MemberImportError(rowNumber, "branchId", "REQUIRED", "Branch ID is required."));
            } else if (!branchLookup.existsInTenant(row.branchId(), tenantId)) {
                errors.add(new MemberImportError(rowNumber, "branchId", "INVALID_BRANCH", "Branch does not exist for this tenant."));
            }
            if (row.fullName() == null || row.fullName().isBlank()) {
                errors.add(new MemberImportError(rowNumber, "fullName", "REQUIRED", "Full name is required."));
            }
            if (row.phone() == null || row.phone().isBlank()) {
                errors.add(new MemberImportError(rowNumber, "phone", "REQUIRED", "Phone is required."));
            }
            if (row.password() != null && !row.password().isBlank() && row.password().trim().length() < 8) {
                errors.add(new MemberImportError(rowNumber, "password", "PASSWORD_TOO_SHORT", "Password must be at least 8 characters."));
            }
            if (!isValidIdentityNumber(blankToDefault(row.nationalId()))) {
                errors.add(new MemberImportError(rowNumber, "nationalId", "INVALID_NATIONAL_ID", "National ID must be 6 to 40 letters, numbers, or hyphens."));
            }
            if (row.joiningDate() != null && !row.joiningDate().isBlank()) {
                try {
                    LocalDate.parse(row.joiningDate().trim());
                } catch (DateTimeParseException error) {
                    errors.add(new MemberImportError(rowNumber, "joiningDate", "INVALID_DATE", "Joining date must use YYYY-MM-DD format."));
                }
            }

            String memberType = normalizedOrDefault(row.memberType(), "individual");
            if (!ALLOWED_MEMBER_TYPES.contains(memberType)) {
                errors.add(new MemberImportError(rowNumber, "memberType", "INVALID_MEMBER_TYPE", "Unsupported member type."));
            }
            String kycStatus = normalizedOrDefault(row.kycStatus(), "pending_verification");
            if (!ALLOWED_KYC_STATUSES.contains(kycStatus)) {
                errors.add(new MemberImportError(rowNumber, "kycStatus", "INVALID_KYC_STATUS", "Unsupported KYC status."));
            } else if (!"pending_verification".equals(kycStatus) && !"not_verified".equals(kycStatus)) {
                errors.add(new MemberImportError(rowNumber, "kycStatus", "KYC_REVIEW_REQUIRED", "Imported members must enter the KYC review queue."));
            }
        }
        return errors;
    }

    private List<MemberMetadataImportError> validateMetadataImportRows(String tenantId, List<MemberMetadataImportRow> rows) {
        List<MemberMetadataImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new MemberMetadataImportError(0, "rows", "IMPORT_EMPTY", "At least one metadata row is required."));
            return errors;
        }
        if (rows.size() > 1000) {
            errors.add(new MemberMetadataImportError(0, "rows", "IMPORT_TOO_LARGE", "A single metadata import cannot exceed 1,000 rows."));
            return errors;
        }

        Set<String> seenMetadataKeys = new HashSet<>();
        Map<String, BigDecimal> importedBeneficiaryAllocation = new HashMap<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            MemberMetadataImportRow row = rows.get(index);
            String recordType = normalizedOrDefault(row.recordType(), "");
            if (!ALLOWED_METADATA_RECORD_TYPES.contains(recordType)) {
                errors.add(new MemberMetadataImportError(rowNumber, "recordType", "INVALID_RECORD_TYPE", "Record type must be next_of_kin, beneficiary, document, or kyc_status."));
                continue;
            }

            Member member = null;
            if (row.membershipNo() == null || row.membershipNo().isBlank()) {
                errors.add(new MemberMetadataImportError(rowNumber, "membershipNo", "REQUIRED", "Membership number is required."));
            } else {
                member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElse(null);
                if (member == null) {
                    errors.add(new MemberMetadataImportError(rowNumber, "membershipNo", "INVALID_MEMBER", "Member does not exist for this tenant."));
                }
            }

            if ("kyc_status".equals(recordType)) {
                String kycStatus = normalizedOrDefault(row.kycStatus(), "");
                if (!ALLOWED_KYC_STATUSES.contains(kycStatus)) {
                    errors.add(new MemberMetadataImportError(rowNumber, "kycStatus", "INVALID_KYC_STATUS", "Unsupported KYC status."));
                } else if (!"pending_verification".equals(kycStatus) && !"not_verified".equals(kycStatus)) {
                    errors.add(new MemberMetadataImportError(rowNumber, "kycStatus", "KYC_REVIEW_REQUIRED", "KYC decisions cannot be imported; use the evidence-backed review action."));
                }
                duplicateMetadataKey(rowNumber, seenMetadataKeys, row.membershipNo(), recordType, "kyc", errors);
            } else if ("document".equals(recordType)) {
                String documentType = normalizedOrDefault(row.documentType(), "");
                if (!ALLOWED_DOCUMENT_TYPES.contains(documentType)) {
                    errors.add(new MemberMetadataImportError(rowNumber, "documentType", "INVALID_DOCUMENT_TYPE", "Unsupported member document type."));
                }
                String verificationStatus = normalizedOrDefault(row.verificationStatus(), "pending_verification");
                if (!ALLOWED_KYC_STATUSES.contains(verificationStatus)) {
                    errors.add(new MemberMetadataImportError(rowNumber, "verificationStatus", "INVALID_DOCUMENT_STATUS", "Unsupported member document status."));
                } else if (!"pending_verification".equals(verificationStatus)) {
                    errors.add(new MemberMetadataImportError(rowNumber, "verificationStatus", "DOCUMENT_REVIEW_REQUIRED", "Imported document evidence must enter the review queue."));
                }
                if (row.storageKey() == null || row.storageKey().isBlank()) {
                    errors.add(new MemberMetadataImportError(rowNumber, "storageKey", "REQUIRED", "Document storage key is required."));
                }
                duplicateMetadataKey(rowNumber, seenMetadataKeys, row.membershipNo(), recordType, documentType + ":" + blankToDefault(row.storageKey()), errors);
            } else if ("next_of_kin".equals(recordType)) {
                validateRequiredMetadataField(rowNumber, "fullName", row.fullName(), errors);
                validateRequiredMetadataField(rowNumber, "relationship", row.relationship(), errors);
                validateRequiredMetadataField(rowNumber, "phone", row.phone(), errors);
                if (row.primaryContact() != null && !row.primaryContact().isBlank() && !isBoolean(row.primaryContact())) {
                    errors.add(new MemberMetadataImportError(rowNumber, "primaryContact", "INVALID_BOOLEAN", "Primary contact must be true or false."));
                }
                duplicateMetadataKey(rowNumber, seenMetadataKeys, row.membershipNo(), recordType, blankToDefault(row.fullName()) + ":" + blankToDefault(row.phone()), errors);
            } else if ("beneficiary".equals(recordType)) {
                validateRequiredMetadataField(rowNumber, "fullName", row.fullName(), errors);
                validateRequiredMetadataField(rowNumber, "relationship", row.relationship(), errors);
                BigDecimal allocation = validatedAmount(rowNumber, "allocationPercent", row.allocationPercent(), errors);
                if (allocation.compareTo(BigDecimal.ZERO) <= 0 || allocation.compareTo(new BigDecimal("100")) > 0) {
                    errors.add(new MemberMetadataImportError(rowNumber, "allocationPercent", "INVALID_ALLOCATION", "Beneficiary allocation must be greater than 0 and not exceed 100."));
                }
                duplicateMetadataKey(rowNumber, seenMetadataKeys, row.membershipNo(), recordType, blankToDefault(row.fullName()) + ":" + blankToDefault(row.relationship()), errors);
                if (member != null) {
                    importedBeneficiaryAllocation.merge(member.getId(), allocation, BigDecimal::add);
                    BigDecimal existingAllocation = memberBeneficiaryRepository.findByMemberIdOrderByCreatedAtDesc(member.getId()).stream()
                            .map(MemberBeneficiary::getAllocationPercent)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (existingAllocation.add(importedBeneficiaryAllocation.get(member.getId())).compareTo(new BigDecimal("100")) > 0) {
                        errors.add(new MemberMetadataImportError(rowNumber, "allocationPercent", "ALLOCATION_EXCEEDED", "Beneficiary allocations cannot exceed 100 percent."));
                    }
                }
            }
        }
        return errors;
    }

    private void validateRequiredMetadataField(int rowNumber, String field, String value, List<MemberMetadataImportError> errors) {
        if (value == null || value.isBlank()) {
            errors.add(new MemberMetadataImportError(rowNumber, field, "REQUIRED", field + " is required."));
        }
    }

    private void duplicateMetadataKey(
            int rowNumber,
            Set<String> seenMetadataKeys,
            String membershipNo,
            String recordType,
            String suffix,
            List<MemberMetadataImportError> errors) {
        String key = (blankToDefault(membershipNo) + ":" + recordType + ":" + blankToDefault(suffix)).toUpperCase(Locale.ROOT);
        if (!seenMetadataKeys.add(key)) {
            errors.add(new MemberMetadataImportError(rowNumber, "recordType", "DUPLICATE_IN_FILE", "Metadata record is repeated in this import."));
        }
    }

    private BigDecimal validatedAmount(int rowNumber, String field, String value, List<MemberMetadataImportError> errors) {
        if (value == null || value.isBlank()) {
            errors.add(new MemberMetadataImportError(rowNumber, field, "REQUIRED", field + " is required."));
            return BigDecimal.ZERO;
        }
        try {
            return amount(value);
        } catch (NumberFormatException error) {
            errors.add(new MemberMetadataImportError(rowNumber, field, "INVALID_AMOUNT", field + " must be numeric."));
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal amount(String value) {
        return Money.parse(value);
    }

    private boolean isBoolean(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized) || "false".equals(normalized) || "yes".equals(normalized) || "no".equals(normalized);
    }

    private boolean parseBoolean(String value) {
        if (value == null || value.isBlank()) return false;
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized) || "yes".equals(normalized);
    }

    private LocalDate importJoiningDate(String joiningDate) {
        return joiningDate == null || joiningDate.isBlank() ? LocalDate.now() : LocalDate.parse(joiningDate.trim());
    }

    private MemberStatementResponse statementFor(Member member, LocalDate from, LocalDate to) {
        var products = financialProductSourceService.fundProducts(member.getTenantId());
        List<FinancialTransaction> postedTransactions = financialTransactionRepository
                .findByTenantIdAndMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(member.getTenantId(), member.getId(), "posted")
                .stream()
                .sorted(Comparator.comparing(this::effectivePostedAt))
                .toList();
        List<FinancialTransaction> includedTransactions = postedTransactions.stream()
                .filter(transaction -> inStatementRange(transaction, from, to))
                .toList();

        BigDecimal openingSavings = member.getSavingsBalance().subtract(netMovement(postedTransactions, "savings", products));
        BigDecimal openingShares = member.getSharesBalance().subtract(netMovement(postedTransactions, "shares", products));
        BigDecimal openingWelfare = member.getWelfareBalance().subtract(netMovement(postedTransactions, "welfare", products));
        for (FinancialTransaction transaction : postedTransactions.stream()
                .filter(transaction -> beforeStatementRange(transaction, from))
                .toList()) {
            openingSavings = openingSavings.add(movement(transaction, "savings", products));
            openingShares = openingShares.add(movement(transaction, "shares", products));
            openingWelfare = openingWelfare.add(movement(transaction, "welfare", products));
        }

        BigDecimal savings = openingSavings;
        BigDecimal shares = openingShares;
        BigDecimal welfare = openingWelfare;
        List<MemberStatementResponse.MemberStatementLine> lines = new java.util.ArrayList<>();
        for (FinancialTransaction transaction : includedTransactions) {
            BigDecimal savingsMovement = movement(transaction, "savings", products);
            BigDecimal sharesMovement = movement(transaction, "shares", products);
            BigDecimal welfareMovement = movement(transaction, "welfare", products);
            String fundCode = MemberFundBalanceService.fundCodeForType(transaction.getType());
            var product = fundCode == null ? null : products.get(fundCode);
            savings = savings.add(savingsMovement);
            shares = shares.add(sharesMovement);
            welfare = welfare.add(welfareMovement);
            lines.add(new MemberStatementResponse.MemberStatementLine(
                    transaction.getId(),
                    transaction.getReference(),
                    transaction.getType(),
                    transaction.getChannel(),
                    transaction.getOriginalTransactionId() == null ? transaction.getAmount() : transaction.getAmount().negate(),
                    savingsMovement,
                    sharesMovement,
                    welfareMovement,
                    savings,
                    shares,
                    welfare,
                    transaction.getNarration(),
                    transaction.getOriginalTransactionId(),
                    effectivePostedAt(transaction),
                    fundCode,
                    fundSource(fundCode, product),
                    product == null ? fundCode : product.name(),
                    transaction.getWithdrawalFee()));
        }

        MemberStatementResponse.StatementBalances opening = new MemberStatementResponse.StatementBalances(openingSavings, openingShares, openingWelfare);
        MemberStatementResponse.StatementBalances closing = new MemberStatementResponse.StatementBalances(savings, shares, welfare);
        return new MemberStatementResponse(
                member.getTenantId(),
                member.getId(),
                member.getMembershipNo(),
                member.getFullName(),
                from,
                to,
                opening,
                closing,
                lines,
                statementCsv(member, opening, closing, lines),
                financialTransactionRepository.findByTenantIdAndMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(
                                member.getTenantId(), member.getId(), "pending_approval").stream()
                        .filter(transaction -> transaction.getWithdrawalAuthorizationReference() != null)
                        .filter(transaction -> inStatementRange(transaction, from, to))
                        .map(transaction -> new MemberStatementResponse.PendingWithdrawal(
                                transaction.getReference(), transaction.getAmount(), transaction.getWithdrawalFee(), transaction.getCreatedAt()))
                        .toList());
    }

    private BigDecimal netMovement(List<FinancialTransaction> transactions, String account,
            Map<String, FinancialProductSourceService.FundProduct> products) {
        return transactions.stream().map(transaction -> movement(transaction, account, products)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal movement(FinancialTransaction transaction, String account,
            Map<String, FinancialProductSourceService.FundProduct> products) {
        BigDecimal amount = transaction.getOriginalTransactionId() == null ? transaction.getTotalDebit() : transaction.getTotalDebit().negate();
        String code = MemberFundBalanceService.fundCodeForType(transaction.getType());
        if (code == null || !account.equals(fundSource(code, products.get(code)))) return BigDecimal.ZERO;
        return "withdrawal".equals(transaction.getType()) ? amount.negate() : amount;
    }

    private String fundSource(String code, FinancialProductSourceService.FundProduct product) {
        if (code == null) return null;
        if (Set.of("savings", "shares", "welfare").contains(code)) return code;
        return product == null ? null : product.category();
    }

    private boolean inStatementRange(FinancialTransaction transaction, LocalDate from, LocalDate to) {
        LocalDate postedDate = effectivePostedAt(transaction).atZone(ZoneOffset.UTC).toLocalDate();
        if (from != null && postedDate.isBefore(from)) return false;
        return to == null || !postedDate.isAfter(to);
    }

    private boolean beforeStatementRange(FinancialTransaction transaction, LocalDate from) {
        if (from == null) return false;
        return effectivePostedAt(transaction).atZone(ZoneOffset.UTC).toLocalDate().isBefore(from);
    }

    private Instant effectivePostedAt(FinancialTransaction transaction) {
        return transaction.getPostedAt() == null ? transaction.getUpdatedAt() : transaction.getPostedAt();
    }

    private String statementCsv(
            Member member,
            MemberStatementResponse.StatementBalances opening,
            MemberStatementResponse.StatementBalances closing,
            List<MemberStatementResponse.MemberStatementLine> lines) {
        List<String> rows = new java.util.ArrayList<>();
        rows.add("membershipNo,memberName,reference,type,channel,amount,savingsMovement,sharesMovement,welfareMovement,savingsBalance,sharesBalance,welfareBalance,postedAt,fundCode,fundSource,fundName");
        rows.add(String.join(",",
                csv(member.getMembershipNo()),
                csv(member.getFullName()),
                "OPENING",
                "opening",
                "",
                "0",
                "0",
                "0",
                "0",
                opening.savings().toPlainString(),
                opening.shares().toPlainString(),
                opening.welfare().toPlainString(),
                "", "", "", ""));
        for (MemberStatementResponse.MemberStatementLine line : lines) {
            rows.add(String.join(",",
                    csv(member.getMembershipNo()),
                    csv(member.getFullName()),
                    csv(line.reference()),
                    csv(line.type()),
                    csv(line.channel()),
                    line.amount().toPlainString(),
                    line.savingsMovement().toPlainString(),
                    line.sharesMovement().toPlainString(),
                    line.welfareMovement().toPlainString(),
                    line.savingsBalance().toPlainString(),
                    line.sharesBalance().toPlainString(),
                    line.welfareBalance().toPlainString(),
                    line.postedAt().toString(),
                    csv(line.fundCode()),
                    csv(line.fundSource()),
                    csv(line.fundName())));
        }
        rows.add(String.join(",",
                csv(member.getMembershipNo()),
                csv(member.getFullName()),
                "CLOSING",
                "closing",
                "",
                "0",
                "0",
                "0",
                "0",
                closing.savings().toPlainString(),
                closing.shares().toPlainString(),
                closing.welfare().toPlainString(),
                "", "", "", ""));
        return String.join("\n", rows) + "\n";
    }

    private String statementFilename(Member member) {
        String membershipNo = member.getMembershipNo() == null || member.getMembershipNo().isBlank()
                ? member.getId()
                : member.getMembershipNo();
        return "member-statement-" + membershipNo.replaceAll("[^A-Za-z0-9._-]", "-") + ".csv";
    }

    record CreateMemberRequest(
            String tenantId,
            @NotBlank String branchId,
            String membershipNo,
            @NotBlank String fullName,
            String memberType,
            String gender,
            @NotBlank String phone,
            String email,
            String address,
            String nationalId,
            String password,
            String kycStatus,
            LocalDate joiningDate) {
    }

    record UpdateMemberRequest(
            @NotBlank String branchId,
            @NotBlank String fullName,
            String memberType,
            String gender,
            @NotBlank String phone,
            String email,
            String address,
            String nationalId,
            String status,
            String kycStatus,
            LocalDate joiningDate) {
    }

    record UpdateMemberStatusRequest(@NotBlank String status) {
    }

    record ReviewKycRequest(
            @NotBlank String status,
            String reason,
            LocalDate reviewDueAt,
            Boolean independentReviewConfirmed,
            String verificationMethod,
            String presenceMethod,
            Boolean consentConfirmed,
            Boolean originalDocumentSeen,
            Boolean identityDetailsMatch,
            Boolean photoMatch) {

        boolean hasCompleteManualAttestation() {
            return "manual".equals(normalized(verificationMethod))
                    && ("in_person".equals(normalized(presenceMethod)) || "video".equals(normalized(presenceMethod)))
                    && consentIsConfirmed()
                    && originalDocumentWasSeen()
                    && identityDetailsDoMatch()
                    && photoDoesMatch();
        }

        boolean consentIsConfirmed() {
            return Boolean.TRUE.equals(consentConfirmed);
        }

        boolean originalDocumentWasSeen() {
            return Boolean.TRUE.equals(originalDocumentSeen);
        }

        boolean identityDetailsDoMatch() {
            return Boolean.TRUE.equals(identityDetailsMatch);
        }

        boolean photoDoesMatch() {
            return Boolean.TRUE.equals(photoMatch);
        }

        private static String normalized(String value) {
            return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        }
    }

    record ReviewMemberDocumentRequest(
            @NotBlank String status,
            String reason,
            String verificationMethod,
            String presenceMethod,
            Boolean consentConfirmed,
            Boolean originalDocumentSeen,
            Boolean identityDetailsMatch,
            Boolean photoMatch) {

        boolean hasCompleteManualAttestation() {
            return "manual".equals(normalized(verificationMethod))
                    && ("in_person".equals(normalized(presenceMethod)) || "video".equals(normalized(presenceMethod)))
                    && consentIsConfirmed()
                    && originalDocumentWasSeen()
                    && identityDetailsDoMatch()
                    && photoDoesMatch();
        }

        boolean consentIsConfirmed() {
            return Boolean.TRUE.equals(consentConfirmed);
        }

        boolean originalDocumentWasSeen() {
            return Boolean.TRUE.equals(originalDocumentSeen);
        }

        boolean identityDetailsDoMatch() {
            return Boolean.TRUE.equals(identityDetailsMatch);
        }

        boolean photoDoesMatch() {
            return Boolean.TRUE.equals(photoMatch);
        }

        private static String normalized(String value) {
            return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        }
    }

    record CreatePrivacyRequestRequest(@NotBlank String requestType, String reason) {
    }

    record UpdatePrivacyRequestStatusRequest(@NotBlank String status, String resolutionNote) {
    }

    record CreateMemberDocumentRequest(
            @NotBlank String documentType,
            @NotBlank String storageKey,
            String verificationStatus) {
    }

    record UpdateMemberDocumentRetentionRequest(
            @NotBlank String retentionStatus,
            String retentionReason,
            LocalDate retentionReviewDueAt) {
    }

    record CreateNextOfKinRequest(
            @NotBlank String fullName,
            @NotBlank String relationship,
            @NotBlank String phone,
            String address,
            Boolean primaryContact) {
    }

    record CreateBeneficiaryRequest(
            @NotBlank String fullName,
            @NotBlank String relationship,
            String phone,
            @NotNull BigDecimal allocationPercent) {
    }

    record MemberImportTemplateResponse(
            String tenantId,
            String filename,
            String contentType,
            List<String> headers,
            List<MemberImportSampleRow> sampleRows,
            String csv) {
    }

    record MemberImportSampleRow(
            String membershipNo,
            String branchId,
            String fullName,
            String memberType,
            String phone,
            String email,
            String nationalId,
            String kycStatus,
            LocalDate joiningDate,
            String password) {
    }

    record MemberImportRequest(
            String tenantId,
            Boolean dryRun,
            List<MemberImportRow> rows) {
    }

    record MemberImportRow(
            String membershipNo,
            String branchId,
            String fullName,
            String memberType,
            String phone,
            String email,
            String nationalId,
            String kycStatus,
            String joiningDate,
            String password) {
    }

    record MemberImportError(
            int row,
            String field,
            String code,
            String message) {
    }

    record MemberImportResult(
            String tenantId,
            boolean dryRun,
            boolean valid,
            int totalRows,
            int createdCount,
            int skippedCount,
            List<MemberImportError> errors,
            List<MemberResponse> createdMembers) {
    }

    record MemberMetadataImportTemplateResponse(
            String tenantId,
            String filename,
            String contentType,
            List<String> headers,
            List<MemberMetadataImportRow> sampleRows,
            String csv) {
    }

    record MemberMetadataImportRequest(
            String tenantId,
            Boolean dryRun,
            List<MemberMetadataImportRow> rows) {
    }

    record MemberMetadataImportRow(
            String recordType,
            String membershipNo,
            String fullName,
            String relationship,
            String phone,
            String address,
            String primaryContact,
            String allocationPercent,
            String documentType,
            String storageKey,
            String verificationStatus,
            String kycStatus) {
    }

    record MemberMetadataImportError(
            int row,
            String field,
            String code,
            String message) {
    }

    record MemberMetadataCreatedRecord(
            String recordType,
            String id,
            String membershipNo,
            String status) {
    }

    record MemberFundBalanceExportResponse(
            String memberId,
            String fundCode,
            BigDecimal balance,
            Instant updatedAt) {
        static MemberFundBalanceExportResponse from(MemberFundBalance balance) {
            return new MemberFundBalanceExportResponse(
                    balance.getMemberId(),
                    balance.getFundCode(),
                    balance.getBalance(),
                    balance.getUpdatedAt());
        }
    }

    record MemberMetadataImportResult(
            String tenantId,
            boolean dryRun,
            boolean valid,
            int totalRows,
            int createdCount,
            int skippedCount,
            List<MemberMetadataImportError> errors,
            List<MemberMetadataCreatedRecord> createdRecords) {
    }
}
