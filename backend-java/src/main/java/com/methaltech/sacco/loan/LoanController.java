package com.methaltech.sacco.loan;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.tenant.CollectionMode;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import com.methaltech.sacco.tenant.SaccoOfficialAssignment;
import com.methaltech.sacco.tenant.SaccoOfficialAssignmentRepository;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.accounting.MobileMoneyPaymentRequestLifecycleService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.finance.TreasuryCashPostingService;
import com.methaltech.sacco.finance.LoanProductCatalog;
import com.methaltech.sacco.finance.ReferenceNumbers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/loans")
class LoanController {

    private static final Set<String> DECISION_STATUSES = Set.of("approved", "rejected");
    private static final Set<String> REPAYMENT_CHANNELS = Set.of("cash", "bank", "mobile_money", "payroll");
    private static final Set<String> IMPORT_STATUSES = Set.of("active", "paid");
    private static final Set<String> OPEN_LOAN_STATUSES = Set.of("active", "overdue");
    private static final Set<String> LOAN_LIST_STATUSES = Set.of(
            "open", "submitted", "under_review", "approved", "rejected",
            "active", "overdue", "paid", "written_off", "cancelled");
    private static final Set<String> GUARANTEE_INACTIVE_STATUSES = Set.of("rejected", "released", "cancelled");

    private static final List<String> LOAN_IMPORT_HEADERS = List.of(
            "membershipNo",
            "product",
            "originalAmount",
            "outstandingBalance",
            "repaymentMonths",
            "remainingMonths",
            "monthlyInstallment",
            "disbursedDate",
            "status",
            "purpose");
    private static final List<String> REPAYMENT_IMPORT_HEADERS = List.of(
            "membershipNo",
            "product",
            "loanDisbursedDate",
            "amount",
            "channel",
            "reference",
            "receivedDate",
            "narration");

    private final LoanRepository loanRepository;
    private final LoanGuarantorRepository guarantorRepository;
    private final LoanRepaymentRepository repaymentRepository;
    private final LoanRepaymentScheduleRepository scheduleRepository;
    private final LoanExtensionRepository extensionRepository;
    private final LoanAppraisalRepository appraisalRepository;
    private final MemberRepository memberRepository;
    private final BranchRepository branchRepository;
    private final AuthService authService;
    private final AuditService auditService;
    private final AccountingPeriodService periodService;
    private final TenantService tenantService;
    private final SaccoSettingsService saccoSettingsService;
    private final NotificationService notificationService;
    private final TreasuryCashPostingService treasuryCashPostingService;
    private final LoanProductCatalog loanProductCatalog;
    private final MobileMoneyPaymentRequestLifecycleService mobileMoneyPaymentRequests;
    private final SaccoOfficialAssignmentRepository officialAssignmentRepository;
    private final LoanPayoutRequestRepository payoutRepository;
    private final boolean externalLoanPayoutsEnabled;

    LoanController(
            LoanRepository loanRepository,
            LoanGuarantorRepository guarantorRepository,
            LoanRepaymentRepository repaymentRepository,
            LoanRepaymentScheduleRepository scheduleRepository,
            LoanExtensionRepository extensionRepository,
            LoanAppraisalRepository appraisalRepository,
            MemberRepository memberRepository,
            BranchRepository branchRepository,
            AuthService authService,
            AuditService auditService,
            AccountingPeriodService periodService,
            TenantService tenantService,
            SaccoSettingsService saccoSettingsService,
            NotificationService notificationService,
            TreasuryCashPostingService treasuryCashPostingService,
            LoanProductCatalog loanProductCatalog,
            MobileMoneyPaymentRequestLifecycleService mobileMoneyPaymentRequests,
            SaccoOfficialAssignmentRepository officialAssignmentRepository,
            LoanPayoutRequestRepository payoutRepository,
            @Value("${sacco.loan-payouts.external-enabled:false}") boolean externalLoanPayoutsEnabled) {
        this.loanRepository = loanRepository;
        this.guarantorRepository = guarantorRepository;
        this.repaymentRepository = repaymentRepository;
        this.scheduleRepository = scheduleRepository;
        this.extensionRepository = extensionRepository;
        this.appraisalRepository = appraisalRepository;
        this.memberRepository = memberRepository;
        this.branchRepository = branchRepository;
        this.authService = authService;
        this.auditService = auditService;
        this.periodService = periodService;
        this.tenantService = tenantService;
        this.saccoSettingsService = saccoSettingsService;
        this.notificationService = notificationService;
        this.treasuryCashPostingService = treasuryCashPostingService;
        this.loanProductCatalog = loanProductCatalog;
        this.mobileMoneyPaymentRequests = mobileMoneyPaymentRequests;
        this.officialAssignmentRepository = officialAssignmentRepository;
        this.payoutRepository = payoutRepository;
        this.externalLoanPayoutsEnabled = externalLoanPayoutsEnabled;
    }

    @GetMapping("/products")
    ResponseEntity<?> listLoanProducts(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")
                && !authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:view or loans:create");
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        return ResponseEntity.ok(ApiResponse.of(loanProductCatalog.activeLoanProducts(tenantId)));
    }

    @GetMapping
    ResponseEntity<?> listLoans(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "status", required = false) String requestedStatus,
            @RequestParam(name = "sort", required = false) String sortBy,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        String searchTerm = searchTerm(search);
        String statusFilter = requestedStatus == null ? "" : requestedStatus.trim().toLowerCase(Locale.ROOT);
        if (!statusFilter.isEmpty() && !LOAN_LIST_STATUSES.contains(statusFilter)) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_LOAN_STATUS", "Loan status must be open, submitted, under review, approved, rejected, active, overdue, paid, written off or cancelled."));
        }
        boolean openOnly = "open".equals(statusFilter);
        String exactStatus = openOnly ? "" : statusFilter;
        List<String> branchScope = branchScope(currentSession, tenantId);

        if (PageParams.requested(page, size)) {
            Sort sort = sortBy(platformAll, sortBy, direction, Map.of(
                    "product", "product",
                    "amount", "amount",
                    "balance", "balance",
                    "monthlyInstallment", "monthlyInstallment",
                    "status", "status",
                    "stage", "stage",
                    "createdAt", "createdAt",
                    "disbursedAt", "disbursedAt",
                    "memberId", "memberId",
                    "tenantId", "tenantId"), "createdAt", Sort.Direction.DESC);
            Pageable pageable = PageParams.toPageable(page, size, sort);
            Page<Loan> result = loanRepository.searchRegister(
                    tenantId,
                    platformAll,
                    !branchScope.isEmpty(),
                    branchScope.isEmpty() ? List.of("__UNSCOPED__") : branchScope,
                    openOnly,
                    OPEN_LOAN_STATUSES,
                    exactStatus,
                    searchTerm == null ? "" : searchTerm,
                    pageable);
            return ResponseEntity.ok(PagedResponse.of(
                    loanResponses(result.getContent()),
                    result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
        }

        List<Loan> loans = platformAll
                ? loanRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : (!branchScope.isEmpty()
                        ? loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope)
                        : loanRepository.findByTenantIdOrderByCreatedAtDesc(tenantId));
        if (openOnly) {
            loans = loans.stream()
                    .filter(loan -> OPEN_LOAN_STATUSES.contains(loan.getStatus()))
                    .filter(loan -> zeroIfNull(loan.getBalance()).signum() > 0)
                    .toList();
        } else if (!exactStatus.isEmpty()) {
            loans = loans.stream().filter(loan -> exactStatus.equals(loan.getStatus())).toList();
        }
        Map<String, Member> membersById = loanMembers(loans);
        if (searchTerm != null) {
            String needle = searchTerm.toLowerCase(Locale.ROOT);
            loans = loans.stream()
                    .filter(loan -> {
                        Member member = matchingLoanMember(loan, membersById);
                        return searchable(
                                loan.getProduct(), loan.getStatus(), loan.getStage(), loan.getPurpose(),
                                loan.getChannel(), loan.getMemberId(),
                                member == null ? null : member.getFullName(),
                                member == null ? null : member.getMembershipNo()).contains(needle);
                    })
                    .toList();
        }

        return ResponseEntity.ok(ApiResponse.of(loanResponses(loans, membersById)));
    }

    /**
     * Aggregate loan-portfolio figures for the Reports screen. Enriches each
     * loan the same way the loan list does and sums the results, so Reports no
     * longer needs to pull every loan to the client to compute these totals.
     */
    @GetMapping("/follow-up")
    @Transactional(readOnly = true)
    ResponseEntity<?> loanFollowUp(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "loans:view")) return authService.permissionRequired("loans:view");
        String tenantId = session.user().getTenantId();
        if (tenantId == null) return tenantAccessDenied();
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Africa/Kampala"));
        var branches = branchScope(session, tenantId);
        var loans = branches.isEmpty() ? loanRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)
                : loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branches);
        var openLoans = loans.stream()
                .filter(loan -> loan.getDisbursedAt() != null && loan.getBalance().signum() > 0
                        && OPEN_LOAN_STATUSES.contains(loan.getStatus()))
                .toList();
        var rows = loanResponses(openLoans).stream()
                .map(loan -> followUp(loan, today))
                .sorted(Comparator.comparing(LoanFollowUp::overdue).reversed()
                        .thenComparing(row -> row.loan().nextDueDate(), Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return ResponseEntity.ok(ApiResponse.of(rows));
    }

    static LoanFollowUp followUp(LoanResponse loan, LocalDate today) {
        boolean overdue = zeroIfNull(loan.arrearsAmount()).signum() > 0
                || (loan.nextDueDate() != null && loan.nextDueDate().isBefore(today));
        boolean dueSoon = !overdue && loan.nextDueDate() != null && !loan.nextDueDate().isAfter(today.plusDays(7));
        boolean partiallyPaid = zeroIfNull(loan.repaymentTotal()).signum() > 0 && loan.balance().signum() > 0;
        return new LoanFollowUp(loan, overdue, dueSoon, partiallyPaid);
    }

    @GetMapping("/repayment-receipts")
    @Transactional(readOnly = true)
    ResponseEntity<?> loanRepaymentReceipts(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "reference") String reference) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "loans:view")) return authService.permissionRequired("loans:view");
        String tenantId = session.user().getTenantId();
        if (tenantId == null) return tenantAccessDenied();
        if (reference.isBlank() || reference.trim().length() > 96) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_RECEIPT_REFERENCE", "Enter a receipt reference."));
        }
        var rows = repaymentRepository.findByTenantIdAndReferenceIgnoreCaseOrderByReceivedAtDesc(tenantId, reference.trim())
                .stream()
                .filter(payment -> loanRepository.findById(payment.getLoanId())
                        .filter(loan -> tenantId.equals(loan.getTenantId()) && canAccessLoan(session, loan)).isPresent())
                .map(payment -> LoanRepaymentResponse.from(
                        payment,
                        payment.isReversal()
                                ? null
                                : repaymentRepository.findByOriginalRepaymentId(payment.getId()).orElse(null)))
                .toList();
        return ResponseEntity.ok(ApiResponse.of(rows));
    }

    record LoanFollowUp(LoanResponse loan, boolean overdue, boolean dueSoon, boolean partiallyPaid) {}

    @GetMapping("/portfolio-summary")
    ResponseEntity<?> loanPortfolioSummary(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        List<String> branchScope = branchScope(currentSession, tenantId);

        List<Loan> loans = platformAll
                ? loanRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : (!branchScope.isEmpty()
                        ? loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope)
                        : loanRepository.findByTenantIdOrderByCreatedAtDesc(tenantId));

        int openCount = 0;
        int arrearsCount = 0;
        BigDecimal disbursedOpen = BigDecimal.ZERO;
        BigDecimal outstandingOpen = BigDecimal.ZERO;
        BigDecimal arrearsAmount = BigDecimal.ZERO;
        BigDecimal interestTotal = BigDecimal.ZERO;
        for (LoanResponse r : loanResponses(loans)) {
            boolean open = OPEN_LOAN_STATUSES.contains(r.status());
            if (open) {
                openCount++;
                disbursedOpen = disbursedOpen.add(zeroIfNull(r.amount()));
                outstandingOpen = outstandingOpen.add(zeroIfNull(r.balance()));
                boolean inArrears = zeroIfNull(r.arrearsAmount()).compareTo(BigDecimal.ZERO) > 0
                        || r.arrearsInstallments() > 0;
                if (inArrears) {
                    arrearsCount++;
                    arrearsAmount = arrearsAmount.add(zeroIfNull(r.arrearsAmount()));
                }
            }
            if (!"rejected".equals(r.status()) && !"cancelled".equals(r.status())) {
                interestTotal = interestTotal.add(zeroIfNull(r.interestAmount()));
            }
        }

        LoanPortfolioSummaryResponse data = new LoanPortfolioSummaryResponse(
                openCount, disbursedOpen, outstandingOpen, arrearsCount, arrearsAmount, interestTotal);
        return ResponseEntity.ok(ApiResponse.of(data));
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @PostMapping
    @Transactional
    ResponseEntity<?> createLoan(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateLoanRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isTreasurer(currentSession.user()) && !authService.isChairperson(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "LOAN_CAPTURE_OFFICIAL_REQUIRED", "Only the Treasurer or Chairperson can record a signed paid loan form."));
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        Member member = memberRepository.lockWithdrawalMember(body.memberId().trim(), tenantId)
                .filter(candidate -> candidate.getTenantId().equals(tenantId))
                .orElse(null);
        if (member == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER", "Member does not exist for this tenant."));
        }
        if (!"active".equals(member.getStatus())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MEMBER_NOT_ACTIVE", "Only active members can apply for loans."));
        }
        if (!canAccessMemberBranch(currentSession, tenantId, member)) {
            return branchAccessDenied();
        }
        // Validate the payload (product, amount, repayment period) before applying business-state rules so
        // callers receive the most specific error for malformed requests rather than a generic conflict.
        var selectedProduct = loanProductCatalog.resolveActiveLoanProduct(tenantId, body.product()).orElse(null);
        if (selectedProduct == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_LOAN_PRODUCT", "Unsupported loan product."));
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_LOAN_AMOUNT", "Loan amount must be greater than zero."));
        }
        if (body.repaymentMonths() == null || body.repaymentMonths() < 1 || body.repaymentMonths() > 60) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_REPAYMENT_PERIOD", "Repayment period must be between 1 and 60 months."));
        }
        // A member may only carry one uncleared loan at a time; require the existing balance to be settled
        // (or topped up) before a new application is accepted.
        List<Loan> unclearedLoans = loanRepository.findByTenantIdAndMemberIdOrderByCreatedAtAsc(tenantId, member.getId())
                .stream()
                .filter(loan -> loan.getBalance().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        if (!unclearedLoans.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "UNCLEARED_LOAN_EXISTS", "Member has an uncleared loan. Top up the existing loan instead."));
        }
        BigDecimal chargeFee = saccoSettingsService.loanDefaultCharge(tenantId);
        if (body.chargeFee() != null && chargeFee.compareTo(body.chargeFee()) != 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                    "LOAN_CHARGE_CHANGED", "The Chairperson's default loan charge differs from the submitted amount. Refresh the loan form."));
        }
        BigDecimal interestRate = body.interestRate() == null
                ? saccoSettingsService.loanInterestRateForTenant(tenantId).setScale(4, RoundingMode.HALF_UP)
                : body.interestRate().setScale(4, RoundingMode.HALF_UP);
        if (interestRate != null) {
            if (body.interestRate() != null && !authService.hasPermission(currentSession.user(), "loans:terms")) {
                return authService.permissionRequired("loans:terms");
            }
            if (interestRate.compareTo(BigDecimal.ZERO) < 0 || interestRate.compareTo(BigDecimal.valueOf(100)) > 0) {
                return ResponseEntity.badRequest()
                        .body(ApiErrorResponse.of(400, "INVALID_INTEREST_RATE", "Interest rate must be between 0 and 100 percent."));
            }
        }
        String applicationSource = "staff_recorded_paid_form";
        String signedFormReference = body.signedFormReference() == null ? "" : body.signedFormReference().trim();
        String signedFormFileName = body.signedFormFileName() == null ? "" : body.signedFormFileName().trim();
        if (signedFormReference.isBlank() || signedFormReference.length() > 128) {
            return loanCaptureError("SIGNED_FORM_REQUIRED", "Enter the signed form reference (up to 128 characters).");
        }
        LocalDate paidOn = body.signedDisbursementOn();
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Africa/Kampala"));
        if (paidOn == null || paidOn.isAfter(today)) {
            return loanCaptureError("INVALID_SIGNED_DISBURSEMENT_DATE", "Enter the actual date shown on the paid and signed form.");
        }
        if (!Boolean.TRUE.equals(body.treasurerConfirmedEligibility())) {
            return loanCaptureError("TREASURER_CONFIRMATION_REQUIRED", "Confirm the Treasurer signed the eligibility check.");
        }
        String signer = normalizedOrDefault(body.paperSignerOffice(), "");
        var chairperson = officialAssignmentRepository.findByTenantIdAndOffice(tenantId, SaccoOfficialAssignment.CHAIRPERSON);
        boolean chairpersonBorrower = chairperson.map(office -> office.getMemberId().equals(member.getId())).orElse(false);
        if (chairperson.isEmpty() || !validPaidFormSigner(chairpersonBorrower, signer)) {
            return loanCaptureError("INVALID_PAPER_APPROVER", "Use the Chairperson signature, or the Secretary or Vice Chairperson for the Chairperson's own loan.");
        }
        var signingOfficial = officialAssignmentRepository.findByTenantIdAndOffice(tenantId, signer).orElse(null);
        if (signingOfficial == null || signingOfficial.getMemberId().equals(member.getId())) {
            return loanCaptureError("INVALID_PAPER_APPROVER", "The signer must be an assigned official other than the borrower.");
        }
        var signerMember = memberRepository.findById(signingOfficial.getMemberId())
                .filter(candidate -> tenantId.equals(candidate.getTenantId())).orElse(null);
        if (signerMember == null) return loanCaptureError("INVALID_PAPER_APPROVER", "The selected signer could not be found.");
        String channel = normalizedOrDefault(body.paidChannel(), "cash");
        if (!Set.of("cash", "bank", "mobile_money").contains(channel)) {
            return loanCaptureError("INVALID_PAYOUT_CHANNEL", "Select the channel used to pay the loan.");
        }
        Instant postingDate = paidOn.atStartOfDay(ZoneOffset.UTC).toInstant();
        if (periodService.isClosed(tenantId, postingDate)) return accountingPeriodClosed(postingDate);
        if (loanRepository.existsByTenantIdAndApplicationSourceAndSignedFormReferenceIgnoreCase(
                tenantId, applicationSource, signedFormReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "SIGNED_FORM_ALREADY_RECORDED", "This signed form reference is already recorded."));
        }
        var creditPolicy = saccoSettingsService.loanCreditPolicyForTenant(tenantId);
        int affordabilityScore = dsr(amount, member.getSavingsBalance());
        if (affordabilityScore > creditPolicy.maxDsrPercent()) {
            return loanCaptureError("LOAN_DSR_EXCEEDED", "The loan exceeds the SACCO affordability limit.");
        }
        Loan loan = Loan.submitted("loan_" + UUID.randomUUID(), tenantId, member.getId(), selectedProduct.name(),
                amount, interestRate, chargeFee, affordabilityScore, body.repaymentMonths(),
                body.purpose() == null ? "" : body.purpose().trim(), "staff", null);
        loan.applyInterestMethod(creditPolicy.interestMethod());

        List<String> guarantorMemberIds = body.guarantorMemberIds() == null
                ? List.of()
                : body.guarantorMemberIds().stream()
                        .map(value -> value == null ? "" : value.trim())
                        .filter(value -> !value.isBlank())
                        .toList();
        if (new HashSet<>(guarantorMemberIds).size() != guarantorMemberIds.size()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "DUPLICATE_GUARANTOR", "Select each guarantor only once."));
        }

        BigDecimal totalPayable = LoanCoverage.requiredAmount(loan);
        BigDecimal coverShortfall = LoanCoverage.shortfall(
                totalPayable, member.getAvailableSavings(), BigDecimal.ZERO);
        if (coverShortfall.signum() == 0 && !guarantorMemberIds.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "GUARANTOR_NOT_REQUIRED",
                            "Remove guarantors because the member's savings cover the loan, interest and charges."));
        }
        if (coverShortfall.signum() > 0 && guarantorMemberIds.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "GUARANTOR_REQUIRED",
                            "Select guarantors to cover " + coverShortfall.toPlainString()
                                    + ". Interest and charges are included."));
        }
        if (!guarantorMemberIds.isEmpty() && signedFormReference.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "GUARANTOR_SIGNATURE_REFERENCE_REQUIRED",
                            "Enter the signed loan form reference confirming all guarantor signatures."));
        }

        List<Member> guarantorMembers = new ArrayList<>();
        List<BigDecimal> guarantorCapacities = new ArrayList<>();
        for (String guarantorMemberId : guarantorMemberIds) {
            Member guarantor = memberRepository.findById(guarantorMemberId)
                    .filter(candidate -> candidate.getTenantId().equals(tenantId))
                    .orElse(null);
            if (guarantor == null) {
                return ResponseEntity.badRequest()
                        .body(ApiErrorResponse.of(400, "INVALID_GUARANTOR", "A selected guarantor does not exist for this SACCO."));
            }
            if (!"active".equals(guarantor.getStatus())) {
                return ResponseEntity.badRequest()
                        .body(ApiErrorResponse.of(400, "GUARANTOR_NOT_ACTIVE", guarantor.getFullName() + " is not an active member."));
            }
            if (guarantor.getId().equals(member.getId())) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "BORROWER_CANNOT_GUARANTEE", "A borrower cannot guarantee their own loan."));
            }
            if (!canAccessMemberBranch(currentSession, tenantId, guarantor)) {
                return branchAccessDenied();
            }
            guarantorMembers.add(guarantor);
            BigDecimal capacity = guaranteeCapacity(guarantor, null);
            if (capacity.signum() == 0) {
                return ResponseEntity.badRequest()
                        .body(ApiErrorResponse.of(400, "GUARANTEE_CAPACITY_EXCEEDED",
                                guarantor.getFullName() + " has no available guarantee capacity."));
            }
            guarantorCapacities.add(capacity);
        }
        LoanCoverage.Allocation guarantorAllocation = LoanCoverage.allocate(coverShortfall, guarantorCapacities);
        if (guarantorAllocation.remainingShortfall().signum() > 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "GUARANTOR_COVER_INSUFFICIENT",
                            "Selected guarantors are short by "
                                    + guarantorAllocation.remainingShortfall().toPlainString()
                                    + ". Interest and charges are included."));
        }
        if (guarantorAllocation.amounts().stream().anyMatch(value -> value.signum() == 0)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "EXCESS_GUARANTORS",
                            "Remove guarantors that are not needed to cover the remaining loan shortfall."));
        }

        String actor = currentSession.user().getId();
        loan.recordApplicationEvidence(applicationSource, signedFormReference,
                body.signedFormReceivedAt() == null ? today : body.signedFormReceivedAt(), signedFormFileName, actor);
        loan.recordPaperApproval(SaccoOfficialAssignment.CHAIRPERSON.equals(signer),
                SaccoOfficialAssignment.VICE_CHAIRPERSON.equals(signer), SaccoOfficialAssignment.SECRETARY.equals(signer),
                true, false, signedFormReference, signerMember.getFullName(), actor);
        loan.setDisbursementChannel(channel);
        loan.recordDisbursed(actor, postingDate);
        if (guarantorMembers.isEmpty()) {
            member.placeSavingsHold(loan.getBalance());
            loan.setSecuredHoldAmount(loan.getBalance());
        }
        loan = loanRepository.save(loan);
        createRepaymentSchedule(loan);
        if ("cash".equals(channel)) {
            treasuryCashPostingService.recordPaidLoanForm(tenantId, member.getId(), loan.getAmount(),
                    loan.getId(), paidOn, currentSession.user(), request.getRemoteAddr());
        }

        int acceptedGuarantorCount = 0;
        for (int index = 0; index < guarantorMembers.size(); index++) {
            BigDecimal guaranteedAmount = guarantorAllocation.amounts().get(index);
            if (guaranteedAmount.signum() == 0) continue;
            Member guarantorMember = guarantorMembers.get(index);
            LoanGuarantor guarantor = new LoanGuarantor(
                    "guarantor_" + UUID.randomUUID(),
                    tenantId,
                    loan.getId(),
                    guarantorMember.getId(),
                    guaranteedAmount,
                    currentSession.user().getId());
            guarantor.decide("accepted");
            guarantor.markSigned(signedFormReference, currentSession.user().getId());
            LoanGuarantor savedGuarantor = guarantorRepository.save(guarantor);
            acceptedGuarantorCount++;
            auditService.record(
                    tenantId,
                    currentSession.user(),
                    "Recorded signed loan guarantor " + guarantorMember.getMembershipNo(),
                    "loan_guarantor",
                    savedGuarantor.getId(),
                    request.getRemoteAddr());
            notificationService.notifyGuarantorRecorded(guarantorMember, member, loan.getId(), guaranteedAmount);
        }
        loan.refreshGuarantors(acceptedGuarantorCount);
        loan = loanRepository.save(loan);

        auditService.record(
                tenantId,
                currentSession.user(),
                "Recorded signed paid loan form " + signedFormReference + " for " + member.getMembershipNo(),
                "loan",
                loan.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(loanResponse(loan)));
    }

    static boolean validPaidFormSigner(boolean chairpersonBorrower, String signer) {
        return chairpersonBorrower
                ? Set.of(SaccoOfficialAssignment.SECRETARY, SaccoOfficialAssignment.VICE_CHAIRPERSON).contains(signer)
                : SaccoOfficialAssignment.CHAIRPERSON.equals(signer);
    }

    private static ResponseEntity<ApiErrorResponse> loanCaptureError(String code, String message) {
        return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, code, message));
    }

    @GetMapping("/import-template")
    ResponseEntity<?> loanImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")
                && !authService.hasPermission(currentSession.user(), "loans:approve")) {
            return authService.permissionRequired("loans:create or loans:approve");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Member sampleMember = memberRepository.findFirstByTenantIdOrderByMembershipNoAsc(tenantId).orElse(null);
        String sampleProduct = loanProductCatalog.activeLoanProducts(tenantId).stream()
                .findFirst().map(LoanProductCatalog.LoanProductOption::name).orElse("General Loan");
        LoanImportRow sample = new LoanImportRow(
                sampleMember == null ? "" : sampleMember.getMembershipNo(),
                sampleProduct,
                "1000000",
                "750000",
                "12",
                "9",
                "83334",
                LocalDate.now().minusMonths(3).toString(),
                "active",
                "Migrated pilot loan book");
        List<LoanImportRow> sampleRows = List.of(sample);

        return ResponseEntity.ok(ApiResponse.of(new LoanImportTemplateResponse(
                tenantId,
                "loan-book-import-template-" + tenantId + ".csv",
                "text/csv",
                LOAN_IMPORT_HEADERS,
                sampleRows,
                loanImportCsvTemplate(sampleRows))));
    }

    @PostMapping("/import")
    @Transactional
    ResponseEntity<?> importLoans(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody LoanImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:approve")) {
            return authService.permissionRequired("loans:approve");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        List<LoanImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<LoanImportError> errors = validateLoanImportRows(tenantId, rows);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            for (int i = 0; i < rows.size(); i++) {
                Member member = rows.get(i).membershipNo() == null ? null
                        : memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, rows.get(i).membershipNo().trim()).orElse(null);
                if (member != null && !branchScope.contains(member.getBranchId())) {
                    errors.add(new LoanImportError(i + 1, "membershipNo", "BRANCH_ACCESS_DENIED", "Member is outside the user's assigned branch scope."));
                }
            }
        }
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new LoanImportResult(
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
            return ResponseEntity.ok(ApiResponse.of(new LoanImportResult(
                    tenantId,
                    true,
                    true,
                    rows.size(),
                    0,
                    0,
                    List.of(),
                    List.of())));
        }

        List<Loan> createdLoans = new ArrayList<>();
        for (LoanImportRow row : rows) {
            Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim())
                    .orElseThrow();
            BigDecimal originalAmount = amount(row.originalAmount());
            BigDecimal outstandingBalance = amount(row.outstandingBalance());
            Loan loan = loanRepository.save(Loan.importedBookLoan(
                    "loan_" + UUID.randomUUID(),
                    tenantId,
                    member.getId(),
                    loanProductCatalog.resolveActiveLoanProduct(tenantId, row.product()).orElseThrow().name(),
                    originalAmount,
                    outstandingBalance,
                    dsr(originalAmount, member.getSavingsBalance()),
                    integer(row.repaymentMonths()),
                    blankToDefault(row.purpose()),
                    currentSession.user().getId(),
                    loanDisbursedAt(row)));
            createdLoans.add(loan);
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported " + createdLoans.size() + " loan book records",
                "loan_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new LoanImportResult(
                tenantId,
                false,
                true,
                rows.size(),
                createdLoans.size(),
                0,
                List.of(),
                createdLoans.stream().map(this::loanResponse).toList())));
    }

    @GetMapping("/repayments/import-template")
    ResponseEntity<?> repaymentImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:create");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Loan sampleLoan = loanRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().findFirst().orElse(null);
        String membershipNo = sampleLoan == null
                ? ""
                : memberRepository.findById(sampleLoan.getMemberId()).map(Member::getMembershipNo).orElse("");
        RepaymentImportRow sample = new RepaymentImportRow(
                membershipNo,
                sampleLoan == null ? "Development Loan" : sampleLoan.getProduct(),
                sampleLoan == null || sampleLoan.getDisbursedAt() == null
                        ? LocalDate.now().minusMonths(2).toString()
                        : sampleLoan.getDisbursedAt().atZone(ZoneOffset.UTC).toLocalDate().toString(),
                "100000",
                "bank",
                "LR-MIG-001",
                LocalDate.now().minusMonths(1).toString(),
                "Historical repayment from pilot loan book");
        List<RepaymentImportRow> sampleRows = List.of(sample);

        return ResponseEntity.ok(ApiResponse.of(new RepaymentImportTemplateResponse(
                tenantId,
                "loan-repayments-import-template-" + tenantId + ".csv",
                "text/csv",
                REPAYMENT_IMPORT_HEADERS,
                sampleRows,
                repaymentImportCsvTemplate(sampleRows))));
    }

    @PostMapping("/repayments/import")
    @Transactional
    ResponseEntity<?> importRepayments(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody RepaymentImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:approve")) {
            return authService.permissionRequired("loans:approve");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        List<RepaymentImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<RepaymentImportError> errors = validateRepaymentImportRows(tenantId, rows);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            for (int i = 0; i < rows.size(); i++) {
                Member member = rows.get(i).membershipNo() == null ? null
                        : memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, rows.get(i).membershipNo().trim()).orElse(null);
                if (member != null && !branchScope.contains(member.getBranchId())) {
                    errors.add(new RepaymentImportError(i + 1, "membershipNo", "BRANCH_ACCESS_DENIED", "Member is outside the user's assigned branch scope."));
                }
            }
        }
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new RepaymentImportResult(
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
            return ResponseEntity.ok(ApiResponse.of(new RepaymentImportResult(
                    tenantId,
                    true,
                    true,
                    rows.size(),
                    0,
                    0,
                    List.of(),
                    List.of())));
        }

        List<LoanRepayment> createdRepayments = new ArrayList<>();
        for (RepaymentImportRow row : rows) {
            Loan loan = loanForRepaymentImport(tenantId, row).loan();
            createdRepayments.add(repaymentRepository.save(LoanRepayment.imported(
                    "repayment_" + UUID.randomUUID(),
                    tenantId,
                    loan.getId(),
                    loan.getMemberId(),
                    amount(row.amount()),
                    normalizedOrDefault(row.channel(), "bank"),
                    row.reference().trim(),
                    blankToDefault(row.narration()),
                    currentSession.user().getId(),
                    repaymentReceivedAt(row))));
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported " + createdRepayments.size() + " loan repayment history records",
                "loan_repayment_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new RepaymentImportResult(
                tenantId,
                false,
                true,
                rows.size(),
                createdRepayments.size(),
                0,
                List.of(),
                createdRepayments.stream().map(LoanRepaymentResponse::from).toList())));
    }

    @PatchMapping("/{loanId}/status")
    @Transactional
    ResponseEntity<?> updateLoanStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody UpdateLoanStatusRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String status = body.status().trim();
        if (!DECISION_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_LOAN_STATUS", "Loans can only be approved or rejected from this endpoint."));
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (isSelfDecision(currentSession, loan.getMemberId())) {
                        return conflictOfInterest("decide");
                    }
                    if (!canDecideLoan(currentSession, loan)) {
                        return authService.permissionRequired("loans:approve");
                    }
                    return decideLoan(loan, status, body.reason(), body.resolutionReference(), body, currentSession, request);
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/{loanId}/guarantors")
    ResponseEntity<?> listGuarantors(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loanId)
                            .stream()
                            .map(LoanGuarantorResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/guarantor-requests")
    ResponseEntity<?> listTenantGuarantorRequests(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        List<LoanGuarantor> requests = guarantorRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            java.util.Set<String> scopedLoanIds = new java.util.HashSet<>(
                    loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope).stream().map(Loan::getId).toList());
            requests = requests.stream().filter(item -> scopedLoanIds.contains(item.getLoanId())).toList();
        }

        List<LoanGuarantorResponse> data = requests.stream().map(request -> {
            Loan loan = loanRepository.findById(request.getLoanId()).orElse(null);
            Member member = memberRepository.findById(request.getMemberId()).orElse(null);
            BigDecimal capacity = member == null ? BigDecimal.ZERO : guaranteeCapacity(member, request.getId());
            BigDecimal ceiling = member == null ? BigDecimal.ZERO : guaranteeCeiling(member);
            BigDecimal committed = member == null ? BigDecimal.ZERO : committedGuarantees(member, request.getId());
            return LoanGuarantorResponse.from(request, loan, capacity, ceiling, committed);
        }).toList();
        return ResponseEntity.ok(ApiResponse.of(data));
    }

    /**
     * A single member's loan standing (savings/shares/welfare, own open-loan
     * balance, guarantee commitments and capacity), so the loan form can assess
     * a picked borrower or guarantor without loading every member and loan.
     */
    @GetMapping("/member-exposure/{memberId}")
    ResponseEntity<?> memberLoanExposure(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String memberId,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Member member = memberRepository.findById(memberId == null ? "" : memberId.trim())
                .filter(candidate -> candidate.getTenantId().equals(tenantId))
                .orElse(null);
        if (member == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER", "Member does not exist for this tenant."));
        }
        if (!canAccessMemberBranch(currentSession, tenantId, member)) {
            return branchAccessDenied();
        }

        return ResponseEntity.ok(ApiResponse.of(memberLoanExposureData(tenantId, member)));
    }

    @GetMapping("/member-candidates")
    ResponseEntity<?> memberCandidates(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "guarantorOnly", defaultValue = "false") boolean guarantorOnly,
            @RequestParam(name = "excludeMemberId", required = false) String excludeMemberId,
            @RequestParam(name = "page", defaultValue = "0") Integer page,
            @RequestParam(name = "size", defaultValue = "20") Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        List<String> scopedBranches = branchScope(currentSession, tenantId);
        boolean branchScoped = !scopedBranches.isEmpty();
        List<String> queryBranches = branchScoped ? scopedBranches : List.of("");
        Pageable pageable = PageParams.toPageable(page, size, Sort.by("membershipNo").ascending());
        Page<Member> candidates = memberRepository.findLoanCandidates(
                tenantId,
                branchScoped,
                queryBranches,
                guarantorOnly,
                excludeMemberId == null ? "" : excludeMemberId.trim(),
                search == null ? "" : search.trim(),
                pageable);
        List<MemberLoanExposureResponse> data = candidates.getContent().stream()
                .map(member -> memberLoanExposureData(tenantId, member))
                .toList();
        return ResponseEntity.ok(PagedResponse.of(
                data,
                candidates.getNumber(),
                candidates.getSize(),
                candidates.getTotalElements(),
                candidates.getTotalPages()));
    }

    private MemberLoanExposureResponse memberLoanExposureData(String tenantId, Member member) {
        List<Loan> memberLoans = loanRepository.findByTenantIdAndMemberIdOrderByCreatedAtAsc(tenantId, member.getId());
        List<Loan> openLoans = memberLoans.stream()
                .filter(loan -> OPEN_LOAN_STATUSES.contains(loan.getStatus()))
                .toList();
        BigDecimal openLoanBalance = openLoans.stream()
                .map(Loan::getBalance)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // Top-up target follows createLoan's uncleared-loan rule (any loan still
        // carrying a balance), so the form offers a top-up in exactly the cases
        // where creating a fresh loan would be rejected.
        Loan topUpTarget = memberLoans.stream()
                .filter(loan -> loan.getBalance() != null
                        && loan.getBalance().compareTo(BigDecimal.ZERO) > 0)
                .findFirst()
                .orElse(null);

        List<LoanGuarantor> activeGuarantees = guarantorRepository
                .findByMemberIdOrderByCreatedAtDesc(member.getId())
                .stream()
                .filter(request -> !GUARANTEE_INACTIVE_STATUSES.contains(request.getStatus()))
                .toList();
        BigDecimal guaranteedLoanBalance = BigDecimal.ZERO;
        List<String> guaranteeLabels = new ArrayList<>();
        for (LoanGuarantor guarantee : activeGuarantees) {
            Loan guaranteedLoan = loanRepository.findById(guarantee.getLoanId()).orElse(null);
            BigDecimal balance = guaranteedLoan != null && guaranteedLoan.getBalance() != null
                    ? guaranteedLoan.getBalance()
                    : (guarantee.getGuaranteedAmount() == null ? BigDecimal.ZERO : guarantee.getGuaranteedAmount());
            guaranteedLoanBalance = guaranteedLoanBalance.add(balance);
            String borrowerName = guaranteedLoan == null
                    ? guarantee.getLoanId()
                    : memberRepository.findById(guaranteedLoan.getMemberId())
                            .map(Member::getFullName)
                            .orElse(guaranteedLoan.getMemberId());
            String product = guaranteedLoan == null ? "loan" : guaranteedLoan.getProduct();
            guaranteeLabels.add("Guaranteed: " + borrowerName + " - " + product + " - " + balance.toPlainString());
        }

        BigDecimal ceiling = guaranteeCeiling(member);
        BigDecimal committed = committedGuarantees(member, null);
        BigDecimal capacity = guaranteeCapacity(member, null);

        MemberLoanExposureResponse data = new MemberLoanExposureResponse(
                member.getId(),
                member.getFullName(),
                member.getMembershipNo(),
                member.getStatus(),
                member.getSavingsBalance(),
                member.getSharesBalance(),
                member.getWelfareBalance(),
                openLoans.size(),
                openLoanBalance,
                guaranteedLoanBalance,
                ceiling,
                committed,
                capacity,
                guaranteeLabels,
                topUpTarget == null ? null : LoanResponse.from(topUpTarget));
        return data;
    }

    @PostMapping("/{loanId}/guarantors")
    @Transactional
    ResponseEntity<?> createGuarantor(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody CreateGuarantorRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:create");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> createGuarantor(loan, body, currentSession, request))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PatchMapping("/{loanId}/guarantors/{guarantorId}/signature")
    @Transactional
    ResponseEntity<?> markGuarantorSigned(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @PathVariable String guarantorId,
            @RequestBody GuarantorSignatureRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:create");
        }
        Loan loan = loanRepository.findById(loanId).orElse(null);
        if (loan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found."));
        }
        if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
        LoanGuarantor guarantor = guarantorRepository.findById(guarantorId)
                .filter(item -> item.getLoanId().equals(loan.getId()))
                .orElse(null);
        if (guarantor == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "GUARANTOR_REQUEST_NOT_FOUND", "Guarantor request not found."));
        }
        if (!Set.of("pending", "accepted").contains(guarantor.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "GUARANTOR_NOT_SIGNABLE", "Only pending or accepted guarantor requests can have signed consent confirmed."));
        }
        String reference = body == null || body.signatureReference() == null ? "" : body.signatureReference().trim();
        if (reference.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "SIGNATURE_REFERENCE_REQUIRED", "Enter the signed form page, file or witness reference."));
        }
        if ("pending".equals(guarantor.getStatus())) {
            guarantor.decide("accepted");
        }
        guarantor.markSigned(reference, currentSession.user().getId());
        LoanGuarantor saved = guarantorRepository.save(guarantor);
        loan.refreshGuarantors((int) guarantorRepository.countByLoanIdAndStatus(loan.getId(), "accepted"));
        loanRepository.save(loan);
        auditService.record(
                loan.getTenantId(),
                currentSession.user(),
                "Confirmed guarantor physical signature",
                "loan_guarantor",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(LoanGuarantorResponse.from(saved)));
    }

    @PostMapping("/{loanId}/disburse")
    @Transactional
    ResponseEntity<?> disburseLoan(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @RequestBody(required = false) DisbursementRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:disburse")) {
            return authService.permissionRequired("loans:disburse");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    if (!"approved".equals(loan.getStatus())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "LOAN_NOT_APPROVED", "A loan must be approved before disbursement."));
                    }
                    if (isSelfDecision(currentSession, loan.getMemberId())) return conflictOfInterest("disburse");
                    String actorId = currentSession.user().getId();

                    // Maker: first officer initiates the payout; the money does not move yet.
                    if (loan.getDisbursementInitiatedByUserId() == null) {
                        String channel = body == null || body.channel() == null || body.channel().isBlank()
                                ? "cash" : body.channel().trim().toLowerCase(Locale.ROOT);
                        if (!Set.of("cash", "bank", "mobile_money").contains(channel)) {
                            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_PAYOUT_CHANNEL",
                                    "Payout channel must be cash, bank or mobile_money."));
                        }
                        if (!"cash".equals(channel) && !externalLoanPayoutsEnabled) {
                            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiErrorResponse.of(503,
                                    "EXTERNAL_LOAN_PAYOUTS_DISABLED",
                                    "Bank and mobile money loan payouts remain disabled until a certified provider is configured."));
                        }
                        String destination = body == null || body.destinationReference() == null
                                ? "" : body.destinationReference().trim();
                        if (!"cash".equals(channel) && destination.isBlank()) {
                            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "PAYOUT_DESTINATION_REQUIRED",
                                    "Enter the verified bank or mobile money destination reference."));
                        }
                        String idempotencyKey = body == null || body.idempotencyKey() == null || body.idempotencyKey().isBlank()
                                ? "loan-payout-" + loan.getId() : body.idempotencyKey().trim();
                        if (payoutRepository.existsByTenantIdAndIdempotencyKey(loan.getTenantId(), idempotencyKey)) {
                            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                                    "DUPLICATE_PAYOUT_REQUEST", "This payout request has already been initiated."));
                        }
                        payoutRepository.save(new LoanPayoutRequest(
                                "loan_payout_" + UUID.randomUUID(), loan.getTenantId(), loan.getId(), loan.getAmount(),
                                channel, destination, idempotencyKey, actorId));
                        loan.setDisbursementChannel(channel);
                        loan.initiateDisbursement(actorId);
                        Loan initiated = loanRepository.save(loan);
                        auditService.record(
                                initiated.getTenantId(),
                                currentSession.user(),
                                "Initiated loan disbursement (awaiting second officer)",
                                "loan",
                                initiated.getId(),
                                request.getRemoteAddr());
                        return ResponseEntity.ok(ApiResponse.of(loanResponse(initiated)));
                    }
                    // Checker must be a different officer.
                    if (loan.getDisbursementInitiatedByUserId().equals(actorId)) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "DISBURSEMENT_CHECKER_REQUIRED",
                                        "Disbursement was initiated by you; a second, different officer must confirm it."));
                    }

                    LoanPayoutRequest payout = payoutRepository.findByLoanId(loan.getId()).orElse(null);
                    if (payout == null) {
                        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                                "PAYOUT_REQUEST_MISSING", "The maker payout record is missing; cancel and re-initiate disbursement."));
                    }
                    String providerReference = body == null || body.providerReference() == null
                            ? "" : body.providerReference().trim();
                    if (!"cash".equals(payout.getChannel()) && providerReference.isBlank()) {
                        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                                "PROVIDER_CONFIRMATION_REQUIRED",
                                "A verified provider transaction reference is required before external payout confirmation."));
                    }

                    Instant postingDate = Instant.now();
                    if (periodService.isClosed(loan.getTenantId(), postingDate)) {
                        return accountingPeriodClosed(postingDate);
                    }
                    loan.disburse(actorId);
                    // Savings-secured loans (approved without a guarantor) place a collateral hold on the
                    // borrower's savings equal to the outstanding balance; it releases as they repay.
                    if (loan.getGuarantors() < 1) {
                        memberRepository.findById(loan.getMemberId()).ifPresent(borrower -> {
                            BigDecimal hold = loan.getBalance();
                            borrower.placeSavingsHold(hold);
                            loan.setSecuredHoldAmount(hold);
                            memberRepository.save(borrower);
                        });
                    }
                    Loan saved = loanRepository.save(loan);
                    payout.confirm(actorId, "cash".equals(payout.getChannel()) ? payout.getIdempotencyKey() : providerReference);
                    payoutRepository.save(payout);
                    if ("cash".equals(payout.getChannel())) {
                        treasuryCashPostingService.recordLoanDisbursement(
                                saved.getTenantId(), saved.getMemberId(), saved.getAmount(), saved.getId(),
                                currentSession.user(), request.getRemoteAddr());
                    }
                    createRepaymentSchedule(saved);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            "Disbursed loan",
                            "loan",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(loanResponse(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/{loanId}/schedule")
    ResponseEntity<?> loanSchedule(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(scheduleResponse(loan)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/{loanId}/extensions")
    ResponseEntity<?> loanExtensions(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(extensionRepository.findByLoanIdOrderByCreatedAtDesc(loanId)
                            .stream()
                            .map(LoanExtensionResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PostMapping("/{loanId}/extensions")
    @Transactional
    ResponseEntity<?> extendLoan(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody ExtendLoanRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:create");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    if (loan.getBalance().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "LOAN_ALREADY_PAID", "Paid loans cannot be extended."));
                    }
                    if (body.additionalMonths() == null || body.additionalMonths() < 1 || body.additionalMonths() > 60) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_EXTENSION_PERIOD", "Extension must be between 1 and 60 months."));
                    }
                    BigDecimal chargeFee = Money.normalize(body.chargeFee() == null ? BigDecimal.ZERO : body.chargeFee());
                    if (chargeFee.compareTo(BigDecimal.ZERO) < 0) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_CHARGE_FEE", "Charge fee cannot be negative."));
                    }

                    LoanExtension extension = extensionRepository.save(new LoanExtension(
                            "loan_ext_" + UUID.randomUUID(),
                            loan.getTenantId(),
                            loan.getId(),
                            body.additionalMonths(),
                            chargeFee,
                            body.reason() == null ? "" : body.reason().trim(),
                            body.requestedByMember() == null || body.requestedByMember(),
                            currentSession.user().getId()));
                    loan.extendTerm(body.additionalMonths(), chargeFee);
                    Loan saved = loanRepository.save(loan);
                    scheduleRepository.deleteByLoanId(saved.getId());
                    createRepaymentSchedule(saved);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            "Recorded loan extension request",
                            "loan_extension",
                            extension.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(loanResponse(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PostMapping("/{loanId}/top-ups")
    @Transactional
    ResponseEntity<?> topUpLoan(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody TopUpLoanRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:create")) {
            return authService.permissionRequired("loans:create");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    if (loan.getBalance().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "LOAN_ALREADY_PAID", "Paid loans cannot be topped up."));
                    }
                    BigDecimal amount = Money.normalize(body.amount());
                    if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_TOP_UP_AMOUNT", "Top-up amount must be greater than zero."));
                    }
                    if (body.repaymentMonths() == null || body.repaymentMonths() < 1 || body.repaymentMonths() > 60) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_REPAYMENT_PERIOD", "Restructured repayment period must be between 1 and 60 months."));
                    }
                    BigDecimal interestRate = body.interestRate() == null ? loan.getInterestRate() : body.interestRate().setScale(4, RoundingMode.HALF_UP);
                    if (body.interestRate() != null && !authService.hasPermission(currentSession.user(), "loans:terms")) {
                        return authService.permissionRequired("loans:terms");
                    }
                    if (interestRate.compareTo(BigDecimal.ZERO) < 0 || interestRate.compareTo(BigDecimal.valueOf(100)) > 0) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_INTEREST_RATE", "Interest rate must be between 0 and 100 percent."));
                    }
                    BigDecimal chargeFee = Money.normalize(body.chargeFee() == null ? BigDecimal.ZERO : body.chargeFee());
                    if (chargeFee.compareTo(BigDecimal.ZERO) < 0) {
                        return ResponseEntity.badRequest()
                                .body(ApiErrorResponse.of(400, "INVALID_CHARGE_FEE", "Charge fee cannot be negative."));
                    }
                    BigDecimal repaymentTotal = repaymentRepository.totalAmountByLoanId(loan.getId());
                    loan.topUp(amount, body.repaymentMonths(), interestRate, chargeFee, repaymentTotal);
                    loan.applyInterestMethod(
                            saccoSettingsService.loanCreditPolicyForTenant(loan.getTenantId()).interestMethod());
                    Loan saved = loanRepository.save(loan);
                    scheduleRepository.deleteByLoanId(saved.getId());
                    createRepaymentSchedule(saved);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            "Recorded loan top-up",
                            "loan",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(loanResponse(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/{loanId}/cover")
    ResponseEntity<?> loanCover(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(buildLoanCover(loan)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    /**
     * Releases the savings collateral hold on a savings-secured loan as it is repaid: by the repayment
     * amount normally, or the full residual once the loan is fully settled.
     */
    private BigDecimal releaseSecuredHoldForRepayment(Loan loan, BigDecimal repaymentAmount) {
        if (loan.getSecuredHoldAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal toRelease = "paid".equals(loan.getStatus()) ? loan.getSecuredHoldAmount() : repaymentAmount;
        BigDecimal released = loan.reduceSecuredHold(toRelease);
        if (released.compareTo(BigDecimal.ZERO) > 0) {
            memberRepository.findById(loan.getMemberId()).ifPresent(borrower -> {
                borrower.releaseSavingsHold(released);
                memberRepository.save(borrower);
            });
        }
        return released;
    }

    private void releaseGuaranteesIfLoanCleared(Loan loan) {
        if (!"paid".equals(loan.getStatus()) || loan.getBalance().compareTo(BigDecimal.ZERO) > 0) {
            return;
        }
        List<LoanGuarantor> acceptedGuarantors = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId())
                .stream()
                .filter(guarantor -> "accepted".equals(guarantor.getStatus()))
                .toList();
        if (acceptedGuarantors.isEmpty()) {
            return;
        }
        acceptedGuarantors.forEach(LoanGuarantor::release);
        guarantorRepository.saveAll(acceptedGuarantors);
        loan.refreshGuarantors(0);
    }

    private void restoreRepaymentSecurity(
            Loan loan,
            LoanRepayment original,
            List<LoanGuarantor> guarantors,
            boolean wasPaid) {
        boolean guarantorBacked = guarantors.stream()
                .anyMatch(guarantor -> Set.of("accepted", "released").contains(guarantor.getStatus()));
        if (wasPaid && guarantorBacked) {
            guarantors.stream()
                    .filter(guarantor -> "released".equals(guarantor.getStatus()))
                    .forEach(LoanGuarantor::reinstateAfterRepaymentReversal);
            guarantorRepository.saveAll(guarantors);
            loan.refreshGuarantors((int) guarantors.stream()
                    .filter(guarantor -> "accepted".equals(guarantor.getStatus()))
                    .count());
        }

        BigDecimal securityRelease = original.getSecurityReleaseAmount();
        if (securityRelease == null || securityRelease.compareTo(BigDecimal.ZERO) <= 0) return;
        Member borrower = memberRepository.lockWithdrawalMember(loan.getMemberId(), loan.getTenantId())
                .orElseThrow(() -> new IllegalStateException("Loan borrower no longer exists."));
        loan.restoreSecuredHold(securityRelease);
        borrower.placeSavingsHold(securityRelease);
        memberRepository.save(borrower);
    }

    private boolean repaymentSecurityHistoryMissing(LoanRepayment original) {
        return original.getSecurityReleaseAmount() == null;
    }

    private List<LoanRepaymentResponse> repaymentResponses(List<LoanRepayment> repayments) {
        Map<String, LoanRepayment> reversals = new java.util.HashMap<>();
        repayments.stream()
                .filter(LoanRepayment::isReversal)
                .forEach(reversal -> reversals.put(reversal.getOriginalRepaymentId(), reversal));
        return repayments.stream()
                .map(repayment -> LoanRepaymentResponse.from(repayment, reversals.get(repayment.getId())))
                .toList();
    }

    private String repaymentReversalReference(LoanRepayment original) {
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = ReferenceNumbers.newShortReference("LRV");
            if (!repaymentRepository.existsByTenantIdAndReferenceIgnoreCase(original.getTenantId(), candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate a unique repayment reversal reference.");
    }

    private LoanCoverResponse buildLoanCover(Loan loan) {
        Member applicant = memberRepository.findById(loan.getMemberId()).orElse(null);
        BigDecimal selfCover = applicant == null ? BigDecimal.ZERO : applicant.getAvailableSavings();
        BigDecimal totalPayable = LoanCoverage.requiredAmount(loan);
        LoanCoverResponse.ApplicantCover applicantCover = new LoanCoverResponse.ApplicantCover(
                loan.getMemberId(),
                applicant == null ? "-" : applicant.getMembershipNo(),
                applicant == null ? "-" : applicant.getFullName(),
                selfCover);

        List<LoanGuarantor> guarantors = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId());
        List<LoanCoverResponse.GuarantorCover> guarantorCovers = guarantors.stream()
                .map(item -> {
                    Member member = memberRepository.findById(item.getMemberId()).orElse(null);
                    return new LoanCoverResponse.GuarantorCover(
                            item.getId(),
                            item.getMemberId(),
                            member == null ? "-" : member.getMembershipNo(),
                            member == null ? "-" : member.getFullName(),
                            member == null ? BigDecimal.ZERO : member.getSavingsBalance(),
                            member == null ? BigDecimal.ZERO : guaranteeCapacity(member, item.getId()),
                            item.getGuaranteedAmount(),
                            item.getStatus());
                })
                .toList();

        BigDecimal acceptedPledges = guarantors.stream()
                .filter(item -> "accepted".equals(item.getStatus()))
                .filter(item -> item.getSignedAt() != null)
                .map(LoanGuarantor::getGuaranteedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCover = selfCover.add(acceptedPledges);
        BigDecimal coverRatio = totalPayable.signum() == 0
                ? BigDecimal.ZERO
                : totalCover.divide(totalPayable, 2, RoundingMode.HALF_UP);
        boolean covered = LoanCoverage.covered(totalPayable, selfCover, acceptedPledges);
        BigDecimal shortfall = LoanCoverage.shortfall(totalPayable, selfCover, acceptedPledges);

        return new LoanCoverResponse(
                loan.getId(),
                loan.getAmount(),
                totalPayable,
                applicantCover,
                guarantorCovers,
                acceptedPledges,
                totalCover,
                coverRatio,
                covered,
                shortfall);
    }

    @GetMapping("/{loanId}/appraisals")
    ResponseEntity<?> listAppraisals(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }
        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(appraisalRepository.findByLoanIdOrderByCreatedAtDesc(loanId)
                            .stream()
                            .map(LoanAppraisalResponse::from)
                            .toList()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PostMapping("/{loanId}/appraisals")
    ResponseEntity<?> createAppraisal(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody AppraisalRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:approve")) {
            return authService.permissionRequired("loans:approve");
        }
        String recommendation = body.recommendation() == null ? "" : body.recommendation().trim().toLowerCase();
        if (!Set.of("recommended", "declined").contains(recommendation)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_APPRAISAL", "Recommendation must be 'recommended' or 'declined'."));
        }
        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    if (!Set.of("submitted", "under_review").contains(loan.getStatus())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(ApiErrorResponse.of(409, "LOAN_NOT_APPRAISABLE", "Only submitted or under-review loans can be appraised."));
                    }
                    LoanAppraisal appraisal = appraisalRepository.save(LoanAppraisal.record(
                            "appraisal_" + UUID.randomUUID(),
                            loan.getTenantId(),
                            loan.getId(),
                            currentSession.user().getId(),
                            recommendation,
                            body.recommendedAmount() == null ? null : Money.normalize(body.recommendedAmount()),
                            body.recommendedTermMonths(),
                            body.notes() == null ? "" : body.notes().trim()));
                    auditService.record(
                            loan.getTenantId(),
                            currentSession.user(),
                            "Recorded loan appraisal (" + recommendation + ")",
                            "loan_appraisal",
                            appraisal.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(LoanAppraisalResponse.from(appraisal)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @GetMapping("/{loanId}/repayments")
    ResponseEntity<?> listRepayments(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "loans:view")) {
            return authService.permissionRequired("loans:view");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> {
                    if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
                    return ResponseEntity.ok(ApiResponse.of(repaymentResponses(
                            repaymentRepository.findByLoanIdOrderByReceivedAtDesc(loanId))));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PostMapping("/{loanId}/repayments")
    @Transactional
    ResponseEntity<?> createRepayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @Valid @RequestBody CreateRepaymentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "transactions:create")) {
            return authService.permissionRequired("transactions:create");
        }

        return loanRepository.findById(loanId)
                .<ResponseEntity<?>>map(loan -> createRepayment(loan, body, currentSession, request))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found.")));
    }

    @PostMapping("/{loanId}/repayments/{repaymentId}/reversal")
    @Transactional
    ResponseEntity<?> reverseRepayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @PathVariable String repaymentId,
            @Valid @RequestBody ReverseRepaymentRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.canPostSaccoFunds(currentSession.user())) {
            return authService.fundPostingOfficialRequired();
        }
        if (!authService.hasPermission(currentSession.user(), "transactions:create")) {
            return authService.permissionRequired("transactions:create");
        }
        if (!authService.hasPermission(currentSession.user(), "transactions:approve")) {
            return authService.permissionRequired("transactions:approve");
        }

        LoanRepayment original = repaymentRepository.lockById(repaymentId).orElse(null);
        if (original == null || !loanId.equals(original.getLoanId())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "REPAYMENT_NOT_FOUND", "Loan repayment not found."));
        }
        Loan loan = loanRepository.lockById(loanId).orElse(null);
        if (loan == null || !loan.getTenantId().equals(original.getTenantId())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found."));
        }
        if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
        if (isSelfDecision(currentSession, loan.getMemberId())) return conflictOfInterest("reverse a repayment on");
        if (!LoanRepayment.STATUS_POSTED.equals(original.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "REPAYMENT_REVERSAL_NOT_AVAILABLE", "Only posted loan repayments can be reversed."));
        }
        if (original.isReversal()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "REPAYMENT_REVERSAL_NOT_AVAILABLE", "A loan repayment reversal cannot itself be reversed."));
        }
        if (original.getSourceFinancialTransactionId() != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "PARENT_TRANSACTION_REVERSAL_REQUIRED",
                    "Reverse the parent financial receipt so every linked allocation is corrected together."));
        }
        if (!REPAYMENT_CHANNELS.contains(original.getChannel())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "REPAYMENT_REVERSAL_NOT_AVAILABLE",
                    "This repayment was posted by a controlled recovery workflow and must be corrected there."));
        }
        if (repaymentRepository.existsByOriginalRepaymentId(original.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "REPAYMENT_ALREADY_REVERSED", "This loan repayment already has a reversal."));
        }
        if (!Set.of("active", "paid").contains(loan.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "LOAN_STATE_BLOCKS_REPAYMENT_REVERSAL",
                    "A repayment cannot be reversed while the loan is " + loan.getStatus() + "."));
        }
        List<LoanGuarantor> guarantors = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId());
        if (repaymentSecurityHistoryMissing(original)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "REPAYMENT_SECURITY_HISTORY_MISSING",
                    "This historical repayment has no exact collateral-release record. Reconcile it before reversal."));
        }
        Instant postingDate = Instant.now();
        if (periodService.isClosed(loan.getTenantId(), postingDate)) {
            return accountingPeriodClosed(postingDate);
        }

        String reversalReference = repaymentReversalReference(original);
        if ("cash".equals(original.getChannel()) && !treasuryCashPostingService.recordCollectionReversal(
                original.getTenantId(),
                original.getMemberId(),
                original.getReference(),
                reversalReference,
                currentSession.user(),
                request.getRemoteAddr())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "CASH_REPAYMENT_ENTRY_MISSING",
                    "The original cash-book entry is missing or ambiguous. No reversal was posted."));
        }

        boolean wasPaid = "paid".equals(loan.getStatus());
        loan.restoreReversedRepayment(original.getAmount());
        restoreRepaymentSecurity(loan, original, guarantors, wasPaid);
        loanRepository.save(loan);

        LoanRepayment reversal = repaymentRepository.save(LoanRepayment.reversalOf(
                original,
                "repayment_" + UUID.randomUUID(),
                reversalReference,
                body.reason(),
                currentSession.user().getId()));
        if ("mobile_money".equals(original.getChannel())) {
            mobileMoneyPaymentRequests.markReversed(
                    original.getTenantId(),
                    original.getReference(),
                    "loan repayment",
                    original.getId(),
                    body.reason());
        }
        auditService.record(
                original.getTenantId(),
                currentSession.user(),
                "Reversed loan repayment " + original.getReference(),
                "loan_repayment",
                reversal.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(LoanRepaymentResponse.from(reversal)));
    }

    @GetMapping("/repayments/pending")
    ResponseEntity<?> listPendingRepayments(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "transactions:approve")) {
            return authService.permissionRequired("transactions:approve");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        List<LoanRepayment> pending = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? repaymentRepository.findByStatusOrderByReceivedAtDesc(LoanRepayment.STATUS_PENDING_APPROVAL)
                : repaymentRepository.findByTenantIdAndStatusOrderByReceivedAtDesc(tenantId, LoanRepayment.STATUS_PENDING_APPROVAL);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            List<String> scopedLoanIds = loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope).stream()
                    .map(Loan::getId)
                    .toList();
            pending = scopedLoanIds.isEmpty()
                    ? List.of()
                    : repaymentRepository.findByLoanIdInAndStatusOrderByReceivedAtDesc(scopedLoanIds, LoanRepayment.STATUS_PENDING_APPROVAL);
        }

        return ResponseEntity.ok(ApiResponse.of(pending.stream().map(LoanRepaymentResponse::from).toList()));
    }

    @PostMapping("/{loanId}/repayments/{repaymentId}/decision")
    @Transactional
    ResponseEntity<?> decideRepayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String loanId,
            @PathVariable String repaymentId,
            @RequestBody RepaymentDecisionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "transactions:approve")) {
            return authService.permissionRequired("transactions:approve");
        }

        String decision = body == null || body.status() == null ? "" : body.status().trim().toLowerCase();
        if (!LoanRepayment.STATUS_POSTED.equals(decision) && !LoanRepayment.STATUS_REJECTED.equals(decision)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_REPAYMENT_DECISION", "Repayment decision must be 'posted' or 'rejected'."));
        }

        LoanRepayment repayment = repaymentRepository.findById(repaymentId).orElse(null);
        if (repayment == null || !repayment.getLoanId().equals(loanId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "REPAYMENT_NOT_FOUND", "Loan repayment not found."));
        }
        Loan repaymentLoan = loanRepository.findById(loanId).orElse(null);
        if (repaymentLoan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "LOAN_NOT_FOUND", "Loan not found."));
        }
        if (!canAccessLoan(currentSession, repaymentLoan)) return loanAccessDenied(currentSession, repaymentLoan);
        if (!repayment.isPendingApproval()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "REPAYMENT_ALREADY_DECIDED", "Only pending loan repayments can be decided."));
        }
        if (repayment.getReceivedByUserId().equals(currentSession.user().getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MAKER_CHECKER_REQUIRED", "The maker cannot approve or reject their own loan repayment."));
        }
        if (isSelfDecision(currentSession, repaymentLoan.getMemberId())) return conflictOfInterest("decide the repayment on");

        if (LoanRepayment.STATUS_POSTED.equals(decision)) {
            ResponseEntity<?> channelCheck = ensureCollectionChannelAllowed(repayment.getTenantId(), repayment.getChannel());
            if (channelCheck != null) return channelCheck;
            Loan loan = repaymentLoan;
            if (!"active".equals(loan.getStatus())) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "LOAN_NOT_ACTIVE", "Only active loans can receive repayments."));
            }
            Instant postingDate = Instant.now();
            if (periodService.isClosed(loan.getTenantId(), postingDate)) {
                return accountingPeriodClosed(postingDate);
            }
            if (LoanRepaymentRules.exceedsOutstanding(repayment.getAmount(), loan.getBalance())) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "REPAYMENT_EXCEEDS_BALANCE", "Repayment amount cannot exceed the outstanding loan balance."));
            }
            if (LoanRepaymentRules.belowMinimum(repayment.getAmount(), loan.getBalance())) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                        400,
                        "REPAYMENT_BELOW_MINIMUM",
                        LoanRepaymentRules.minimumMessage(loan.getBalance())));
            }
            loan.recordRepayment(repayment.getAmount());
            repayment.recordSecurityRelease(releaseSecuredHoldForRepayment(loan, repayment.getAmount()));
            releaseGuaranteesIfLoanCleared(loan);
            loanRepository.save(loan);
            repayment.approve(currentSession.user().getId());
            memberRepository.findById(loan.getMemberId())
                    .ifPresent(member -> notificationService.notifyPaymentPosted(
                            member,
                            "loan_repayment",
                            repayment.getAmount(),
                            "loan_repayment",
                            repayment.getId()));
        } else {
            repayment.reject(currentSession.user().getId());
        }

        LoanRepayment saved = repaymentRepository.save(repayment);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                (LoanRepayment.STATUS_POSTED.equals(decision) ? "Approved" : "Rejected") + " loan repayment " + saved.getReference(),
                "loan_repayment",
                saved.getId(),
                request.getRemoteAddr());

        return ResponseEntity.ok(ApiResponse.of(LoanRepaymentResponse.from(saved)));
    }

    /**
     * A treasurer may only confirm a repayment on a channel the platform allows for the SACCO. Cash
     * and payroll are always allowed; online channels (mobile money, bank) require the allowed mode.
     */
    private ResponseEntity<?> ensureCollectionChannelAllowed(String tenantId, String channel) {
        if (!"mobile_money".equals(channel) && !"bank".equals(channel)) {
            return null;
        }
        TenantResponse tenant = tenantService.findById(tenantId).orElse(null);
        CollectionMode allowed = tenant == null ? CollectionMode.NONE : CollectionMode.fromStored(tenant.allowedCollectionMode());
        boolean ok = "mobile_money".equals(channel) ? allowed.allowsMobileMoney() : allowed.allowsBank();
        if (ok) {
            return null;
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "COLLECTION_CHANNEL_NOT_ALLOWED",
                        "This SACCO is not allowed to collect via " + channel.replace('_', ' ') + ". Ask the platform to enable it."));
    }

    private int dsr(BigDecimal amount, BigDecimal savingsBalance) {
        BigDecimal savingsCapacity = savingsBalance.multiply(BigDecimal.valueOf(3));
        if (savingsCapacity.compareTo(BigDecimal.ZERO) <= 0) return 65;
        BigDecimal ratio = amount
                .divide(savingsCapacity, 6, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(35));
        return Math.min(65, ratio.setScale(0, RoundingMode.HALF_UP).intValue());
    }

    private void createRepaymentSchedule(Loan loan) {
        if (scheduleRepository.existsByLoanId(loan.getId())) return;
        int months = Math.max(1, loan.getRepaymentMonths());
        LocalDate firstDueDate = (loan.getDisbursedAt() == null ? Instant.now() : loan.getDisbursedAt())
                .atZone(ZoneOffset.UTC)
                .toLocalDate()
                .plusMonths(1);
        BigDecimal principalBase = loan.getAmount().divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        BigDecimal chargeTotal = loan.getInterestAmount().add(loan.getChargeFee());
        BigDecimal interestBase = chargeTotal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        BigDecimal principalAllocated = BigDecimal.ZERO;
        BigDecimal interestAllocated = BigDecimal.ZERO;
        List<LoanRepaymentSchedule> schedules = new ArrayList<>();
        for (int installment = 1; installment <= months; installment++) {
            BigDecimal principalDue = installment == months ? loan.getAmount().subtract(principalAllocated) : principalBase;
            BigDecimal interestDue = installment == months ? chargeTotal.subtract(interestAllocated) : interestBase;
            principalAllocated = principalAllocated.add(principalDue);
            interestAllocated = interestAllocated.add(interestDue);
            schedules.add(new LoanRepaymentSchedule(
                    "schedule_" + UUID.randomUUID(),
                    loan.getTenantId(),
                    loan.getId(),
                    installment,
                    firstDueDate.plusMonths(installment - 1L),
                    Money.normalize(principalDue),
                    Money.normalize(interestDue),
                    Money.normalize(principalDue.add(interestDue))));
        }
        scheduleRepository.saveAll(schedules);
    }

    private List<LoanRepaymentScheduleResponse> scheduleResponse(Loan loan) {
        List<LoanRepaymentSchedule> schedules = scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId());
        BigDecimal remainingPaid = repaymentRepository.totalAmountByLoanId(loan.getId());
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        List<LoanRepaymentScheduleResponse> responses = new ArrayList<>();
        for (LoanRepaymentSchedule schedule : schedules) {
            BigDecimal paidForInstallment = remainingPaid.min(schedule.getTotalDue());
            if (paidForInstallment.compareTo(BigDecimal.ZERO) < 0) paidForInstallment = BigDecimal.ZERO;
            remainingPaid = remainingPaid.subtract(paidForInstallment);
            String status = scheduleStatus(schedule, paidForInstallment, today);
            BigDecimal balanceDue = schedule.getTotalDue().subtract(paidForInstallment).max(BigDecimal.ZERO);
            int daysPastDue = daysPastDue(schedule.getDueDate(), today, balanceDue);
            responses.add(LoanRepaymentScheduleResponse.from(
                    schedule,
                    Money.normalize(paidForInstallment),
                    daysPastDue,
                    agingBucket(daysPastDue, schedule.getDueDate(), today, balanceDue),
                    status));
        }
        return responses;
    }

    private ScheduleSummary scheduleSummary(Loan loan, BigDecimal repaymentTotal) {
        return scheduleSummary(
                loan,
                repaymentTotal,
                scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId()));
    }

    private ScheduleSummary scheduleSummary(
            Loan loan,
            BigDecimal repaymentTotal,
            List<LoanRepaymentSchedule> schedules) {
        if (schedules.isEmpty()) {
            String status = "active".equals(loan.getStatus()) ? "not_generated" : "waiting";
            return new ScheduleSummary(
                    0,
                    0,
                    0,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0,
                    null,
                    status);
        }
        BigDecimal remainingPaid = repaymentTotal == null ? BigDecimal.ZERO : repaymentTotal;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        int paidInstallments = 0;
        int arrearsInstallments = 0;
        BigDecimal arrearsAmount = BigDecimal.ZERO;
        BigDecimal currentDueAmount = BigDecimal.ZERO;
        BigDecimal arrears1To30Amount = BigDecimal.ZERO;
        BigDecimal arrears31To60Amount = BigDecimal.ZERO;
        BigDecimal arrears61To90Amount = BigDecimal.ZERO;
        BigDecimal arrearsOver90Amount = BigDecimal.ZERO;
        int oldestArrearsDays = 0;
        LocalDate nextDueDate = null;
        for (LoanRepaymentSchedule schedule : schedules) {
            BigDecimal paidForInstallment = remainingPaid.min(schedule.getTotalDue());
            if (paidForInstallment.compareTo(BigDecimal.ZERO) < 0) paidForInstallment = BigDecimal.ZERO;
            remainingPaid = remainingPaid.subtract(paidForInstallment);
            BigDecimal balanceDue = schedule.getTotalDue().subtract(paidForInstallment).max(BigDecimal.ZERO);
            if (balanceDue.compareTo(BigDecimal.ZERO) == 0) {
                paidInstallments += 1;
                continue;
            }
            if (nextDueDate == null) nextDueDate = schedule.getDueDate();
            if (schedule.getDueDate().isBefore(today)) {
                arrearsInstallments += 1;
                arrearsAmount = arrearsAmount.add(balanceDue);
                int daysPastDue = daysPastDue(schedule.getDueDate(), today, balanceDue);
                oldestArrearsDays = Math.max(oldestArrearsDays, daysPastDue);
                if (daysPastDue <= 30) {
                    arrears1To30Amount = arrears1To30Amount.add(balanceDue);
                } else if (daysPastDue <= 60) {
                    arrears31To60Amount = arrears31To60Amount.add(balanceDue);
                } else if (daysPastDue <= 90) {
                    arrears61To90Amount = arrears61To90Amount.add(balanceDue);
                } else {
                    arrearsOver90Amount = arrearsOver90Amount.add(balanceDue);
                }
            } else if (schedule.getDueDate().getYear() == today.getYear() && schedule.getDueDate().getMonth() == today.getMonth()) {
                currentDueAmount = currentDueAmount.add(balanceDue);
            }
        }
        String status = arrearsInstallments > 0
                ? "arrears"
                : paidInstallments == schedules.size() ? "settled" : "on_track";
        return new ScheduleSummary(
                schedules.size(),
                paidInstallments,
                arrearsInstallments,
                Money.normalize(arrearsAmount),
                Money.normalize(currentDueAmount),
                Money.normalize(arrears1To30Amount),
                Money.normalize(arrears31To60Amount),
                Money.normalize(arrears61To90Amount),
                Money.normalize(arrearsOver90Amount),
                oldestArrearsDays,
                nextDueDate,
                status);
    }

    private String scheduleStatus(LoanRepaymentSchedule schedule, BigDecimal paidForInstallment, LocalDate today) {
        if (paidForInstallment.compareTo(schedule.getTotalDue()) >= 0) return "paid";
        if (paidForInstallment.compareTo(BigDecimal.ZERO) > 0) return "partial";
        if (schedule.getDueDate().isBefore(today)) return "arrears";
        if (schedule.getDueDate().getYear() == today.getYear() && schedule.getDueDate().getMonth() == today.getMonth()) return "due";
        return "upcoming";
    }

    private int daysPastDue(LocalDate dueDate, LocalDate today, BigDecimal balanceDue) {
        if (balanceDue == null || balanceDue.compareTo(BigDecimal.ZERO) <= 0 || dueDate == null || !dueDate.isBefore(today)) return 0;
        return Math.toIntExact(ChronoUnit.DAYS.between(dueDate, today));
    }

    private String agingBucket(int daysPastDue, LocalDate dueDate, LocalDate today, BigDecimal balanceDue) {
        if (balanceDue == null || balanceDue.compareTo(BigDecimal.ZERO) <= 0) return "paid";
        // An overdue installment is bucketed by how late it is, even if it fell due earlier this month.
        // Only installments that are not yet past due are labelled current (this month) or not due (later).
        if (daysPastDue <= 0) {
            return (dueDate != null && dueDate.getYear() == today.getYear() && dueDate.getMonth() == today.getMonth())
                    ? "current"
                    : "not_due";
        }
        if (daysPastDue <= 30) return "1_30";
        if (daysPastDue <= 60) return "31_60";
        if (daysPastDue <= 90) return "61_90";
        return "over_90";
    }

    private ResponseEntity<?> decideLoan(
            Loan loan,
            String status,
            String reason,
            String resolutionReference,
            UpdateLoanStatusRequest body,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
        if (!Set.of("submitted", "under_review").contains(loan.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "LOAN_ALREADY_DECIDED", "Only submitted or under-review loans can be decided."));
        }
        if (isSelfDecision(currentSession, loan.getMemberId())) return conflictOfInterest("decide");

        if ("rejected".equals(status)) {
            return finaliseLoanDecision(loan, "rejected", reason, currentSession, request);
        }
        LoanAppraisal appraisal = appraisalRepository.findFirstByLoanIdOrderByCreatedAtDesc(loan.getId()).orElse(null);
        if (appraisal == null || !"recommended".equals(appraisal.getRecommendation())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "APPRAISAL_RECOMMENDATION_REQUIRED",
                            "A loans officer must record a recommendation before this loan can be approved."));
        }
        if (currentSession.user().getId().equals(appraisal.getAppraisedByUserId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "APPRAISER_CANNOT_APPROVE",
                            "The officer who appraised this loan cannot approve it."));
        }
        SaccoSettingsService.LoanCreditPolicy creditPolicy =
                saccoSettingsService.loanCreditPolicyForTenant(loan.getTenantId());
        if (loan.getDsr() > creditPolicy.maxDsrPercent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "LOAN_DSR_EXCEEDED",
                            "Loan DSR of " + loan.getDsr() + "% exceeds the SACCO limit of "
                                    + creditPolicy.maxDsrPercent() + "%."));
        }
        boolean paperApprovedByChairperson = Boolean.TRUE.equals(body.paperApprovedByChairperson());
        boolean paperApprovedByViceChairperson = Boolean.TRUE.equals(body.paperApprovedByViceChairperson());
        boolean paperApprovedBySecretary = Boolean.TRUE.equals(body.paperApprovedBySecretary());
        boolean paperApprovedByTreasurer = Boolean.TRUE.equals(body.paperApprovedByTreasurer());
        boolean paperApprovedByCommittee = Boolean.TRUE.equals(body.paperApprovedByCommittee());
        boolean hasPaperApproval = paperApprovedByChairperson
                || paperApprovedByViceChairperson
                || paperApprovedBySecretary
                || paperApprovedByTreasurer
                || paperApprovedByCommittee;
        if (!hasPaperApproval) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAPER_APPROVAL_REQUIRED", "Tick the SACCO officers or committee members who signed the paper loan approval."));
        }
        if (isChairpersonLoan(loan) && !paperApprovedByViceChairperson) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "OFFICIAL_CONFLICT_APPROVAL_REQUIRED",
                            "A chairperson loan requires signed approval from the Vice Chairperson."));
        }
        boolean finalChairApproval = isChairpersonLoan(loan)
                ? paperApprovedByViceChairperson
                : paperApprovedByChairperson;
        if (!finalChairApproval) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "CHAIR_APPROVAL_REQUIRED",
                            "The Chairperson, or Vice Chairperson for a Chairperson loan, must sign the approval."));
        }
        String paperReference = body.paperApprovalReference() == null ? "" : body.paperApprovalReference().trim();
        if (paperReference.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAPER_APPROVAL_REFERENCE_REQUIRED", "Enter the paper approval form, minute or file reference."));
        }
        String paperApprovers = body.paperApprovalApprovers() == null ? "" : body.paperApprovalApprovers().trim();
        if (paperApprovers.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAPER_APPROVERS_REQUIRED", "Enter the names or titles of the people who approved the signed paper loan."));
        }
        loan.recordPaperApproval(
                paperApprovedByChairperson,
                paperApprovedByViceChairperson,
                paperApprovedBySecretary,
                paperApprovedByTreasurer,
                paperApprovedByCommittee,
                paperReference,
                paperApprovers,
                currentSession.user().getId());

        // Approval path.
        BigDecimal selfCover = memberRepository.findById(loan.getMemberId())
                .map(Member::getAvailableSavings)
                .orElse(BigDecimal.ZERO);
        BigDecimal totalPayable = LoanCoverage.requiredAmount(loan);
        boolean selfSecured = selfCover.compareTo(totalPayable) >= 0;
        if (!selfSecured) {
            // Guarantors and the cover gate are only required when the loan is not fully secured by savings.
            if (loan.getGuarantors() < 1) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "GUARANTOR_REQUIRED", "At least one accepted guarantor is required before loan approval."));
            }
            long acceptedSignedGuarantors = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId())
                    .stream()
                    .filter(item -> "accepted".equals(item.getStatus()))
                    .filter(item -> item.getSignedAt() != null)
                    .count();
            if (acceptedSignedGuarantors < 1) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "GUARANTOR_SIGNATURE_REQUIRED",
                                "At least one accepted guarantor with a confirmed physical signature is required before loan approval."));
            }
            BigDecimal signedGuarantees = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId())
                    .stream()
                    .filter(item -> "accepted".equals(item.getStatus()))
                    .filter(item -> item.getSignedAt() != null)
                    .map(LoanGuarantor::getGuaranteedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal shortfall = LoanCoverage.shortfall(totalPayable, selfCover, signedGuarantees);
            if (shortfall.signum() > 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "LOAN_COVER_SHORTFALL",
                                "Borrower savings and accepted signed guarantees are short by "
                                        + shortfall.toPlainString() + ". Interest and charges are included."));
            }
        }

        loan.applyResolutionReference(paperReference);
        return finaliseLoanDecision(loan, "approved", reason, currentSession, request);
    }

    private ResponseEntity<?> finaliseLoanDecision(
            Loan loan,
            String status,
            String reason,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        loan.decide(status, currentSession.user().getId(), reason == null ? "" : reason.trim());
        Loan saved = loanRepository.save(loan);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                ("approved".equals(status) ? "Approved" : "Rejected") + " loan application",
                "loan",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(loanResponse(saved)));
    }

    private ResponseEntity<?> createGuarantor(
            Loan loan,
            CreateGuarantorRequest body,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);

        Member guarantor = memberRepository.findById(body.memberId().trim())
                .filter(candidate -> candidate.getTenantId().equals(loan.getTenantId()))
                .orElse(null);
        if (guarantor == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_GUARANTOR", "Guarantor member does not exist for this tenant."));
        }
        if (!"active".equals(guarantor.getStatus())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "GUARANTOR_NOT_ACTIVE", "Only active members can guarantee a loan."));
        }
        if (!canAccessMemberBranch(currentSession, loan.getTenantId(), guarantor)) {
            return branchAccessDenied();
        }
        if (guarantor.getId().equals(loan.getMemberId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "BORROWER_CANNOT_GUARANTEE", "A borrower cannot guarantee their own loan."));
        }
        if (guarantorRepository.existsByLoanIdAndMemberIdAndStatusNot(loan.getId(), guarantor.getId(), "rejected")) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "GUARANTOR_ALREADY_REQUESTED", "This guarantor already has an active request for the loan."));
        }

        BigDecimal capacity = guaranteeCapacity(guarantor, null);
        BigDecimal amount;
        if (body.guaranteedAmount() == null) {
            BigDecimal borrowerSavings = memberRepository.findById(loan.getMemberId())
                    .map(Member::getAvailableSavings)
                    .orElse(BigDecimal.ZERO);
            BigDecimal existingPledges = guarantorRepository.findByLoanIdOrderByCreatedAtDesc(loan.getId())
                    .stream()
                    .filter(item -> !GUARANTEE_INACTIVE_STATUSES.contains(item.getStatus()))
                    .map(LoanGuarantor::getGuaranteedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal remainingShortfall = LoanCoverage.shortfall(
                    LoanCoverage.requiredAmount(loan), borrowerSavings, existingPledges);
            if (remainingShortfall.signum() == 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "LOAN_ALREADY_COVERED",
                                "The borrower's savings and existing guarantees already cover the loan, interest and charges."));
            }
            amount = remainingShortfall.min(capacity);
        } else {
            amount = Money.normalize(body.guaranteedAmount());
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_GUARANTEE_AMOUNT", "Guaranteed amount must be greater than zero."));
        }
        if (amount.compareTo(capacity) > 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "GUARANTEE_CAPACITY_EXCEEDED", "Guarantor capacity is too low for this pledge."));
        }

        LoanGuarantor requestRecord = guarantorRepository.save(new LoanGuarantor(
                "guarantor_" + UUID.randomUUID(),
                loan.getTenantId(),
                loan.getId(),
                guarantor.getId(),
                amount,
                currentSession.user().getId()));
        loan.refreshGuarantors((int) guarantorRepository.countByLoanIdAndStatus(loan.getId(), "accepted"));
        loanRepository.save(loan);

        auditService.record(
                loan.getTenantId(),
                currentSession.user(),
                "Requested loan guarantor " + guarantor.getMembershipNo(),
                "loan_guarantor",
                requestRecord.getId(),
                request.getRemoteAddr());
        notificationService.notifyGuarantorRequested(guarantor, memberRepository.findById(loan.getMemberId()).orElse(guarantor), loan.getId());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(LoanGuarantorResponse.from(requestRecord)));
    }

    private ResponseEntity<?> createRepayment(
            Loan loan,
            CreateRepaymentRequest body,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        if (!canAccessLoan(currentSession, loan)) return loanAccessDenied(currentSession, loan);
        if (!"active".equals(loan.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "LOAN_NOT_ACTIVE", "Only active loans can receive repayments."));
        }
        Instant postingDate = Instant.now();
        if (periodService.isClosed(loan.getTenantId(), postingDate)) {
            return accountingPeriodClosed(postingDate);
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_REPAYMENT_AMOUNT", "Repayment amount must be greater than zero."));
        }
        if (LoanRepaymentRules.exceedsOutstanding(amount, loan.getBalance())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "REPAYMENT_EXCEEDS_BALANCE", "Repayment amount cannot exceed the outstanding loan balance."));
        }
        if (LoanRepaymentRules.belowMinimum(amount, loan.getBalance())) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400,
                    "REPAYMENT_BELOW_MINIMUM",
                    LoanRepaymentRules.minimumMessage(loan.getBalance())));
        }

        String channel = body.channel() == null ? "cash" : body.channel().trim();
        if (!REPAYMENT_CHANNELS.contains(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_REPAYMENT_CHANNEL", "Unsupported repayment channel."));
        }
        String reference = body.reference() == null || body.reference().isBlank()
                ? repaymentReferenceForTenant(loan.getTenantId())
                : body.reference().trim();
        if (repaymentRepository.existsByTenantIdAndReferenceIgnoreCase(loan.getTenantId(), reference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "DUPLICATE_REPAYMENT_REFERENCE", "Repayment reference already exists for this SACCO."));
        }

        LoanRepayment repayment = repaymentRepository.save(new LoanRepayment(
                "repayment_" + UUID.randomUUID(),
                loan.getTenantId(),
                loan.getId(),
                loan.getMemberId(),
                amount,
                channel,
                reference,
                body.narration() == null ? "" : body.narration().trim(),
                currentSession.user().getId()));
        if ("cash".equals(channel)) {
            String memberName = memberRepository.findById(loan.getMemberId())
                    .map(Member::getFullName)
                    .orElse(loan.getMemberId());
            treasuryCashPostingService.recordCollection(
                    loan.getTenantId(),
                    loan.getMemberId(),
                    repayment.getAmount(),
                    repayment.getReference(),
                    "Loan repayment - " + memberName,
                    currentSession.user(),
                    request.getRemoteAddr());
        }
        loan.recordRepayment(repayment.getAmount());
        repayment.recordSecurityRelease(releaseSecuredHoldForRepayment(loan, repayment.getAmount()));
        releaseGuaranteesIfLoanCleared(loan);
        loanRepository.save(loan);
        repaymentRepository.save(repayment);

        auditService.record(
                loan.getTenantId(),
                currentSession.user(),
                "Recorded loan repayment",
                "loan_repayment",
                repayment.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(LoanRepaymentResponse.from(repayment)));
    }

    private List<LoanImportError> validateLoanImportRows(String tenantId, List<LoanImportRow> rows) {
        List<LoanImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new LoanImportError(0, "rows", "IMPORT_EMPTY", "At least one loan row is required."));
            return errors;
        }
        if (rows.size() > 500) {
            errors.add(new LoanImportError(0, "rows", "IMPORT_TOO_LARGE", "A single loan import cannot exceed 500 rows."));
            return errors;
        }

        Set<String> seenKeys = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            LoanImportRow row = rows.get(index);
            Member member = validateLoanImportMember(tenantId, rowNumber, row, errors);
            String submittedProduct = row.product() == null ? "" : row.product().trim();
            var configuredProduct = loanProductCatalog.resolveActiveLoanProduct(tenantId, submittedProduct).orElse(null);
            String product = configuredProduct == null ? "" : configuredProduct.name();
            if (configuredProduct == null) {
                errors.add(new LoanImportError(rowNumber, "product", "INVALID_LOAN_PRODUCT", "Unsupported loan product."));
            }

            BigDecimal originalAmount = validatedAmount(rowNumber, "originalAmount", row.originalAmount(), errors);
            BigDecimal outstandingBalance = validatedAmount(rowNumber, "outstandingBalance", row.outstandingBalance(), errors);
            if (originalAmount.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new LoanImportError(rowNumber, "originalAmount", "INVALID_LOAN_AMOUNT", "Original loan amount must be greater than zero."));
            }
            if (outstandingBalance.compareTo(originalAmount) > 0) {
                errors.add(new LoanImportError(rowNumber, "outstandingBalance", "BALANCE_EXCEEDS_AMOUNT", "Outstanding balance cannot exceed original amount."));
            }

            int repaymentMonths = validatedInteger(rowNumber, "repaymentMonths", row.repaymentMonths(), errors);
            if (repaymentMonths < 1 || repaymentMonths > 60) {
                errors.add(new LoanImportError(rowNumber, "repaymentMonths", "INVALID_REPAYMENT_PERIOD", "Repayment period must be between 1 and 60 months."));
            }
            int remainingMonths = validatedInteger(rowNumber, "remainingMonths", row.remainingMonths(), errors);
            if (remainingMonths < 0 || remainingMonths > repaymentMonths) {
                errors.add(new LoanImportError(rowNumber, "remainingMonths", "INVALID_REMAINING_PERIOD", "Remaining months must be between 0 and repayment months."));
            }
            BigDecimal monthlyInstallment = validatedAmount(rowNumber, "monthlyInstallment", row.monthlyInstallment(), errors);
            if (remainingMonths > 0 && monthlyInstallment.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new LoanImportError(rowNumber, "monthlyInstallment", "INVALID_INSTALLMENT", "Monthly installment is required when remaining months are greater than zero."));
            }
            if (remainingMonths > 0 && monthlyInstallment.multiply(BigDecimal.valueOf(remainingMonths)).compareTo(outstandingBalance) < 0) {
                errors.add(new LoanImportError(rowNumber, "monthlyInstallment", "SCHEDULE_UNDERFUNDED", "Monthly installment times remaining months must cover outstanding balance."));
            }

            String status = normalizedOrDefault(row.status(), "active");
            if (!IMPORT_STATUSES.contains(status)) {
                errors.add(new LoanImportError(rowNumber, "status", "INVALID_LOAN_STATUS", "Imported loan status must be active or paid."));
            }
            if ("active".equals(status) && outstandingBalance.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new LoanImportError(rowNumber, "outstandingBalance", "ACTIVE_LOAN_NEEDS_BALANCE", "Active imported loans must have outstanding balance."));
            }
            if ("paid".equals(status) && outstandingBalance.compareTo(BigDecimal.ZERO) != 0) {
                errors.add(new LoanImportError(rowNumber, "outstandingBalance", "PAID_LOAN_HAS_BALANCE", "Paid imported loans must have zero outstanding balance."));
            }

            if (row.disbursedDate() != null && !row.disbursedDate().isBlank()) {
                try {
                    LocalDate.parse(row.disbursedDate().trim());
                } catch (DateTimeParseException error) {
                    errors.add(new LoanImportError(rowNumber, "disbursedDate", "INVALID_DATE", "Disbursed date must use YYYY-MM-DD format."));
                }
            }

            if (member != null && !product.isBlank() && originalAmount.compareTo(BigDecimal.ZERO) > 0) {
                String importKey = (member.getId() + "|" + product + "|" + originalAmount.stripTrailingZeros().toPlainString()).toUpperCase(Locale.ROOT);
                if (!seenKeys.add(importKey)) {
                    errors.add(new LoanImportError(rowNumber, "membershipNo", "DUPLICATE_IN_FILE", "Loan row duplicates a member/product/amount in this import."));
                }
                if (loanRepository.existsByTenantIdAndMemberIdAndProductAndAmountAndStatusIn(
                        tenantId,
                        member.getId(),
                        product,
                        originalAmount,
                        List.of("submitted", "under_review", "approved", "active"))) {
                    errors.add(new LoanImportError(rowNumber, "membershipNo", "LOAN_EXISTS", "An open loan with the same member, product, and amount already exists."));
                }
            }
        }
        return errors;
    }

    private List<RepaymentImportError> validateRepaymentImportRows(String tenantId, List<RepaymentImportRow> rows) {
        List<RepaymentImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new RepaymentImportError(0, "rows", "IMPORT_EMPTY", "At least one repayment row is required."));
            return errors;
        }
        if (rows.size() > 1000) {
            errors.add(new RepaymentImportError(0, "rows", "IMPORT_TOO_LARGE", "A single repayment import cannot exceed 1,000 rows."));
            return errors;
        }

        Set<String> seenReferences = new HashSet<>();
        java.util.Map<String, BigDecimal> totalsByLoan = new java.util.HashMap<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            RepaymentImportRow row = rows.get(index);
            LoanImportMatch match = loanForRepaymentImport(tenantId, row);
            if (match.error() != null) {
                errors.add(new RepaymentImportError(rowNumber, match.field(), match.code(), match.error()));
            }

            BigDecimal repaymentAmount = validatedRepaymentAmount(rowNumber, "amount", row.amount(), errors);
            if (repaymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new RepaymentImportError(rowNumber, "amount", "INVALID_REPAYMENT_AMOUNT", "Repayment amount must be greater than zero."));
            }

            String channel = normalizedOrDefault(row.channel(), "bank");
            if (!REPAYMENT_CHANNELS.contains(channel)) {
                errors.add(new RepaymentImportError(rowNumber, "channel", "INVALID_REPAYMENT_CHANNEL", "Unsupported repayment channel."));
            }
            if (row.reference() == null || row.reference().isBlank()) {
                errors.add(new RepaymentImportError(rowNumber, "reference", "REQUIRED", "Repayment reference is required."));
            } else {
                String reference = row.reference().trim().toUpperCase(Locale.ROOT);
                if (!seenReferences.add(reference)) {
                    errors.add(new RepaymentImportError(rowNumber, "reference", "DUPLICATE_REFERENCE_IN_FILE", "Repayment reference is repeated in this import."));
                }
                if (repaymentRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, reference)) {
                    errors.add(new RepaymentImportError(rowNumber, "reference", "REFERENCE_EXISTS", "Repayment reference already exists."));
                }
            }
            if (row.receivedDate() != null && !row.receivedDate().isBlank()) {
                try {
                    LocalDate.parse(row.receivedDate().trim());
                } catch (DateTimeParseException error) {
                    errors.add(new RepaymentImportError(rowNumber, "receivedDate", "INVALID_DATE", "Received date must use YYYY-MM-DD format."));
                }
            }

            if (match.loan() != null) {
                totalsByLoan.merge(match.loan().getId(), repaymentAmount, BigDecimal::add);
                BigDecimal historicalCapacity = match.loan().getAmount()
                        .subtract(match.loan().getBalance())
                        .subtract(repaymentRepository.totalAmountByLoanId(match.loan().getId()));
                if (totalsByLoan.get(match.loan().getId()).compareTo(historicalCapacity) > 0) {
                    errors.add(new RepaymentImportError(rowNumber, "amount", "REPAYMENT_HISTORY_EXCEEDS_PAID_AMOUNT", "Imported repayment history exceeds the loan's paid-to-date amount."));
                }
            }
        }
        return errors;
    }

    private LoanImportMatch loanForRepaymentImport(String tenantId, RepaymentImportRow row) {
        if (row.membershipNo() == null || row.membershipNo().isBlank()) {
            return new LoanImportMatch(null, "membershipNo", "REQUIRED", "Membership number is required.");
        }
        if (row.product() == null || row.product().isBlank()) {
            return new LoanImportMatch(null, "product", "REQUIRED", "Loan product is required.");
        }
        Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElse(null);
        if (member == null) {
            return new LoanImportMatch(null, "membershipNo", "INVALID_MEMBER", "Member does not exist for this tenant.");
        }
        List<Loan> candidates = loanRepository.findByTenantIdAndMemberIdAndProductOrderByDisbursedAtDescCreatedAtDesc(
                tenantId,
                member.getId(),
                row.product().trim());
        if (row.loanDisbursedDate() != null && !row.loanDisbursedDate().isBlank()) {
            try {
                LocalDate disbursedDate = LocalDate.parse(row.loanDisbursedDate().trim());
                candidates = candidates.stream()
                        .filter(loan -> loan.getDisbursedAt() != null && loan.getDisbursedAt().atZone(ZoneOffset.UTC).toLocalDate().equals(disbursedDate))
                        .toList();
            } catch (DateTimeParseException error) {
                return new LoanImportMatch(null, "loanDisbursedDate", "INVALID_DATE", "Loan disbursed date must use YYYY-MM-DD format.");
            }
        }
        if (candidates.isEmpty()) {
            return new LoanImportMatch(null, "product", "LOAN_NOT_FOUND", "Matching loan was not found for this member/product/date.");
        }
        if (candidates.size() > 1) {
            return new LoanImportMatch(null, "loanDisbursedDate", "LOAN_MATCH_AMBIGUOUS", "Multiple matching loans found; include loanDisbursedDate.");
        }
        Loan loan = candidates.get(0);
        if (!Set.of("active", "paid").contains(loan.getStatus())) {
            return new LoanImportMatch(null, "status", "LOAN_NOT_MIGRATED", "Repayment history can only be imported for active or paid loans.");
        }
        return new LoanImportMatch(loan, null, null, null);
    }

    private Member validateLoanImportMember(String tenantId, int rowNumber, LoanImportRow row, List<LoanImportError> errors) {
        if (row.membershipNo() == null || row.membershipNo().isBlank()) {
            errors.add(new LoanImportError(rowNumber, "membershipNo", "REQUIRED", "Membership number is required."));
            return null;
        }
        Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElse(null);
        if (member == null) {
            errors.add(new LoanImportError(rowNumber, "membershipNo", "INVALID_MEMBER", "Member does not exist for this tenant."));
            return null;
        }
        if (!"active".equals(member.getStatus())) {
            errors.add(new LoanImportError(rowNumber, "membershipNo", "MEMBER_NOT_ACTIVE", "Imported loans require an active member."));
        }
        return member;
    }

    private BigDecimal validatedAmount(int rowNumber, String field, String value, List<LoanImportError> errors) {
        try {
            BigDecimal amount = amount(value);
            if (amount.compareTo(BigDecimal.ZERO) < 0) {
                errors.add(new LoanImportError(rowNumber, field, "NEGATIVE_AMOUNT", "Loan import amount cannot be negative."));
            }
            return amount;
        } catch (NumberFormatException error) {
            errors.add(new LoanImportError(rowNumber, field, "INVALID_AMOUNT", "Loan import amount must be numeric."));
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal validatedRepaymentAmount(int rowNumber, String field, String value, List<RepaymentImportError> errors) {
        try {
            BigDecimal amount = amount(value);
            if (amount.compareTo(BigDecimal.ZERO) < 0) {
                errors.add(new RepaymentImportError(rowNumber, field, "NEGATIVE_AMOUNT", "Repayment amount cannot be negative."));
            }
            return amount;
        } catch (NumberFormatException error) {
            errors.add(new RepaymentImportError(rowNumber, field, "INVALID_AMOUNT", "Repayment amount must be numeric."));
            return BigDecimal.ZERO;
        }
    }

    private int validatedInteger(int rowNumber, String field, String value, List<LoanImportError> errors) {
        try {
            return integer(value);
        } catch (NumberFormatException error) {
            errors.add(new LoanImportError(rowNumber, field, "INVALID_NUMBER", "Value must be a whole number."));
            return 0;
        }
    }

    private BigDecimal amount(String value) {
        return Money.parse(value);
    }

    private int integer(String value) {
        return value == null || value.isBlank() ? 0 : Integer.parseInt(value.trim());
    }

    private Instant loanDisbursedAt(LoanImportRow row) {
        LocalDate date = row.disbursedDate() == null || row.disbursedDate().isBlank()
                ? LocalDate.now()
                : LocalDate.parse(row.disbursedDate().trim());
        return date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private Instant repaymentReceivedAt(RepaymentImportRow row) {
        LocalDate date = row.receivedDate() == null || row.receivedDate().isBlank()
                ? LocalDate.now()
                : LocalDate.parse(row.receivedDate().trim());
        return date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private String normalizedOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toLowerCase(Locale.ROOT);
    }

    private String blankToDefault(String value) {
        return value == null || value.isBlank() ? "" : value.trim();
    }

    private String loanImportCsvTemplate(List<LoanImportRow> sampleRows) {
        String header = String.join(",", LOAN_IMPORT_HEADERS);
        List<String> rows = sampleRows.stream()
                .map(row -> String.join(",",
                        csv(row.membershipNo()),
                        csv(row.product()),
                        csv(row.originalAmount()),
                        csv(row.outstandingBalance()),
                        csv(row.repaymentMonths()),
                        csv(row.remainingMonths()),
                        csv(row.monthlyInstallment()),
                        csv(row.disbursedDate()),
                        csv(row.status()),
                        csv(row.purpose())))
                .toList();
        return header + "\n" + String.join("\n", rows) + "\n";
    }

    private String repaymentImportCsvTemplate(List<RepaymentImportRow> sampleRows) {
        String header = String.join(",", REPAYMENT_IMPORT_HEADERS);
        List<String> rows = sampleRows.stream()
                .map(row -> String.join(",",
                        csv(row.membershipNo()),
                        csv(row.product()),
                        csv(row.loanDisbursedDate()),
                        csv(row.amount()),
                        csv(row.channel()),
                        csv(row.reference()),
                        csv(row.receivedDate()),
                        csv(row.narration())))
                .toList();
        return header + "\n" + String.join("\n", rows) + "\n";
    }

    private String csv(String value) {
        if (value == null) return "";
        if (!value.contains(",") && !value.contains("\"") && !value.contains("\n")) return value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    /** True when the acting staff user is linked to (i.e. is) the member who owns this record. */
    private boolean isSelfDecision(AuthService.CurrentSession session, String memberId) {
        return memberRepository.findFirstByLinkedUserId(session.user().getId())
                .map(linked -> linked.getId().equals(memberId))
                .orElse(false);
    }

    private boolean canDecideLoan(AuthService.CurrentSession session, Loan loan) {
        if (isChairpersonLoan(loan)) {
            return authService.hasPermission(session.user(), "loans:approve-official-conflict")
                    && isAssignedOfficial(session, SaccoOfficialAssignment.VICE_CHAIRPERSON);
        }
        return authService.hasPermission(session.user(), "loans:approve")
                && isAssignedOfficial(session, SaccoOfficialAssignment.CHAIRPERSON);
    }

    private boolean isChairpersonLoan(Loan loan) {
        return officialAssignmentRepository
                .findByTenantIdAndOffice(loan.getTenantId(), SaccoOfficialAssignment.CHAIRPERSON)
                .map(assignment -> assignment.getMemberId().equals(loan.getMemberId()))
                .orElse(false);
    }

    private boolean isAssignedOfficial(AuthService.CurrentSession session, String office) {
        return memberRepository.findFirstByLinkedUserId(session.user().getId())
                .flatMap(member -> officialAssignmentRepository.findByTenantIdAndMemberId(
                        session.user().getTenantId(), member.getId()))
                .map(SaccoOfficialAssignment::getOffice)
                .filter(office::equals)
                .isPresent();
    }

    private ResponseEntity<?> conflictOfInterest(String action) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "CONFLICT_OF_INTEREST",
                        "Your staff account is linked to this member, so you cannot " + action + " your own loan. Another officer must handle it."));
    }

    /** The most a member may pledge in total to guarantee others' loans: three times their savings. */
    private BigDecimal guaranteeCeiling(Member member) {
        return member.getSavingsBalance().multiply(BigDecimal.valueOf(3));
    }

    /** Pledges already tied up in the member's pending/accepted guarantees (optionally excluding one). */
    private BigDecimal committedGuarantees(Member member, String excludedGuarantorId) {
        return guarantorRepository
                .findByMemberIdAndStatusIn(member.getId(), List.of("pending", "accepted"))
                .stream()
                .filter(request -> excludedGuarantorId == null || !request.getId().equals(excludedGuarantorId))
                .filter(request -> loanRepository.findById(request.getLoanId())
                        .filter(loan -> !"paid".equals(loan.getStatus()))
                        .filter(loan -> loan.getBalance().compareTo(BigDecimal.ZERO) > 0)
                        .isPresent())
                .map(LoanGuarantor::getGuaranteedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal guaranteeCapacity(Member member, String excludedGuarantorId) {
        return guaranteeCeiling(member).subtract(committedGuarantees(member, excludedGuarantorId)).max(BigDecimal.ZERO);
    }

    private String repaymentReferenceForTenant(String tenantId) {
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = ReferenceNumbers.newShortReference("LR");
            if (!repaymentRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not allocate a unique loan repayment reference.");
    }

    private List<LoanResponse> loanResponses(List<Loan> loans) {
        return loanResponses(loans, loanMembers(loans));
    }

    private List<LoanResponse> loanResponses(List<Loan> loans, Map<String, Member> membersById) {
        if (loans.isEmpty()) return List.of();
        List<String> loanIds = loans.stream().map(Loan::getId).toList();
        Map<String, LoanRepaymentRepository.LoanRepaymentAggregate> repaymentsByLoan = new HashMap<>();
        repaymentRepository.summarizeByLoanIdIn(loanIds)
                .forEach(aggregate -> repaymentsByLoan.put(aggregate.getLoanId(), aggregate));
        Map<String, List<LoanRepaymentSchedule>> schedulesByLoan = new HashMap<>();
        scheduleRepository.findByLoanIdInOrderByLoanIdAscInstallmentNoAsc(loanIds).forEach(schedule -> schedulesByLoan
                .computeIfAbsent(schedule.getLoanId(), ignored -> new ArrayList<>())
                .add(schedule));
        return loans.stream()
                .map(loan -> {
                    LoanRepaymentRepository.LoanRepaymentAggregate repayments = repaymentsByLoan.get(loan.getId());
                    return loanResponse(
                            loan,
                            matchingLoanMember(loan, membersById),
                            repayments == null ? 0 : repayments.getRepaymentCount().intValue(),
                            repayments == null ? BigDecimal.ZERO : repayments.getRepaymentTotal(),
                            schedulesByLoan.getOrDefault(loan.getId(), List.of()));
                })
                .toList();
    }

    private Map<String, Member> loanMembers(List<Loan> loans) {
        Set<String> memberIds = loans.stream()
                .map(Loan::getMemberId)
                .filter(memberId -> memberId != null && !memberId.isBlank())
                .collect(java.util.stream.Collectors.toSet());
        Map<String, Member> membersById = new HashMap<>();
        memberRepository.findAllById(memberIds).forEach(member -> membersById.put(member.getId(), member));
        return membersById;
    }

    private Member matchingLoanMember(Loan loan, Map<String, Member> membersById) {
        Member member = membersById.get(loan.getMemberId());
        return member != null && loan.getTenantId().equals(member.getTenantId()) ? member : null;
    }

    private LoanResponse loanResponse(Loan loan) {
        return loanResponse(loan, null);
    }

    private LoanResponse loanResponse(Loan loan, Member member) {
        BigDecimal repaymentTotal = repaymentRepository.totalAmountByLoanId(loan.getId());
        return loanResponse(
                loan,
                member,
                repaymentRepository.countByLoanId(loan.getId()),
                repaymentTotal,
                scheduleRepository.findByLoanIdOrderByInstallmentNoAsc(loan.getId()));
    }

    private LoanResponse loanResponse(
            Loan loan,
            Member member,
            int repaymentCount,
            BigDecimal repaymentTotal,
            List<LoanRepaymentSchedule> schedules) {
        ScheduleSummary summary = scheduleSummary(loan, repaymentTotal, schedules);
        return LoanResponse.from(
                loan,
                repaymentCount,
                repaymentTotal,
                summary.scheduledInstallments(),
                summary.paidInstallments(),
                summary.arrearsInstallments(),
                summary.arrearsAmount(),
                summary.currentDueAmount(),
                summary.arrears1To30Amount(),
                summary.arrears31To60Amount(),
                summary.arrears61To90Amount(),
                summary.arrearsOver90Amount(),
                summary.oldestArrearsDays(),
                summary.nextDueDate(),
                summary.status(),
                member == null ? null : member.getFullName(),
                member == null ? null : member.getMembershipNo());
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
        return branchRepository.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, currentSession.user().getId()).stream()
                .map(Branch::getId)
                .toList();
    }

    private boolean canAccessLoan(AuthService.CurrentSession currentSession, Loan loan) {
        if (!canAccess(currentSession, loan.getTenantId())) return false;
        Member member = memberRepository.findById(loan.getMemberId()).orElse(null);
        return member != null && canAccessMemberBranch(currentSession, loan.getTenantId(), member);
    }

    private boolean canAccessMemberBranch(AuthService.CurrentSession currentSession, String tenantId, Member member) {
        List<String> scopedBranchIds = branchScope(currentSession, tenantId);
        return scopedBranchIds.isEmpty() || scopedBranchIds.contains(member.getBranchId());
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access loans for another tenant."));
    }

    private ResponseEntity<ApiErrorResponse> loanAccessDenied(AuthService.CurrentSession currentSession, Loan loan) {
        return canAccess(currentSession, loan.getTenantId()) ? branchAccessDenied() : tenantAccessDenied();
    }

    private ResponseEntity<ApiErrorResponse> branchAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", "Cannot access loans outside assigned branch scope."));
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

    private Sort sortBy(boolean platformAll, String requestedSort, String requestedDirection, Map<String, String> allowed, String fallback, Sort.Direction fallbackDirection) {
        String property = allowed.getOrDefault(requestedSort == null ? "" : requestedSort.trim(), fallback);
        Sort.Direction resolvedDirection = requestedDirection == null || requestedDirection.isBlank()
                ? fallbackDirection
                : ("desc".equalsIgnoreCase(requestedDirection) ? Sort.Direction.DESC : Sort.Direction.ASC);
        Sort sort = Sort.by(resolvedDirection, property);
        return platformAll && !"tenantId".equals(property) ? Sort.by(Sort.Direction.ASC, "tenantId").and(sort) : sort;
    }

    private ResponseEntity<ApiErrorResponse> accountingPeriodClosed(Instant postingDate) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Accounting period " + periodService.periodKey(postingDate) + " is closed."));
    }

    record CreateLoanRequest(
            String tenantId,
            @NotBlank String memberId,
            @NotBlank String product,
            @NotNull BigDecimal amount,
            BigDecimal interestRate,
            BigDecimal chargeFee,
            Integer repaymentMonths,
            String purpose,
            String applicationSource,
            String signedFormReference,
            LocalDate signedFormReceivedAt,
            String signedFormFileName,
            List<String> guarantorMemberIds,
            LocalDate signedDisbursementOn,
            String paperSignerOffice,
            Boolean treasurerConfirmedEligibility,
            String paidChannel) {
    }

    record AppraisalRequest(
            @NotBlank String recommendation,
            BigDecimal recommendedAmount,
            Integer recommendedTermMonths,
            String notes) {
    }

    record UpdateLoanStatusRequest(
            @NotBlank String status,
            String reason,
            String resolutionReference,
            String paperApprovalReference,
            String paperApprovalApprovers,
            @JsonProperty("paperApprovedByChairperson") Boolean paperApprovedByChairperson,
            @JsonProperty("paperApprovedByViceChairperson") Boolean paperApprovedByViceChairperson,
            @JsonProperty("paperApprovedBySecretary") Boolean paperApprovedBySecretary,
            @JsonProperty("paperApprovedByTreasurer") Boolean paperApprovedByTreasurer,
            @JsonProperty("paperApprovedByCommittee") Boolean paperApprovedByCommittee) {
    }

    record CreateGuarantorRequest(@NotBlank String memberId, BigDecimal guaranteedAmount) {
    }

    record ExtendLoanRequest(
            @NotNull Integer additionalMonths,
            BigDecimal chargeFee,
            String reason,
            Boolean requestedByMember) {
    }

    record TopUpLoanRequest(
            @NotNull BigDecimal amount,
            Integer repaymentMonths,
            BigDecimal interestRate,
            BigDecimal chargeFee,
            String reason) {
    }

    record GuarantorSignatureRequest(String signatureReference) {
    }

    record DisbursementRequest(
            String channel,
            String destinationReference,
            String idempotencyKey,
            String providerReference) {
    }

    record CreateRepaymentRequest(
            @NotNull BigDecimal amount,
            String channel,
            String reference,
            String narration) {
    }

    record RepaymentDecisionRequest(
            String status,
            String reason) {
    }

    record ReverseRepaymentRequest(
            @NotBlank @Size(min = 8, max = 240) String reason) {
    }

    private record ScheduleSummary(
            int scheduledInstallments,
            int paidInstallments,
            int arrearsInstallments,
            BigDecimal arrearsAmount,
            BigDecimal currentDueAmount,
            BigDecimal arrears1To30Amount,
            BigDecimal arrears31To60Amount,
            BigDecimal arrears61To90Amount,
            BigDecimal arrearsOver90Amount,
            int oldestArrearsDays,
            LocalDate nextDueDate,
            String status) {
    }

    record LoanImportTemplateResponse(
            String tenantId,
            String filename,
            String contentType,
            List<String> headers,
            List<LoanImportRow> sampleRows,
            String csv) {
    }

    record LoanImportRequest(
            String tenantId,
            Boolean dryRun,
            List<LoanImportRow> rows) {
    }

    record LoanImportRow(
            String membershipNo,
            String product,
            String originalAmount,
            String outstandingBalance,
            String repaymentMonths,
            String remainingMonths,
            String monthlyInstallment,
            String disbursedDate,
            String status,
            String purpose) {
    }

    record LoanImportError(
            int row,
            String field,
            String code,
            String message) {
    }

    record LoanImportResult(
            String tenantId,
            boolean dryRun,
            boolean valid,
            int totalRows,
            int createdCount,
            int skippedCount,
            List<LoanImportError> errors,
            List<LoanResponse> createdLoans) {
    }

    record LoanImportMatch(
            Loan loan,
            String field,
            String code,
            String error) {
    }

    record RepaymentImportTemplateResponse(
            String tenantId,
            String filename,
            String contentType,
            List<String> headers,
            List<RepaymentImportRow> sampleRows,
            String csv) {
    }

    record RepaymentImportRequest(
            String tenantId,
            Boolean dryRun,
            List<RepaymentImportRow> rows) {
    }

    record RepaymentImportRow(
            String membershipNo,
            String product,
            String loanDisbursedDate,
            String amount,
            String channel,
            String reference,
            String receivedDate,
            String narration) {
    }

    record RepaymentImportError(
            int row,
            String field,
            String code,
            String message) {
    }

    record RepaymentImportResult(
            String tenantId,
            boolean dryRun,
            boolean valid,
            int totalRows,
            int createdCount,
            int skippedCount,
            List<RepaymentImportError> errors,
            List<LoanRepaymentResponse> createdRepayments) {
    }
}
