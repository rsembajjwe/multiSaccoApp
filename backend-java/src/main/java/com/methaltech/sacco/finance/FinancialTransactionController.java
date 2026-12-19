package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.accounting.AccountingPeriodService;
import com.methaltech.sacco.accounting.MobileMoneyFinancialDecisionService;
import com.methaltech.sacco.accounting.MobileMoneyPaymentRequestLifecycleService;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.loan.LoanGuaranteeLiabilityService;
import com.methaltech.sacco.loan.LoanRepayment;
import com.methaltech.sacco.loan.LoanRepaymentRepository;
import com.methaltech.sacco.loan.LoanRepaymentRules;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.tenant.TenantMoneyFormatter;
import com.methaltech.sacco.tenant.CollectionMode;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import com.methaltech.sacco.tenant.SavingsWithdrawalPolicyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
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
@RequestMapping("/api/v1/financial-transactions")
class FinancialTransactionController {

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "savings_deposit",
            "share_purchase",
            "welfare_contribution",
            "loan_repayment",
            "withdrawal");
    private static final Set<String> ALLOWED_CHANNELS = Set.of(
            "mobile_money",
            "cash",
            "bank",
            "payroll_deduction");
    private static final Set<String> DECISION_STATUSES = Set.of("posted", "rejected");
    private static final List<String> OPENING_BALANCE_IMPORT_HEADERS = List.of(
            "membershipNo",
            "savingsBalance",
            "sharesBalance",
            "welfareBalance",
            "reference",
            "postingDate",
            "narration");
    private static final List<String> SAVINGS_IMPORT_HEADERS = List.of(
            "membershipNo", "amount", "postingDate", "reference", "channel", "narration");

    private final FinancialTransactionRepository transactionRepository;
    private final MemberRepository memberRepository;
    private final BranchRepository branchRepository;
    private final TenantService tenantService;
    private final TenantMoneyFormatter moneyFormatter;
    private final AuthService authService;
    private final AuditService auditService;
    private final AccountingPeriodService periodService;
    private final LoanRepository loanRepository;
    private final LoanRepaymentRepository loanRepaymentRepository;
    private final com.methaltech.sacco.member.MemberFundBalanceService memberFundBalanceService;
    private final FinancialProductSourceService financialProductSourceService;
    private final NotificationService notificationService;
    private final SubscriptionAccessService subscriptionAccessService;
    private final MobileMoneyFinancialDecisionService mobileMoneyFinancialDecisionService;
    private final MobileMoneyPaymentRequestLifecycleService mobileMoneyPaymentRequests;
    private final TreasuryCashPostingService treasuryCashPostingService;
    private final SavingsWithdrawalPolicyService savingsWithdrawalPolicyService;
    private final LoanGuaranteeLiabilityService loanGuaranteeLiabilityService;
    private final WithdrawalFeeService withdrawalFees;
    private final SharePurchaseService sharePurchases;
    private final AnnualDepositPolicyService annualDeposits;
    private final SplitCashDepositService splitCashDeposits;

    FinancialTransactionController(
            FinancialTransactionRepository transactionRepository,
            MemberRepository memberRepository,
            BranchRepository branchRepository,
            TenantService tenantService,
            TenantMoneyFormatter moneyFormatter,
            AuthService authService,
            AuditService auditService,
            AccountingPeriodService periodService,
            LoanRepository loanRepository,
            LoanRepaymentRepository loanRepaymentRepository,
            com.methaltech.sacco.member.MemberFundBalanceService memberFundBalanceService,
            FinancialProductSourceService financialProductSourceService,
            NotificationService notificationService,
            SubscriptionAccessService subscriptionAccessService,
            MobileMoneyFinancialDecisionService mobileMoneyFinancialDecisionService,
            MobileMoneyPaymentRequestLifecycleService mobileMoneyPaymentRequests,
            TreasuryCashPostingService treasuryCashPostingService,
            SavingsWithdrawalPolicyService savingsWithdrawalPolicyService,
            LoanGuaranteeLiabilityService loanGuaranteeLiabilityService, WithdrawalFeeService withdrawalFees,
            SharePurchaseService sharePurchases, AnnualDepositPolicyService annualDeposits,
            SplitCashDepositService splitCashDeposits) {
        this.transactionRepository = transactionRepository;
        this.memberRepository = memberRepository;
        this.branchRepository = branchRepository;
        this.tenantService = tenantService;
        this.moneyFormatter = moneyFormatter;
        this.authService = authService;
        this.auditService = auditService;
        this.periodService = periodService;
        this.loanRepository = loanRepository;
        this.loanRepaymentRepository = loanRepaymentRepository;
        this.memberFundBalanceService = memberFundBalanceService;
        this.financialProductSourceService = financialProductSourceService;
        this.notificationService = notificationService;
        this.subscriptionAccessService = subscriptionAccessService;
        this.mobileMoneyFinancialDecisionService = mobileMoneyFinancialDecisionService;
        this.mobileMoneyPaymentRequests = mobileMoneyPaymentRequests;
        this.treasuryCashPostingService = treasuryCashPostingService;
        this.savingsWithdrawalPolicyService = savingsWithdrawalPolicyService;
        this.sharePurchases = sharePurchases;
        this.annualDeposits = annualDeposits;
        this.splitCashDeposits = splitCashDeposits;
        this.loanGuaranteeLiabilityService = loanGuaranteeLiabilityService;
        this.withdrawalFees = withdrawalFees;
    }

    /** A product contribution type ({@code <ledgerCode>_contribution}) whose product is active. */
    private boolean isConfiguredFundContribution(String tenantId, String type) {
        return financialProductSourceService.isActiveProductContribution(tenantId, type);
    }

    @GetMapping
    ResponseEntity<?> listTransactions(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "sort", required = false) String sortBy,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "transactions:view")) {
            return authService.permissionRequired("transactions:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        String searchTerm = searchTerm(search);
        String categoryFilter = searchTerm(category);
        if (categoryFilter != null && !"contribution".equalsIgnoreCase(categoryFilter)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_TRANSACTION_CATEGORY", "Unsupported transaction category."));
        }
        boolean contributionsOnly = categoryFilter != null;
        List<String> branchScope = branchScope(currentSession, tenantId);

        // Opt-in pagination: only when the caller supplies page/size, so existing clients that expect
        // the full list are unaffected.
        if (PageParams.requested(page, size)) {
            Sort sort = sortBy(platformAll, sortBy, direction, Map.of(
                    "reference", "reference",
                    "postedAt", "postedAt",
                    "createdAt", "createdAt",
                    "type", "type",
                    "channel", "channel",
                    "amount", "amount",
                    "status", "status",
                    "memberId", "memberId",
                    "tenantId", "tenantId"), "createdAt", Sort.Direction.DESC);
            Pageable pageable = PageParams.toPageable(page, size, sort);
            Page<FinancialTransaction> result;
            if (contributionsOnly) {
                String contributionSearch = searchTerm == null ? "" : searchTerm;
                result = platformAll
                        ? transactionRepository.searchContributions(contributionSearch, pageable)
                        : (!branchScope.isEmpty()
                                ? transactionRepository.searchContributionsByTenantIdAndBranchIds(
                                        tenantId, branchScope, contributionSearch, pageable)
                                : transactionRepository.searchContributionsByTenantId(
                                        tenantId, contributionSearch, pageable));
            } else {
                result = platformAll
                        ? (searchTerm == null ? transactionRepository.findAll(pageable) : transactionRepository.searchAll(searchTerm, pageable))
                        : (!branchScope.isEmpty()
                                ? (searchTerm == null
                                        ? transactionRepository.findByTenantIdAndBranchIdIn(tenantId, branchScope, pageable)
                                        : transactionRepository.searchByTenantIdAndBranchIds(tenantId, branchScope, searchTerm, pageable))
                                : (searchTerm == null
                                        ? transactionRepository.findByTenantId(tenantId, pageable)
                                        : transactionRepository.searchByTenantId(tenantId, searchTerm, pageable)));
            }
            List<FinancialTransactionResponse> items = result.getContent().stream()
                    .map(FinancialTransactionResponse::from)
                    .toList();
            return ResponseEntity.ok(PagedResponse.of(
                    items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
        }

        List<FinancialTransaction> transactions = platformAll
                ? transactionRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : (!branchScope.isEmpty()
                        ? transactionRepository.findByTenantIdAndBranchIdInOrderByCreatedAtDesc(tenantId, branchScope)
                        : transactionRepository.findByTenantIdOrderByCreatedAtDesc(tenantId));
        if (searchTerm != null) {
            String needle = searchTerm.toLowerCase(Locale.ROOT);
            transactions = transactions.stream()
                    .filter(transaction -> searchable(transaction.getReference(), transaction.getExternalPaymentReference(),
                            transaction.getType(), transaction.getChannel(), transaction.getStatus(),
                            transaction.getNarration(), transaction.getMemberId()).contains(needle))
                    .toList();
        }
        if (contributionsOnly) {
            transactions = transactions.stream()
                    .filter(transaction -> isContributionType(transaction.getType()))
                    .toList();
        }

        return ResponseEntity.ok(ApiResponse.of(transactions.stream().map(FinancialTransactionResponse::from).toList()));
    }

    @PostMapping
    @Transactional
    ResponseEntity<?> createTransaction(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateTransactionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        String type = body.type().trim();
        boolean withdrawal = "withdrawal".equals(type);
        if (withdrawal && !authService.isTreasurer(currentSession.user())) {
            return withdrawalError(403, "TREASURER_REQUIRED", "Only the Treasurer can submit a withdrawal.");
        }
        boolean shares = "share_purchase".equals(financialProductSourceService.sourceTransactionType(tenantId, type));
        Member member = (withdrawal || shares
                ? memberRepository.lockWithdrawalMember(body.memberId().trim(), tenantId)
                : memberRepository.findById(body.memberId().trim()))
                .filter(candidate -> candidate.getTenantId().equals(tenantId))
                .orElse(null);
        if (member == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER", "Member does not exist for this tenant."));
        }

        String branchId = body.branchId() == null || body.branchId().isBlank() ? member.getBranchId() : body.branchId().trim();
        if (!branchId.equals(member.getBranchId())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "BRANCH_MEMBER_MISMATCH", "Transaction branch must match the member branch."));
        }
        if (!canAccessBranch(currentSession, tenantId, branchId)) {
            return branchAccessDenied();
        }
        if (branchRepository.findById(branchId)
                .filter(branch -> branch.getTenantId().equals(tenantId))
                .isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_BRANCH", "Branch does not exist for this tenant."));
        }

        if (!ALLOWED_TYPES.contains(type) && !isConfiguredFundContribution(tenantId, type)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_TRANSACTION_TYPE", "Unsupported transaction type."));
        }

        String channel = body.channel().trim();
        if (!ALLOWED_CHANNELS.contains(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_CHANNEL", "Unsupported payment channel."));
        }
        String externalReference = body.externalReference() == null ? "" : body.externalReference().trim();
        if (!withdrawal && "bank".equals(channel)) {
            if (externalReference.isBlank()) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                        400,
                        "DEPOSIT_SLIP_REFERENCE_REQUIRED",
                        "Enter the bank deposit-slip number or transaction reference."));
            }
            if (transactionRepository.existsByTenantIdAndChannelAndExternalPaymentReferenceIgnoreCase(
                    tenantId, channel, externalReference)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                        409,
                        "DUPLICATE_DEPOSIT_SLIP_REFERENCE",
                        "That bank deposit-slip reference has already been recorded for this SACCO."));
            }
        }
        ResponseEntity<?> memberAccess = memberPostingAccessCheck(member);
        if (memberAccess != null) return memberAccess;
        if ("withdrawal".equals(type)) {
            ResponseEntity<?> withdrawalAccess = withdrawalAccessCheck(tenantId);
            if (withdrawalAccess != null) return withdrawalAccess;
        }

        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_TRANSACTION_AMOUNT", "Amount must be greater than zero."));
        }

        if (withdrawal) {
            String form = body.authorizationReference() == null ? "" : body.authorizationReference().trim();
            if (!validWithdrawalForm(form)) return missingWithdrawalForm();
            if (!WithdrawalFeeService.money(body.amount(), withdrawalCurrencyDigits(tenantId))) return invalidWithdrawalAmount();
            var quote = WithdrawalFeeService.quote(withdrawalFees.tiers(tenantId), amount);
            if (!feeMatches(body.expectedFee(), quote.fee())) return withdrawalQuoteChanged();
            return submitWithdrawal(member, channel, quote, form, body.narration(), currentSession, request);
        }

        String reference = referenceForTenant(tenantId);
        FinancialTransaction transaction = new FinancialTransaction(
                "txn_" + UUID.randomUUID(),
                tenantId,
                branchId,
                member.getId(),
                type,
                channel,
                amount,
                reference,
                body.narration() == null ? "" : body.narration().trim(),
                currentSession.user().getId());
        if (!externalReference.isBlank()) transaction.recordExternalPaymentReference(externalReference);

        transaction.recordSharePurchaseDay(sharePurchases.reserve(tenantId, member.getId(), type, body.amount()));
        boolean cashTransaction = "cash".equals(channel);
        if (cashTransaction) {
            ResponseEntity<?> postingCheck = postTransaction(transaction, member, currentSession);
            if (postingCheck != null) return postingCheck;
        }
        transaction = transactionRepository.save(transaction);
        if (cashTransaction) {
            treasuryCashPostingService.recordCollection(
                    tenantId, member.getId(), amount, reference,
                    type.replace('_', ' ') + " - " + member.getFullName(),
                    currentSession.user(), request.getRemoteAddr());
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                (cashTransaction ? "Posted cash financial transaction " : "Submitted financial transaction ") + reference,
                "financial_transaction",
                transaction.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(FinancialTransactionResponse.from(transaction)));
    }

    @PostMapping("/share-deposits/quote")
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    ResponseEntity<?> quoteShareDeposit(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ShareDepositRequest body) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        String tenantId = session.user().getTenantId();
        var member = memberRepository.findByIdAndTenantId(body.memberId(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        return ResponseEntity.ok(ApiResponse.of(
                sharePurchases.quoteDeposit(tenantId, member.getId(), body.purpose(), body.amount())));
    }

    @PostMapping("/share-deposits")
    @Transactional
    ResponseEntity<?> postShareDeposit(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ShareDepositRequest body, HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        if (body.reference() == null || body.quoteToken() == null) return shareQuoteRequired();
        String tenantId = session.user().getTenantId();
        var member = memberRepository.lockWithdrawalMember(body.memberId(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        var existing = sharePurchases.receipt(tenantId, body.reference(), member.getId(), body.purpose(),
                body.amount(), "cash");
        if (existing != null) return ResponseEntity.ok(ApiResponse.of(ShareDepositReceipt.from(existing)));

        var quote = sharePurchases.quoteDeposit(tenantId, member.getId(), body.purpose(), body.amount());
        if (!quote.quoteToken().equals(body.quoteToken())) return shareQuoteRequired();
        var channelCheck = ensureCollectionChannelAllowed(tenantId, "cash");
        if (channelCheck != null) return channelCheck;
        if (periodService.isClosed(tenantId, Instant.now())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                    "ACCOUNTING_PERIOD_CLOSED", "Cash cannot be received in a closed accounting period."));
        }
        if (!sharePurchases.reserveReceipt(tenantId, body.reference(), member.getId(), quote, "cash", null)) {
            var concurrent = sharePurchases.receipt(tenantId, body.reference(), member.getId(), body.purpose(),
                    body.amount(), "cash");
            if (concurrent == null) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                        "SHARE_DEPOSIT_ALREADY_PROCESSING",
                        "This share deposit is already being processed. Refresh before trying again."));
            }
            return ResponseEntity.ok(ApiResponse.of(ShareDepositReceipt.from(concurrent)));
        }

        for (int index = 0; index < quote.slots().size(); index++) {
            var slot = quote.slots().get(index);
            String reference = body.reference() + "-S" + (index + 1);
            String transactionId = null;
            if (slot.date().equals(quote.date())) {
                var transaction = new FinancialTransaction("txn_" + UUID.randomUUID(), tenantId, member.getBranchId(),
                        member.getId(), quote.purpose(), "cash", quote.unitPrice(), reference,
                        "Funded share deposit · " + body.reference(), session.user().getId());
                transaction.recordSharePurchaseSlot(slot.date(), 1);
                ResponseEntity<?> result = postTransaction(transaction, member, session);
                if (result != null) {
                    TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                    return result;
                }
                transactionRepository.save(transaction);
                transactionId = transaction.getId();
            }
            sharePurchases.recordFundedSlot(tenantId, member.getId(), body.reference(), reference,
                    session.user().getId(), quote, slot, transactionId, "cash", null);
            treasuryCashPostingService.recordCollection(tenantId, member.getId(), quote.unitPrice(), reference,
                    "Funded share for " + slot.date() + " · " + body.reference(),
                    session.user(), request.getRemoteAddr());
        }
        auditService.record(tenantId, session.user(), "Posted funded share deposit " + body.reference(),
                "share_deposit_receipt", body.reference(), request.getRemoteAddr());
        var receipt = sharePurchases.receipt(tenantId, body.reference(), member.getId(), body.purpose(),
                body.amount(), "cash");
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(ShareDepositReceipt.from(receipt)));
    }

    @GetMapping("/split-cash-deposits/options")
    @Transactional(readOnly = true)
    ResponseEntity<?> splitCashDepositOptions(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam String memberId) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        String tenantId = session.user().getTenantId();
        var member = memberId == null || memberId.isBlank()
                ? null
                : memberRepository.findByIdAndTenantId(memberId.trim(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        return ResponseEntity.ok(ApiResponse.of(splitCashDeposits.options(tenantId, member.getId())));
    }

    @GetMapping("/split-cash-deposits/receipts")
    @Transactional(readOnly = true)
    ResponseEntity<?> splitCashDepositReceipts(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam String memberId) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user())
                || !authService.hasPermission(session.user(), "transactions:view")) {
            return authService.treasurerRequired();
        }
        String tenantId = session.user().getTenantId();
        var member = memberId == null || memberId.isBlank()
                ? null
                : memberRepository.findByIdAndTenantId(memberId.trim(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        return ResponseEntity.ok(ApiResponse.of(splitCashDeposits.receipts(tenantId, member.getId())));
    }

    @PostMapping("/split-cash-deposits/quote")
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    ResponseEntity<?> quoteSplitCashDeposit(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody SplitCashDepositRequest body) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        String tenantId = session.user().getTenantId();
        var member = memberRepository.findByIdAndTenantId(body.memberId(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        if (body.allocations() != null && !body.allocations().isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(
                    splitCashDeposits.quote(tenantId, member.getId(), body.amount(), body.allocations())));
        }
        return ResponseEntity.ok(ApiResponse.of(
                annualDeposits.quote(tenantId, member.getId(), body.amount(), body.includeShareSelected())));
    }

    @PostMapping("/split-cash-deposits")
    @Transactional
    ResponseEntity<?> postSplitCashDeposit(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody SplitCashDepositRequest body, HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        if (body.reference() == null || body.quoteToken() == null) return splitQuoteRequired();
        String tenantId = session.user().getTenantId();
        var member = memberRepository.lockWithdrawalMember(body.memberId(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        if (body.allocations() != null && !body.allocations().isEmpty()) {
            return postExplicitSplitCashDeposit(body, request, session, tenantId, member);
        }
        var receipt = new SplitCashReceipt(body.reference(), body.amount());
        if (annualDeposits.receiptExists(
                tenantId, body.reference(), member.getId(), body.amount(), body.includeShareSelected())) {
            return ResponseEntity.ok(ApiResponse.of(receipt));
        }
        var quote = annualDeposits.quote(tenantId, member.getId(), body.amount(), body.includeShareSelected());
        if (!quote.quoteToken().equals(body.quoteToken())) return splitQuoteRequired();
        if (!quote.shareSlots().isEmpty()) {
            var channelCheck = ensureCollectionChannelAllowed(tenantId, "cash");
            if (channelCheck != null) return channelCheck;
            if (periodService.isClosed(tenantId, Instant.now())) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                        "ACCOUNTING_PERIOD_CLOSED", "Cash cannot be received in a closed accounting period."));
            }
        }
        if (!annualDeposits.reserveReceipt(
                tenantId, body.reference(), member.getId(), body.amount(), body.includeShareSelected())) {
            annualDeposits.receiptExists(
                    tenantId, body.reference(), member.getId(), body.amount(), body.includeShareSelected());
            return ResponseEntity.ok(ApiResponse.of(receipt));
        }
        var prepaidSlots = quote.shareSlots();
        for (int i = 0; i < prepaidSlots.size(); i++) {
            var slot = prepaidSlots.get(i);
            String reference = body.reference() + "-S" + (i + 1);
            String userId = session.user().getId();
            String transactionId = null;
            if (slot.date().equals(quote.date())) {
                var transaction = new FinancialTransaction("txn_" + UUID.randomUUID(), tenantId, member.getBranchId(),
                        member.getId(), quote.sharePurpose(), "cash", quote.sharePrice(), reference,
                        "Prepaid shares · " + body.reference(), userId);
                transaction.recordSharePurchaseSlot(slot.date(), slot.index());
                var result = postTransaction(transaction, member, session);
                if (result != null) {
                    org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                    return result;
                }
                transactionRepository.save(transaction);
                transactionId = transaction.getId();
            }
            annualDeposits.recordPrepaidSlot(tenantId, member.getId(), body.reference(), reference, userId, quote, slot, transactionId);
            treasuryCashPostingService.recordCollection(tenantId, member.getId(), quote.sharePrice(), reference,
                    "Prepaid share for " + slot.date() + " · " + body.reference(), session.user(), request.getRemoteAddr());
        }
        for (int i = 0; i < quote.allocations().size(); i++) {
            var line = quote.allocations().get(i);
            String reference = body.reference() + "-" + (i + 1);
            var transaction = new FinancialTransaction("txn_" + UUID.randomUUID(), tenantId, member.getBranchId(),
                    member.getId(), line.purpose(), "cash", line.amount(), reference,
                    "Split cash deposit " + body.reference(), session.user().getId());
            ResponseEntity<?> result = postTransaction(transaction, member, session);
            if (result != null) {
                org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return result;
            }
            transactionRepository.save(transaction);
            treasuryCashPostingService.recordCollection(tenantId, member.getId(), line.amount(), reference,
                    line.name() + " - split cash deposit " + body.reference(), session.user(), request.getRemoteAddr());
        }
        auditService.record(tenantId, session.user(), "Posted split cash deposit " + body.reference(),
                "split_cash_receipt", body.reference(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(receipt));
    }

    @PostMapping("/split-cash-deposits/{reference}/reversal")
    @Transactional
    ResponseEntity<?> reverseSplitCashDeposit(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String reference,
            @Valid @RequestBody ReverseTransactionRequest body,
            HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user())
                || !authService.hasPermission(session.user(), "transactions:create")
                || !authService.hasPermission(session.user(), "transactions:approve")) {
            return authService.treasurerRequired();
        }
        if (!ReferenceNumbers.isSplitCashReference(reference)) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_SPLIT_CASH_REFERENCE", "Choose a valid split cash receipt."));
        }

        String tenantId = session.user().getTenantId();
        var receipt = splitCashDeposits.lockReceipt(tenantId, reference);
        if (receipt == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiErrorResponse.of(
                    404, "SPLIT_CASH_RECEIPT_NOT_FOUND", "Split cash receipt not found for this SACCO."));
        }
        var member = memberRepository.lockWithdrawalMember(receipt.memberId(), tenantId).orElse(null);
        ResponseEntity<?> access = splitCashMemberAccess(session, member);
        if (access != null) return access;
        if (receipt.reversedAt() != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "SPLIT_CASH_RECEIPT_ALREADY_REVERSED", "This split cash receipt has already been reversed."));
        }
        Instant reversedAt = Instant.now();
        if (periodService.isClosed(tenantId, reversedAt)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "ACCOUNTING_PERIOD_CLOSED",
                    "Accounting period " + periodService.periodKey(reversedAt) + " is closed."));
        }

        List<FinancialTransaction> transactions = transactionRepository.lockSplitReceiptTransactions(
                tenantId, reference + "-");
        List<SplitCashDepositService.ShareSlot> shareSlots = splitCashDeposits.lockShareSlots(tenantId, reference);
        if (transactions.isEmpty() && shareSlots.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "SPLIT_CASH_REVERSAL_DATA_MISSING",
                    "The allocations for this split cash receipt could not be verified."));
        }

        Set<String> transactionIds = transactions.stream().map(FinancialTransaction::getId).collect(java.util.stream.Collectors.toSet());
        Set<String> postedShareTransactionIds = shareSlots.stream()
                .map(SplitCashDepositService.ShareSlot::postedTransactionId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        boolean missingPostedShare = shareSlots.stream()
                .anyMatch(slot -> slot.postedTransactionId() != null
                        && !transactionIds.contains(slot.postedTransactionId()));
        boolean missingShareSlot = transactions.stream()
                .anyMatch(transaction -> transaction.getReference().startsWith(reference + "-S")
                        && !postedShareTransactionIds.contains(transaction.getId()));
        BigDecimal verifiedAmount = transactions.stream()
                .filter(transaction -> !postedShareTransactionIds.contains(transaction.getId()))
                .map(FinancialTransaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(shareSlots.stream().map(SplitCashDepositService.ShareSlot::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
        if (missingPostedShare || missingShareSlot || verifiedAmount.compareTo(receipt.amount()) != 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "SPLIT_CASH_REVERSAL_DATA_MISSING",
                    "The linked allocations do not reconcile to the receipt total. No reversal was made."));
        }

        int reversedTransactions = 0;
        for (FinancialTransaction transaction : transactions) {
            if (transactionRepository.existsByOriginalTransactionId(transaction.getId())) continue;
            ResponseEntity<?> result = reversePostedTransaction(
                    transaction, body.reason(), session, request, true);
            if (!result.getStatusCode().is2xxSuccessful()) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return result;
            }
            reversedTransactions++;
        }

        int cancelledShareSlots = 0;
        for (SplitCashDepositService.ShareSlot slot : shareSlots) {
            if (slot.postedTransactionId() != null || slot.reversedAt() != null) continue;
            if (!treasuryCashPostingService.recordCollectionReversal(
                    tenantId,
                    member.getId(),
                    slot.transactionReference(),
                    referenceWithSuffix(slot.transactionReference(), "-REV"),
                    session.user(),
                    request.getRemoteAddr())) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                        409, "SPLIT_CASH_ENTRY_MISMATCH",
                        "A scheduled share cash-book entry could not be matched. No reversal was made."));
            }
            cancelledShareSlots++;
        }

        String reason = body.reason().trim();
        splitCashDeposits.markReversed(
                tenantId, reference, session.user().getId(), reason, reversedAt);
        auditService.record(
                tenantId,
                session.user(),
                "Reversed split cash receipt " + reference,
                "split_cash_receipt",
                reference,
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new SplitCashReversalReceipt(
                reference,
                ReceiptNumbers.fromReference(reference),
                receipt.amount(),
                reversedAt,
                reversedTransactions,
                cancelledShareSlots)));
    }

    private ResponseEntity<?> postExplicitSplitCashDeposit(
            SplitCashDepositRequest body,
            HttpServletRequest request,
            AuthService.CurrentSession session,
            String tenantId,
            Member member) {
        var receipt = new SplitCashReceipt(body.reference(), body.amount());
        if (splitCashDeposits.receiptExists(
                tenantId, body.reference(), member.getId(), body.amount(), body.quoteToken())) {
            return ResponseEntity.ok(ApiResponse.of(receipt));
        }

        var quote = splitCashDeposits.quote(tenantId, member.getId(), body.amount(), body.allocations());
        if (!quote.quoteToken().equals(body.quoteToken())) return splitQuoteRequired();
        ResponseEntity<?> channelCheck = ensureCollectionChannelAllowed(tenantId, "cash");
        if (channelCheck != null) return channelCheck;
        if (periodService.isClosed(tenantId, Instant.now())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "ACCOUNTING_PERIOD_CLOSED", "Cash cannot be received in a closed accounting period."));
        }
        if (!splitCashDeposits.reserveReceipt(tenantId, body.reference(), member.getId(), quote)) {
            splitCashDeposits.receiptExists(
                    tenantId, body.reference(), member.getId(), body.amount(), body.quoteToken());
            return ResponseEntity.ok(ApiResponse.of(receipt));
        }

        int allocationSequence = 0;
        int shareSequence = 0;
        String userId = session.user().getId();
        for (SplitCashDepositService.Allocation allocation : quote.allocations()) {
            allocationSequence++;
            if ("shares".equals(allocation.category())) {
                for (SplitCashDepositService.Slot slot : allocation.shareSlots()) {
                    String reference = body.reference() + "-S" + (++shareSequence);
                    String transactionId = null;
                    if (slot.date().equals(SharePurchaseService.today())) {
                        var transaction = new FinancialTransaction(
                                "txn_" + UUID.randomUUID(),
                                tenantId,
                                member.getBranchId(),
                                member.getId(),
                                allocation.purpose(),
                                "cash",
                                allocation.unitPrice(),
                                reference,
                                allocation.name() + " · split cash deposit " + body.reference(),
                                userId);
                        transaction.recordSharePurchaseSlot(slot.date(), 1);
                        ResponseEntity<?> result = postTransaction(transaction, member, session);
                        if (result != null) {
                            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                            return result;
                        }
                        transactionRepository.save(transaction);
                        transactionId = transaction.getId();
                    }
                    splitCashDeposits.recordShareSlot(
                            tenantId,
                            member.getId(),
                            body.reference(),
                            reference,
                            userId,
                            allocation,
                            slot,
                            transactionId);
                    treasuryCashPostingService.recordCollection(
                            tenantId,
                            member.getId(),
                            allocation.unitPrice(),
                            reference,
                            allocation.name() + " share for " + slot.date() + " · " + body.reference(),
                            session.user(),
                            request.getRemoteAddr());
                }
                continue;
            }

            String reference = body.reference() + "-A" + allocationSequence;
            var transaction = new FinancialTransaction(
                    "txn_" + UUID.randomUUID(),
                    tenantId,
                    member.getBranchId(),
                    member.getId(),
                    allocation.purpose(),
                    "cash",
                    allocation.amount(),
                    reference,
                    allocation.name() + " · split cash deposit " + body.reference(),
                    userId);
            ResponseEntity<?> result = "loan".equals(allocation.category())
                    ? postTransaction(transaction, member, session, userId, allocation.loanId())
                    : postTransaction(transaction, member, session);
            if (result != null) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return result;
            }
            transactionRepository.save(transaction);
            treasuryCashPostingService.recordCollection(
                    tenantId,
                    member.getId(),
                    allocation.amount(),
                    reference,
                    allocation.name() + " - split cash deposit " + body.reference(),
                    session.user(),
                    request.getRemoteAddr());
        }
        auditService.record(
                tenantId,
                session.user(),
                "Posted explicit split cash deposit " + body.reference(),
                "split_cash_receipt",
                body.reference(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(receipt));
    }

    private ResponseEntity<?> splitCashMemberAccess(AuthService.CurrentSession session, Member member) {
        if (member == null) return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member not found for this SACCO."));
        if (!canAccessBranch(session, member.getTenantId(), member.getBranchId())) return branchAccessDenied();
        return memberPostingAccessCheck(member);
    }

    private static ResponseEntity<?> splitQuoteRequired() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "SPLIT_QUOTE_CHANGED",
                "Preview the current allocation before posting this deposit."));
    }

    private static ResponseEntity<?> shareQuoteRequired() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "SHARE_QUOTE_CHANGED",
                "Preview the current share dates before posting this deposit."));
    }

    record ShareDepositRequest(@NotBlank String memberId, @NotBlank @Size(max = 100) String purpose,
            @NotNull @jakarta.validation.constraints.DecimalMin("0.01")
            @jakarta.validation.constraints.Digits(integer = 16, fraction = 2) BigDecimal amount,
            @jakarta.validation.constraints.Pattern(regexp = "SHARE-[A-F0-9]{16,32}") String reference,
            @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{64}") String quoteToken) {}
    record ShareDepositReceipt(String reference, String receiptNo, BigDecimal amount, BigDecimal unitPrice, int shareUnits,
            LocalDate firstPurchaseDay, LocalDate lastPurchaseDay) {
        static ShareDepositReceipt from(SharePurchaseService.DepositReceipt receipt) {
            return new ShareDepositReceipt(receipt.reference(), ReceiptNumbers.fromReference(receipt.reference()),
                    receipt.amount(), receipt.unitPrice(),
                    receipt.shareUnits(), receipt.firstPurchaseDay(), receipt.lastPurchaseDay());
        }
    }

    record SplitCashDepositRequest(@NotBlank String memberId,
            @NotNull @jakarta.validation.constraints.DecimalMin("0.01")
            @jakarta.validation.constraints.Digits(integer = 16, fraction = 2) BigDecimal amount,
            Boolean includeShare,
            @Valid @Size(max = 100) List<SplitCashDepositService.AllocationRequest> allocations,
            @jakarta.validation.constraints.Pattern(regexp = ReferenceNumbers.SPLIT_CASH_REFERENCE_PATTERN) String reference,
            @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{64}") String quoteToken) {
        boolean includeShareSelected() {
            return Boolean.TRUE.equals(includeShare);
        }
    }
    record SplitCashReceipt(String reference, String receiptNo, BigDecimal amount) {
        SplitCashReceipt(String reference, BigDecimal amount) {
            this(reference, ReceiptNumbers.fromReference(reference), amount);
        }
    }
    record SplitCashReversalReceipt(String reference, String receiptNo, BigDecimal amount, Instant reversedAt,
            int reversedTransactions, int cancelledShareSlots) {}

    @GetMapping("/withdrawals/fees")
    ResponseEntity<?> withdrawalFeeSchedule(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isChairperson(session.user()) && !authService.isTreasurer(session.user())) {
            return withdrawalError(403, "WITHDRAWAL_FEE_ACCESS_DENIED", "Only the Chairperson or Treasurer can view this schedule.");
        }
        return ResponseEntity.ok(ApiResponse.of(withdrawalFees.tiers(session.user().getTenantId())));
    }

    @org.springframework.web.bind.annotation.PutMapping("/withdrawals/fees")
    @Transactional
    ResponseEntity<?> updateWithdrawalFeeSchedule(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody WithdrawalFeeSchedule body, HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isChairperson(session.user())) {
            return withdrawalError(403, "CHAIRPERSON_REQUIRED", "Only the Chairperson can change withdrawal fees.");
        }
        String tenantId = session.user().getTenantId();
        List<WithdrawalFeeService.Tier> updated;
        try {
            updated = withdrawalFees.replace(tenantId, body.tiers(), withdrawalCurrencyDigits(tenantId));
        } catch (IllegalArgumentException invalid) {
            return withdrawalError(400, "INVALID_WITHDRAWAL_FEE_SCHEDULE", invalid.getMessage());
        }
        auditService.record(tenantId, session.user(), "Updated withdrawal fee schedule (" + updated.size() + " ranges)",
                "withdrawal_fee_schedule", tenantId, request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(new WithdrawalFeeSchedule(updated)));
    }

    @GetMapping("/withdrawals/quote")
    ResponseEntity<?> withdrawalQuote(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam BigDecimal amount) {
        var session = authService.currentSession(authorization);
        ResponseEntity<?> access = withdrawalTreasurerAccess(session);
        if (access != null) return access;
        String tenantId = session.user().getTenantId();
        if (!WithdrawalFeeService.money(amount, withdrawalCurrencyDigits(tenantId)) || amount.signum() == 0) {
            return invalidWithdrawalAmount();
        }
        return ResponseEntity.ok(ApiResponse.of(WithdrawalFeeService.quote(withdrawalFees.tiers(tenantId), amount)));
    }

    private int withdrawalCurrencyDigits(String tenantId) {
        return tenantService.findById(tenantId).map(tenant -> Math.max(0, Math.min(tenant.currencyDigits(), 2))).orElse(0);
    }

    private static ResponseEntity<?> invalidWithdrawalAmount() {
        return withdrawalError(400, "INVALID_WITHDRAWAL_AMOUNT", "Enter a positive amount using the SACCO currency precision.");
    }

    private static boolean feeMatches(BigDecimal expected, BigDecimal fee) {
        return (expected == null ? BigDecimal.ZERO : expected).compareTo(fee) == 0;
    }

    private static ResponseEntity<?> withdrawalQuoteChanged() {
        return withdrawalError(409, "WITHDRAWAL_PREVIEW_CHANGED", "Balances or fees have changed. Refresh and review the withdrawal.");
    }

    record WithdrawalFeeSchedule(List<WithdrawalFeeService.Tier> tiers) {}

    @GetMapping("/withdrawals/preview")
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    ResponseEntity<?> withdrawalPreview(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        ResponseEntity<?> access = withdrawalTreasurerAccess(session);
        if (access != null) return access;
        String tenantId = session.user().getTenantId();
        var tiers = withdrawalFees.tiers(tenantId);
        int digits = withdrawalCurrencyDigits(tenantId);
        var funds = financialProductSourceService.fundProducts(tenantId);
        var balancesByMember = memberFundBalanceService.balancesByMember(tenantId);
        return ResponseEntity.ok(ApiResponse.of(withdrawalMembers(session).stream().map(member -> {
            var quote = WithdrawalFeeService.maximum(tiers, availableForWithdrawal(member), digits);
            return new WithdrawalPreview(member.getId(), member.getMembershipNo(), member.getFullName(),
                    member.getSavingsBalance(), quote.payout(), quote.fee(), quote.totalDebit(),
                    member.getSharesBalance(), member.getWelfareBalance(),
                    WithdrawalProductBalances.forMember(member, funds,
                            balancesByMember.getOrDefault(member.getId(), List.of())));
        }).toList()));
    }

    @PostMapping("/withdrawals/bulk")
    @Transactional
    ResponseEntity<?> bulkWithdrawals(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody BulkWithdrawalRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        ResponseEntity<?> access = withdrawalTreasurerAccess(session);
        if (access != null) return access;
        String tenantId = session.user().getTenantId();
        String form = body.authorizationReference() == null ? "" : body.authorizationReference().trim();
        if (!validWithdrawalForm(form)) return missingWithdrawalForm();
        if (!"cash".equals(body.channel()) && !"bank".equals(body.channel())) {
            return withdrawalError(400, "INVALID_PAYMENT_CHANNEL", "Select cash or bank for bulk withdrawals.");
        }
        ResponseEntity<?> window = withdrawalAccessCheck(tenantId);
        if (window != null) return window;
        var tiers = withdrawalFees.tiers(tenantId);
        int digits = withdrawalCurrencyDigits(tenantId);
        var selected = new LinkedHashMap<Member, WithdrawalFeeService.Quote>();
        List<String> branches = branchScope(session, tenantId);
        List<String> ids = branches.isEmpty() ? memberRepository.withdrawalMemberIds(tenantId)
                : memberRepository.withdrawalMemberIdsForBranches(tenantId, branches);
        for (String id : ids) {
            Member member = memberRepository.lockWithdrawalMember(id, tenantId).orElseThrow();
            if (!branches.isEmpty() && !branches.contains(member.getBranchId())) {
                return branchAccessDenied();
            }
            var quote = WithdrawalFeeService.maximum(tiers, availableForWithdrawal(member), digits);
            if (quote.payout().signum() > 0) selected.put(member, quote);
        }
        if (body.expectedAmounts() == null || selected.size() != body.expectedAmounts().size()
                || selected.entrySet().stream().anyMatch(entry -> {
                    String id = entry.getKey().getId();
                    var quote = entry.getValue();
                    BigDecimal expectedFee = body.expectedFees() == null ? null : body.expectedFees().get(id);
                    return !feeMatches(body.expectedAmounts().get(id), quote.payout()) || !feeMatches(expectedFee, quote.fee());
                })) {
            return withdrawalQuoteChanged();
        }
        if (selected.isEmpty()) {
            return withdrawalError(409, "NO_WITHDRAWABLE_SAVINGS", "No members have savings available to withdraw.");
        }
        for (var row : selected.entrySet()) {
            ResponseEntity<?> submitted = submitWithdrawal(row.getKey(), body.channel(), row.getValue(),
                    form, "Bulk savings withdrawal", session, request);
            if (submitted.getStatusCode() == HttpStatus.OK) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return withdrawalError(409, "AUTHORIZATION_ALREADY_USED", "This signed register has already been used for an included member.");
            }
            if (!submitted.getStatusCode().is2xxSuccessful()) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return submitted;
            }
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(Map.of("submitted", selected.size())));
    }

    private List<Member> withdrawalMembers(AuthService.CurrentSession session) {
        String tenantId = session.user().getTenantId();
        List<String> branches = branchScope(session, tenantId);
        return branches.isEmpty()
                ? memberRepository.findByTenantIdOrderByMembershipNoAsc(tenantId)
                : memberRepository.findByTenantIdAndBranchIdInOrderByMembershipNoAsc(tenantId, branches);
    }

    private ResponseEntity<?> withdrawalTreasurerAccess(AuthService.CurrentSession session) {
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || session.user().getTenantId() == null) {
            return withdrawalError(403, "TREASURER_REQUIRED", "Only the Treasurer can submit withdrawals.");
        }
        return postingAuthorization(session);
    }

    private BigDecimal availableForWithdrawal(Member member) {
        if (!"active".equals(member.getStatus()) || memberPostingAccessCheck(member) != null
                || transactionRepository.existsByTenantIdAndMemberIdAndTypeAndStatus(
                        member.getTenantId(), member.getId(), "withdrawal", "pending_approval")) {
            return BigDecimal.ZERO;
        }
        return loanGuaranteeLiabilityService.withdrawableSavings(member);
    }

    private ResponseEntity<?> submitWithdrawal(Member member, String channel, WithdrawalFeeService.Quote quote, String form,
            String narration, AuthService.CurrentSession session, HttpServletRequest request) {
        String tenantId = member.getTenantId();
        if (!"cash".equals(channel) && !"bank".equals(channel)) {
            return withdrawalError(400, "INVALID_PAYMENT_CHANNEL", "Select cash or bank for a withdrawal.");
        }
        BigDecimal amount = quote.payout();
        var existing = transactionRepository.findByTenantIdAndMemberIdAndWithdrawalAuthorizationReference(
                tenantId, member.getId(), form);
        if (existing.isPresent()) {
            FinancialTransaction previous = existing.get();
            if (!previous.getChannel().equals(channel) || previous.getAmount().compareTo(amount) != 0 || previous.getWithdrawalFee().compareTo(quote.fee()) != 0) {
                return withdrawalError(409, "AUTHORIZATION_ALREADY_USED", "This signed form reference has already been used.");
            }
            return ResponseEntity.ok(ApiResponse.of(FinancialTransactionResponse.from(previous)));
        }
        ResponseEntity<?> channelCheck = ensureCollectionChannelAllowed(tenantId, channel);
        if (channelCheck != null) return channelCheck;
        if (quote.totalDebit().compareTo(availableForWithdrawal(member)) > 0) {
            return withdrawalError(409, "INSUFFICIENT_WITHDRAWABLE_SAVINGS",
                    "The member cannot cover the payout and fee after holds and guarantees, or already has a pending withdrawal.");
        }
        FinancialTransaction transaction = new FinancialTransaction("txn_" + UUID.randomUUID(), tenantId,
                member.getBranchId(), member.getId(), "withdrawal", channel, amount, referenceForTenant(tenantId),
                narration == null ? "" : narration.trim(), session.user().getId());
        transaction.recordWithdrawalAuthorization(form, quote.fee());
        ResponseEntity<?> postingCheck = postTransaction(transaction, member, session, null);
        if (postingCheck != null) return postingCheck;
        transactionRepository.save(transaction);
        if ("cash".equals(channel)) {
            treasuryCashPostingService.recordMemberPayout(tenantId, member.getId(), amount,
                    transaction.getReference(), "Member withdrawal - " + member.getFullName(),
                    session.user(), request.getRemoteAddr());
        }
        auditService.record(tenantId, session.user(), "Posted signed withdrawal " + transaction.getReference(),
                "financial_transaction", transaction.getId(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(FinancialTransactionResponse.from(transaction)));
    }

    private static boolean validWithdrawalForm(String form) {
        return !form.isBlank() && form.length() <= 120;
    }

    private static ResponseEntity<?> missingWithdrawalForm() {
        return withdrawalError(400, "SIGNED_AUTHORIZATION_REQUIRED",
                "Enter the signed withdrawal authorization reference (up to 120 characters).");
    }

    private static ResponseEntity<?> withdrawalError(int status, String code, String message) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(status, code, message));
    }

    record WithdrawalPreview(String memberId, String membershipNo, String memberName,
            BigDecimal savingsBalance, BigDecimal maximumWithdrawal, BigDecimal fee, BigDecimal totalDebit,
            BigDecimal sharesBalance, BigDecimal welfareBalance, List<WithdrawalProductBalances.Balance> products) {}

    record BulkWithdrawalRequest(String authorizationReference, String channel,
            Map<String, BigDecimal> expectedAmounts, Map<String, BigDecimal> expectedFees) {
        BulkWithdrawalRequest(String authorizationReference, String channel, Map<String, BigDecimal> expectedAmounts) {
            this(authorizationReference, channel, expectedAmounts, null);
        }
    }

    @GetMapping("/approval-queue")
    ResponseEntity<?> platformApprovalQueue(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String tenantId,
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())) return tenantAccessDenied();
        if (!authService.hasPermission(currentSession.user(), "transactions:view")) {
            return authService.permissionRequired("transactions:view");
        }

        String channelFilter = searchTerm(channel);
        if (channelFilter != null && !ALLOWED_CHANNELS.contains(channelFilter)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_CHANNEL", "Unsupported payment channel."));
        }
        String tenantFilter = searchTerm(tenantId);
        if (tenantFilter != null && tenantService.findById(tenantFilter).isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_TENANT", "Organization does not exist."));
        }

        Pageable pageable = PageParams.toPageable(
                page,
                size,
                Sort.by(Sort.Direction.ASC, "createdAt").and(Sort.by(Sort.Direction.ASC, "id")));
        Page<FinancialTransaction> result = transactionRepository.findPlatformApprovalQueue(
                tenantFilter,
                channelFilter,
                approvalSearchTerm(search),
                pageable);
        Set<String> tenantIds = result.getContent().stream().map(FinancialTransaction::getTenantId).collect(java.util.stream.Collectors.toSet());
        Map<String, TenantResponse> tenants = tenantService.findByIds(tenantIds);
        Map<String, Member> members = new HashMap<>();
        memberRepository.findAllById(result.getContent().stream().map(FinancialTransaction::getMemberId).toList())
                .forEach(member -> members.put(member.getId(), member));
        List<PlatformFinancialApprovalResponse> items = result.getContent().stream()
                .map(transaction -> PlatformFinancialApprovalResponse.from(
                        transaction,
                        tenants.get(transaction.getTenantId()),
                        members.get(transaction.getMemberId())))
                .toList();
        return ResponseEntity.ok(PagedResponse.of(
                items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/approval-summary")
    ResponseEntity<?> platformApprovalSummary(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())) return tenantAccessDenied();
        if (!authService.hasPermission(currentSession.user(), "transactions:view")) {
            return authService.permissionRequired("transactions:view");
        }

        String pending = "pending_approval";
        return ResponseEntity.ok(ApiResponse.of(new PlatformFinancialApprovalSummary(
                transactionRepository.countByStatus(pending),
                transactionRepository.countByStatusAndChannel(pending, "mobile_money"),
                transactionRepository.countByStatusAndMakerUserIdNot(pending, currentSession.user().getId()),
                transactionRepository.sumAmountByStatus(pending),
                transactionRepository.oldestCreatedAtByStatus(pending),
                authService.canPostSaccoFunds(currentSession.user()))));
    }

    private ResponseEntity<?> memberDepositAccessCheck(Member member) {
        SubscriptionAccessService.MemberDepositAccess access = subscriptionAccessService.memberDepositAccess(member);
        if (access.allowed()) return null;
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, access.code(), access.message()));
    }

    private ResponseEntity<?> memberPostingAccessCheck(Member member) {
        if (!isActiveForPosting(member)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_NOT_ACTIVE",
                            "Transactions cannot be posted for an inactive, suspended, exited, or rejected member."));
        }
        return memberDepositAccessCheck(member);
    }

    static boolean isActiveForPosting(Member member) {
        return member != null && "active".equalsIgnoreCase(member.getStatus());
    }

    private ResponseEntity<?> withdrawalAccessCheck(String tenantId) {
        SavingsWithdrawalPolicyService.WithdrawalWindow window = savingsWithdrawalPolicyService.current(tenantId);
        if (window.allowed()) return null;
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "SAVINGS_WITHDRAWAL_WINDOW_CLOSED",
                        "Annual savings withdrawals are closed. The next window opens on " + window.nextOpensOn() + "."));
    }

    @GetMapping("/opening-balances/import-template")
    ResponseEntity<?> openingBalanceImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Member sampleMember = memberRepository.findFirstByTenantIdOrderByMembershipNoAsc(tenantId).orElse(null);
        OpeningBalanceImportRow sample = new OpeningBalanceImportRow(
                sampleMember == null ? "" : sampleMember.getMembershipNo(),
                "100000",
                "50000",
                "10000",
                sampleMember == null ? "OB-SAMPLE-001" : "OB-" + sampleMember.getMembershipNo(),
                LocalDate.now().toString(),
                "Opening balances from approved pilot data import");
        List<OpeningBalanceImportRow> sampleRows = List.of(sample);

        return ResponseEntity.ok(ApiResponse.of(new OpeningBalanceImportTemplateResponse(
                tenantId,
                "opening-balances-import-template-" + tenantId + ".csv",
                "text/csv",
                OPENING_BALANCE_IMPORT_HEADERS,
                sampleRows,
                openingBalanceCsvTemplate(sampleRows))));
    }

    @PostMapping("/opening-balances/import")
    @Transactional
    ResponseEntity<?> importOpeningBalances(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody OpeningBalanceImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        List<OpeningBalanceImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<OpeningBalanceImportError> errors = validateOpeningBalanceRows(tenantId, rows);
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new OpeningBalanceImportResult(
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
            return ResponseEntity.ok(ApiResponse.of(new OpeningBalanceImportResult(
                    tenantId,
                    true,
                    true,
                    rows.size(),
                    0,
                    0,
                    List.of(),
                    List.of())));
        }

        List<FinancialTransaction> created = new ArrayList<>();
        for (OpeningBalanceImportRow row : rows) {
            Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim())
                    .orElseThrow();
            created.addAll(postOpeningBalanceTransactions(tenantId, row, member, currentSession.user().getId()));
            memberRepository.save(member);
        }

        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported opening balances for " + rows.size() + " members",
                "opening_balance_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new OpeningBalanceImportResult(
                tenantId,
                false,
                true,
                rows.size(),
                created.size(),
                0,
                List.of(),
                created.stream().map(FinancialTransactionResponse::from).toList())));
    }

    @GetMapping("/savings/import-template")
    ResponseEntity<?> savingsImportTemplate(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiErrorResponse.of(401, "AUTH_REQUIRED", "A valid bearer token is required."));
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        Member sampleMember = memberRepository.findFirstByTenantIdOrderByMembershipNoAsc(tenantId).orElse(null);
        SavingsImportRow sample = new SavingsImportRow(
                sampleMember == null ? "" : sampleMember.getMembershipNo(),
                "50000", LocalDate.now().toString(), sampleMember == null ? "SAV-SAMPLE-001" : "SAV-" + sampleMember.getMembershipNo(),
                "cash", "Bulk savings deposit import");
        return ResponseEntity.ok(ApiResponse.of(new SavingsImportTemplateResponse(
                tenantId, "savings-import-template-" + tenantId + ".csv", "text/csv", SAVINGS_IMPORT_HEADERS,
                List.of(sample), savingsCsvTemplate(List.of(sample)))));
    }

    @PostMapping("/savings/import")
    @Transactional
    ResponseEntity<?> importSavingsDeposits(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody SavingsImportRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;
        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();
        List<SavingsImportRow> rows = body.rows() == null ? List.of() : body.rows();
        boolean dryRun = body.dryRun() == null || body.dryRun();
        List<SavingsImportError> errors = validateSavingsRows(currentSession, tenantId, rows);
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.of(new SavingsImportResult(tenantId, dryRun, false, rows.size(), 0, rows.size(), errors, List.of())));
        }
        if (dryRun) {
            return ResponseEntity.ok(ApiResponse.of(new SavingsImportResult(tenantId, true, true, rows.size(), 0, 0, List.of(), List.of())));
        }
        List<FinancialTransaction> created = new ArrayList<>();
        for (SavingsImportRow row : rows) {
            Member member = memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElseThrow();
            created.add(transactionRepository.save(new FinancialTransaction(
                    "txn_" + UUID.randomUUID(), tenantId, member.getBranchId(), member.getId(), "savings_deposit",
                    row.channel().trim(), Money.parse(row.amount()), row.reference().trim(),
                    row.narration() == null ? "Bulk savings deposit import" : row.narration().trim(), currentSession.user().getId())));
        }
        auditService.record(tenantId, currentSession.user(), "Imported " + rows.size() + " bulk savings deposits", "savings_import", tenantId, request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new SavingsImportResult(
                tenantId, false, true, rows.size(), created.size(), 0, List.of(),
                created.stream().map(FinancialTransactionResponse::from).toList())));
    }

    @GetMapping("/{transactionId}/receipt")
    ResponseEntity<?> getReceipt(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String transactionId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "transactions:view")) {
            return authService.permissionRequired("transactions:view");
        }

        return transactionRepository.findById(transactionId)
                .<ResponseEntity<?>>map(transaction -> receiptResponse(transaction, currentSession))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "TRANSACTION_NOT_FOUND", "Financial transaction not found.")));
    }

    @PostMapping("/{transactionId}/reversal")
    @Transactional
    ResponseEntity<?> reverseTransaction(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String transactionId,
            @Valid @RequestBody ReverseTransactionRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> postingAuthorization = postingAuthorization(currentSession);
        if (postingAuthorization != null) return postingAuthorization;
        if (!authService.hasPermission(currentSession.user(), "transactions:approve")) {
            return authService.permissionRequired("transactions:approve");
        }

        return transactionRepository.lockDecision(transactionId)
                .<ResponseEntity<?>>map(transaction -> reversePostedTransaction(transaction, body.reason(), currentSession, request))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "TRANSACTION_NOT_FOUND", "Financial transaction not found.")));
    }

    @PatchMapping("/{transactionId}/status")
    @Transactional
    ResponseEntity<?> updateTransactionStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String transactionId,
            @Valid @RequestBody UpdateTransactionStatusRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();

        String status = body.status().trim();
        if (!DECISION_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(
                            400,
                            "INVALID_TRANSACTION_STATUS",
                            "Financial transactions can only be posted or rejected from the approval queue."));
        }

        return transactionRepository.lockDecision(transactionId)
                .<ResponseEntity<?>>map(transaction -> decideTransaction(transaction, status, body.reason(), currentSession, request))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "TRANSACTION_NOT_FOUND", "Financial transaction not found.")));
    }

    private ResponseEntity<?> decideTransaction(
            FinancialTransaction transaction,
            String status,
            String reason,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        if (!canAccessTransaction(currentSession, transaction)) return transactionAccessDenied(currentSession, transaction);
        boolean withdrawal = "withdrawal".equals(transaction.getType());
        if (withdrawal && !authService.isChairperson(currentSession.user())) {
            return withdrawalError(403, "CHAIRPERSON_REQUIRED", "Only the Chairperson can decide withdrawals.");
        }
        if (!withdrawal) {
            ResponseEntity<?> authorization = postingAuthorization(currentSession);
            if (authorization != null) return authorization;
        }
        if (!"pending_approval".equals(transaction.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "TRANSACTION_ALREADY_DECIDED",
                            "Only pending financial transactions can be decided."));
        }
        if (transaction.getMakerUserId().equals(currentSession.user().getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "MAKER_CHECKER_REQUIRED",
                            "The maker cannot approve or reject their own financial transaction."));
        }
        if (memberRepository.findFirstByLinkedUserId(currentSession.user().getId())
                .map(linked -> linked.getId().equals(transaction.getMemberId()))
                .orElse(false)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "CONFLICT_OF_INTEREST",
                            "Your staff account is linked to this member, so you cannot approve or reject your own transaction. Another officer must handle it."));
        }

        boolean reserved = withdrawal && transaction.getWithdrawalAuthorizationReference() != null;
        Member withdrawalMember = withdrawal
                ? memberRepository.lockWithdrawalMember(transaction.getMemberId(), transaction.getTenantId()).orElse(null)
                : null;
        if (withdrawal && withdrawalMember == null) {
            return withdrawalError(409, "INVALID_MEMBER", "The withdrawal member could not be found.");
        }
        if (withdrawal && !reserved && "posted".equals(status)) {
            return withdrawalError(409, "SIGNED_AUTHORIZATION_REQUIRED",
                    "Reject this legacy request and resubmit using the signed withdrawal form.");
        }
        if (reserved) withdrawalMember.releaseSavingsHold(transaction.getTotalDebit());

        if ("posted".equals(status)) {
            boolean shares = transaction.getSharePurchaseDay() != null || "share_purchase".equals(
                    financialProductSourceService.sourceTransactionType(transaction.getTenantId(), transaction.getType()));
            Member member = withdrawal ? withdrawalMember : (shares
                    ? memberRepository.lockWithdrawalMember(transaction.getMemberId(), transaction.getTenantId())
                    : memberRepository.findById(transaction.getMemberId())).orElse(null);
            if (member == null) {
                return ResponseEntity.badRequest()
                        .body(ApiErrorResponse.of(400, "INVALID_MEMBER", "Member does not exist for this tenant."));
            }
            ResponseEntity<?> postingCheck = postTransaction(transaction, member, currentSession);
            if (postingCheck != null) {
                if (reserved) withdrawalMember.placeSavingsHold(transaction.getTotalDebit());
                return postingCheck;
            }
            if (withdrawal && "cash".equals(transaction.getChannel())) {
                treasuryCashPostingService.recordMemberPayout(transaction.getTenantId(), member.getId(),
                        transaction.getAmount(), transaction.getReference(), "Member withdrawal - " + member.getFullName(),
                        currentSession.user(), request.getRemoteAddr());
            }
        } else {
            transaction.reject(currentSession.user().getId(), reason == null ? "" : reason.trim());
        }

        FinancialTransaction saved = transactionRepository.save(transaction);
        if ("mobile_money".equals(saved.getChannel())) {
            mobileMoneyFinancialDecisionService.synchronize(
                    saved.getTenantId(), saved.getId(), saved.getStatus(), saved.getRejectionReason());
        }
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                ("posted".equals(status) ? "Posted" : "Rejected") + " financial transaction " + saved.getReference(),
                "financial_transaction",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(FinancialTransactionResponse.from(saved)));
    }

    private ResponseEntity<?> postTransaction(
            FinancialTransaction transaction,
            Member member,
            AuthService.CurrentSession currentSession) {
        return postTransaction(transaction, member, currentSession, currentSession.user().getId());
    }

    private ResponseEntity<?> postTransaction(
            FinancialTransaction transaction,
            Member member,
            AuthService.CurrentSession currentSession,
            String checkerUserId) {
        return postTransaction(transaction, member, currentSession, checkerUserId, null);
    }

    private ResponseEntity<?> postTransaction(
            FinancialTransaction transaction,
            Member member,
            AuthService.CurrentSession currentSession,
            String checkerUserId,
            String targetLoanId) {
        ResponseEntity<?> memberAccess = memberPostingAccessCheck(member);
        if (memberAccess != null) return memberAccess;
        ResponseEntity<?> channelCheck = ensureCollectionChannelAllowed(transaction.getTenantId(), transaction.getChannel());
        if (channelCheck != null) return channelCheck;
        Instant postingDate = Instant.now();
        if (periodService.isClosed(transaction.getTenantId(), postingDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "ACCOUNTING_PERIOD_CLOSED",
                            "Accounting period " + periodService.periodKey(postingDate) + " is closed."));
        }
        if ("withdrawal".equals(transaction.getType())
                && member.getAvailableSavings().compareTo(transaction.getTotalDebit()) < 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "INSUFFICIENT_SAVINGS",
                            "This withdrawal exceeds the member's available savings."));
        }
        if ("withdrawal".equals(transaction.getType())
                && loanGuaranteeLiabilityService.withdrawableSavings(member).compareTo(transaction.getTotalDebit()) < 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "INSUFFICIENT_WITHDRAWABLE_SAVINGS",
                            "This withdrawal exceeds savings available after loan collateral and guarantee liabilities."));
        }
        if ("loan_repayment".equals(transaction.getType())) {
            BigDecimal loanBalance = repayableLoanBalance(
                    transaction.getTenantId(), member.getId(), targetLoanId);
            if (loanBalance.compareTo(BigDecimal.ZERO) <= 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "NO_REPAYABLE_LOAN", "This member has no active loan balance to repay."));
            }
            if (LoanRepaymentRules.exceedsOutstanding(transaction.getAmount(), loanBalance)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(
                                409,
                                "LOAN_REPAYMENT_EXCEEDS_BALANCE",
                                "Loan repayment cannot exceed the outstanding loan balance of " + formatMoney(transaction.getTenantId(), loanBalance) + "."));
            }
            if (LoanRepaymentRules.belowMinimum(transaction.getAmount(), loanBalance)) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                        400,
                        "REPAYMENT_BELOW_MINIMUM",
                        LoanRepaymentRules.minimumMessage(loanBalance)));
            }
            ResponseEntity<?> allocationCheck = validateLoanRepaymentAllocations(
                    transaction.getTenantId(), member.getId(), targetLoanId, transaction.getAmount());
            if (allocationCheck != null) return allocationCheck;
            // Loan-repayment rows retain the source transaction as immutable provenance. Flush the
            // parent first so PostgreSQL can enforce that foreign key when the repayment rows are
            // inserted later in this same transaction. Any subsequent failure still rolls back both.
            transactionRepository.saveAndFlush(transaction);
            applyLoanRepayment(transaction, member.getId(), currentSession.user().getId(), targetLoanId);
        }
        String sourceType = financialProductSourceService.sourceTransactionType(
                transaction.getTenantId(), transaction.getType());
        if ("share_purchase".equals(sourceType) && transaction.getSharePurchaseDay() == null) {
            transaction.recordSharePurchaseDay(sharePurchases.reserve(transaction.getTenantId(), member.getId(),
                    transaction.getType(), transaction.getAmount()));
        }
        member.applyPostedTransaction(sourceType, transaction.getTotalDebit());
        memberRepository.save(member);
        memberFundBalanceService.applyPosted(transaction.getTenantId(), member.getId(), transaction.getType(), transaction.getTotalDebit());
        transaction.post(checkerUserId);
        if (isContributionType(transaction.getType())) {
            notificationService.notifyFundDepositPosted(
                    member,
                    transaction.getType(),
                    transaction.getAmount(),
                    transaction.getChannel(),
                    "financial_transaction",
                    transaction.getId());
        } else {
            notificationService.notifyPaymentPosted(
                    member,
                    transaction.getType(),
                    transaction.getAmount(),
                    "financial_transaction",
                    transaction.getId());
        }
        return null;
    }

    private BigDecimal repayableLoanBalance(String tenantId, String memberId) {
        return repayableLoanBalance(tenantId, memberId, null);
    }

    private BigDecimal repayableLoanBalance(String tenantId, String memberId, String targetLoanId) {
        return repayableLoans(tenantId, memberId, targetLoanId).stream()
                .map(Loan::getBalance)
                .map(balance -> balance == null ? BigDecimal.ZERO : balance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<Loan> repayableLoans(String tenantId, String memberId) {
        return repayableLoans(tenantId, memberId, null);
    }

    private List<Loan> repayableLoans(String tenantId, String memberId, String targetLoanId) {
        return loanRepository.findByTenantIdAndMemberIdOrderByCreatedAtAsc(tenantId, memberId).stream()
                .filter(loan -> targetLoanId == null || targetLoanId.equals(loan.getId()))
                .filter(loan -> !closedLoanStatus(loan))
                .filter(loan -> loan.getBalance() != null && loan.getBalance().compareTo(BigDecimal.ZERO) > 0)
                .toList();
    }

    private boolean closedLoanStatus(Loan loan) {
        String status = loan.getStatus() == null ? "" : loan.getStatus().toLowerCase(Locale.ROOT);
        String stage = loan.getStage() == null ? "" : loan.getStage().toLowerCase(Locale.ROOT);
        return List.of("closed", "rejected", "cancelled", "written_off").stream()
                .anyMatch(value -> status.contains(value) || stage.contains(value));
    }

    private ResponseEntity<?> validateLoanRepaymentAllocations(
            String tenantId,
            String memberId,
            String targetLoanId,
            BigDecimal amount) {
        BigDecimal remaining = amount;
        for (Loan loan : repayableLoans(tenantId, memberId, targetLoanId)) {
            if (remaining.signum() <= 0) break;
            BigDecimal applied = remaining.min(loan.getBalance());
            if (LoanRepaymentRules.belowMinimum(applied, loan.getBalance())) {
                return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                        400,
                        "REPAYMENT_BELOW_MINIMUM",
                        LoanRepaymentRules.minimumMessage(loan.getBalance())));
            }
            remaining = remaining.subtract(applied);
        }
        return null;
    }

    private void applyLoanRepayment(FinancialTransaction transaction, String memberId, String userId) {
        applyLoanRepayment(transaction, memberId, userId, null);
    }

    private void applyLoanRepayment(
            FinancialTransaction transaction,
            String memberId,
            String userId,
            String targetLoanId) {
        BigDecimal remaining = transaction.getAmount();
        List<Loan> loans = new ArrayList<>(
                repayableLoans(transaction.getTenantId(), memberId, targetLoanId));
        List<LoanRepayment> repayments = new ArrayList<>();
        int appliedLoans = 0;
        for (Loan loan : loans) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal applied = remaining.min(loan.getBalance());
            loan.recordRepayment(applied);
            appliedLoans++;
            LoanRepayment repayment = LoanRepayment.imported(
                    "repayment_" + UUID.randomUUID(),
                    transaction.getTenantId(),
                    loan.getId(),
                    memberId,
                    applied,
                    transaction.getChannel(),
                    loanRepaymentReference(transaction.getReference(), appliedLoans, remaining.subtract(applied).compareTo(BigDecimal.ZERO) > 0),
                    loanRepaymentNarration(transaction.getNarration()),
                    userId,
                    Instant.now());
            repayment.linkSourceFinancialTransaction(transaction.getId());
            repayments.add(repayment);
            remaining = remaining.subtract(applied);
        }
        loanRepository.saveAll(loans);
        loanRepaymentRepository.saveAll(repayments);
    }

    private String loanRepaymentReference(String transactionReference, int index, boolean splitContinues) {
        String suffix = index == 1 && !splitContinues ? "-LR" : "-LR-" + index;
        return referenceWithSuffix(transactionReference, suffix);
    }

    private String loanRepaymentNarration(String transactionNarration) {
        String narration = transactionNarration == null || transactionNarration.isBlank()
                ? "Treasurer cash loan repayment"
                : transactionNarration.trim();
        return narration.length() <= 240 ? narration : narration.substring(0, 240);
    }

    private String referenceWithSuffix(String reference, String suffix) {
        String base = reference == null || reference.isBlank() ? "TXN" : reference.trim();
        int maxBaseLength = Math.max(1, 96 - suffix.length());
        return (base.length() > maxBaseLength ? base.substring(0, maxBaseLength) : base) + suffix;
    }

    private String formatMoney(String tenantId, BigDecimal amount) {
        return moneyFormatter.format(tenantService.findById(tenantId).orElse(null), amount);
    }

    /**
     * A treasurer may only confirm (post) a collection on a channel the platform allows for the SACCO.
     * Cash and payroll are not online collection channels and are always allowed. Returns a rejection
     * response when the channel is not allowed, or {@code null} when the posting may proceed.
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

    private ResponseEntity<?> reversePostedTransaction(
            FinancialTransaction original,
            String reason,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request) {
        return reversePostedTransaction(original, reason, currentSession, request, false);
    }

    private ResponseEntity<?> reversePostedTransaction(
            FinancialTransaction original,
            String reason,
            AuthService.CurrentSession currentSession,
            HttpServletRequest request,
            boolean fullSplitReceiptReversal) {
        if (!canAccessTransaction(currentSession, original)) return transactionAccessDenied(currentSession, original);
        String splitReceiptReference = splitCashDeposits.parentReceiptReference(
                original.getTenantId(), original.getReference());
        if (!fullSplitReceiptReversal && splitReceiptReference != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409,
                    "SPLIT_CASH_REVERSAL_REQUIRED",
                    "Reverse the full split cash receipt " + splitReceiptReference
                            + " so every allocation is corrected together."));
        }
        if (!"posted".equals(original.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "REVERSAL_NOT_AVAILABLE", "Only posted financial transactions can be reversed."));
        }
        if (original.getOriginalTransactionId() != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "REVERSAL_NOT_AVAILABLE", "Reversal transactions cannot be reversed."));
        }
        if (transactionRepository.existsByOriginalTransactionId(original.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "TRANSACTION_ALREADY_REVERSED", "This transaction already has a reversal."));
        }
        Instant postingDate = Instant.now();
        if (periodService.isClosed(original.getTenantId(), postingDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(
                            409,
                            "ACCOUNTING_PERIOD_CLOSED",
                            "Accounting period " + periodService.periodKey(postingDate) + " is closed."));
        }

        Member member = memberRepository.lockWithdrawalMember(original.getMemberId(), original.getTenantId()).orElse(null);
        if (member == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_MEMBER", "Member does not exist for this tenant."));
        }
        String sourceType = financialProductSourceService.sourceTransactionType(
                original.getTenantId(), original.getType());
        String productLedgerCode = com.methaltech.sacco.member.MemberFundBalanceService.fundCodeForType(original.getType());
        boolean productAllocationAvailable = sourceType.equals(original.getType())
                || memberFundBalanceService.hasBalance(member.getId(), productLedgerCode, original.getAmount());
        if (!member.canReverse(sourceType, original.getAmount()) || !productAllocationAvailable) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "INSUFFICIENT_BALANCE_FOR_REVERSAL", "Member balance is too low to reverse this transaction."));
        }

        FinancialTransaction reversal = FinancialTransaction.reversalOf(
                original,
                "txn_" + UUID.randomUUID(),
                original.getReference() + "-REV",
                reason,
                currentSession.user().getId());
        if ("cash".equals(original.getChannel()) && !treasuryCashPostingService.recordTransactionReversal(
                original, reversal, currentSession.user(), request.getRemoteAddr())) {
            return withdrawalError(409, "CASH_ENTRY_MISSING_OR_AMBIGUOUS",
                    "The original cash-book entry is missing or ambiguous. No reversal was posted.");
        }
        member.applyReversal(sourceType, original.getTotalDebit());
        memberRepository.save(member);
        memberFundBalanceService.applyReversal(original.getTenantId(), member.getId(), original.getType(), original.getTotalDebit());
        // Reversal repayment rows point back to this financial reversal, so make the parent visible
        // to the database before those child rows are inserted. The surrounding transaction remains
        // atomic and rolls everything back together on failure.
        transactionRepository.saveAndFlush(reversal);
        if ("loan_repayment".equals(original.getType())) {
            reverseLoanRepayment(original, reversal, currentSession.user().getId());
        }
        if ("mobile_money".equals(original.getChannel())) {
            mobileMoneyPaymentRequests.markReversed(
                    original.getTenantId(),
                    original.getReference(),
                    "financial transaction",
                    original.getId(),
                    reason);
        }
        auditService.record(
                reversal.getTenantId(),
                currentSession.user(),
                "Reversed financial transaction " + original.getReference(),
                "financial_transaction",
                reversal.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(FinancialTransactionResponse.from(reversal)));
    }

    private void reverseLoanRepayment(
            FinancialTransaction original,
            FinancialTransaction reversal,
            String userId) {
        String repaymentReferencePrefix = referenceWithSuffix(original.getReference(), "-LR");
        List<LoanRepayment> repayments = loanRepaymentRepository
                .findByTenantIdAndReferenceStartingWithIgnoreCaseOrderByReceivedAtAsc(original.getTenantId(), repaymentReferencePrefix);
        if (repayments.isEmpty()) return;

        List<Loan> updatedLoans = new ArrayList<>();
        List<LoanRepayment> reversalRepayments = new ArrayList<>();
        for (LoanRepayment repayment : repayments) {
            if (repayment.isReversal()) continue;
            Loan loan = loanRepository.findById(repayment.getLoanId()).orElse(null);
            if (loan == null) continue;
            loan.restoreReversedRepayment(repayment.getAmount().abs());
            updatedLoans.add(loan);
            LoanRepayment reversalRepayment = LoanRepayment.reversalOf(
                    repayment,
                    "repayment_" + UUID.randomUUID(),
                    referenceWithSuffix(repayment.getReference(), "-REV"),
                    reversal.getReversalReason(),
                    userId);
            reversalRepayment.linkSourceFinancialTransaction(reversal.getId());
            reversalRepayments.add(reversalRepayment);
        }
        loanRepository.saveAll(updatedLoans);
        loanRepaymentRepository.saveAll(reversalRepayments);
    }

    private ResponseEntity<?> receiptResponse(FinancialTransaction transaction, AuthService.CurrentSession currentSession) {
        if (!canAccessTransaction(currentSession, transaction)) return transactionAccessDenied(currentSession, transaction);
        if (!"posted".equals(transaction.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "RECEIPT_NOT_AVAILABLE", "Receipts are only available for posted transactions."));
        }

        TenantResponse tenant = tenantService.findById(transaction.getTenantId()).orElse(null);
        Branch branch = branchRepository.findById(transaction.getBranchId()).orElse(null);
        Member member = memberRepository.findById(transaction.getMemberId()).orElse(null);
        if (tenant == null || branch == null || member == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "RECEIPT_DATA_MISSING", "Receipt source data is incomplete."));
        }

        return ResponseEntity.ok(ApiResponse.of(FinancialTransactionReceiptResponse.from(
                transaction,
                tenant,
                branch,
                member,
                moneyFormatter.format(tenant, transaction.getAmount()),
                Instant.now())));
    }

    private String referenceForTenant(String tenantId) {
        String abbreviation = tenantService.findById(tenantId)
                .map(tenant -> tenant.abbreviation())
                .orElse("SACCO");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        return abbreviation + "-TX-" + suffix;
    }

    private List<FinancialTransaction> postOpeningBalanceTransactions(
            String tenantId,
            OpeningBalanceImportRow row,
            Member member,
            String userId) {
        List<FinancialTransaction> created = new ArrayList<>();
        Instant postedAt = openingBalancePostedAt(row);
        createOpeningBalanceTransaction(created, tenantId, row, member, "savings_deposit", "SAV", amount(row.savingsBalance()), userId, postedAt);
        createOpeningBalanceTransaction(created, tenantId, row, member, "share_purchase", "SHR", amount(row.sharesBalance()), userId, postedAt);
        createOpeningBalanceTransaction(created, tenantId, row, member, "welfare_contribution", "WEL", amount(row.welfareBalance()), userId, postedAt);
        return created;
    }

    private void createOpeningBalanceTransaction(
            List<FinancialTransaction> created,
            String tenantId,
            OpeningBalanceImportRow row,
            Member member,
            String type,
            String suffix,
            BigDecimal amount,
            String userId,
            Instant postedAt) {
        if (amount.compareTo(BigDecimal.ZERO) <= 0) return;
        member.applyPostedTransaction(type, amount);
        memberFundBalanceService.applyPosted(tenantId, member.getId(), type, amount);
        created.add(transactionRepository.save(FinancialTransaction.postedProviderTransactionAt(
                "txn_" + UUID.randomUUID(),
                tenantId,
                member.getBranchId(),
                member.getId(),
                type,
                "bank",
                amount,
                openingBalanceReference(row, suffix),
                openingBalanceNarration(row, suffix),
                userId,
                postedAt)));
    }

    private List<OpeningBalanceImportError> validateOpeningBalanceRows(String tenantId, List<OpeningBalanceImportRow> rows) {
        List<OpeningBalanceImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new OpeningBalanceImportError(0, "rows", "IMPORT_EMPTY", "At least one opening balance row is required."));
            return errors;
        }
        if (rows.size() > 500) {
            errors.add(new OpeningBalanceImportError(0, "rows", "IMPORT_TOO_LARGE", "A single opening balance import cannot exceed 500 rows."));
            return errors;
        }

        Set<String> seenMembershipNos = new HashSet<>();
        Set<String> seenReferences = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            OpeningBalanceImportRow row = rows.get(index);
            if (row.membershipNo() == null || row.membershipNo().isBlank()) {
                errors.add(new OpeningBalanceImportError(rowNumber, "membershipNo", "REQUIRED", "Membership number is required."));
            } else {
                String membershipNo = row.membershipNo().trim().toUpperCase(Locale.ROOT);
                if (!seenMembershipNos.add(membershipNo)) {
                    errors.add(new OpeningBalanceImportError(rowNumber, "membershipNo", "DUPLICATE_IN_FILE", "Membership number is repeated in this import."));
                }
                if (memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, membershipNo).isEmpty()) {
                    errors.add(new OpeningBalanceImportError(rowNumber, "membershipNo", "INVALID_MEMBER", "Member does not exist for this tenant."));
                }
            }

            BigDecimal savings = validatedAmount(rowNumber, "savingsBalance", row.savingsBalance(), errors);
            BigDecimal shares = validatedAmount(rowNumber, "sharesBalance", row.sharesBalance(), errors);
            BigDecimal welfare = validatedAmount(rowNumber, "welfareBalance", row.welfareBalance(), errors);
            if (savings.add(shares).add(welfare).compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(new OpeningBalanceImportError(rowNumber, "balances", "NO_OPENING_BALANCE", "At least one opening balance amount must be greater than zero."));
            }

            for (String suffix : List.of("SAV", "SHR", "WEL")) {
                String reference = openingBalanceReference(row, suffix);
                if (!seenReferences.add(reference.toUpperCase(Locale.ROOT))) {
                    errors.add(new OpeningBalanceImportError(rowNumber, "reference", "DUPLICATE_REFERENCE_IN_FILE", "Opening balance reference is repeated in this import."));
                }
                if (transactionRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, reference)) {
                    errors.add(new OpeningBalanceImportError(rowNumber, "reference", "REFERENCE_EXISTS", "Opening balance reference already exists."));
                }
            }

            if (row.postingDate() != null && !row.postingDate().isBlank()) {
                try {
                    Instant postingDate = openingBalancePostedAt(row);
                    if (periodService.isClosed(tenantId, postingDate)) {
                        errors.add(new OpeningBalanceImportError(rowNumber, "postingDate", "ACCOUNTING_PERIOD_CLOSED", "Opening balance posting date falls in a closed accounting period."));
                    }
                } catch (DateTimeParseException error) {
                    errors.add(new OpeningBalanceImportError(rowNumber, "postingDate", "INVALID_DATE", "Posting date must use YYYY-MM-DD format."));
                }
            }
        }
        return errors;
    }

    private Instant openingBalancePostedAt(OpeningBalanceImportRow row) {
        LocalDate postingDate = row.postingDate() == null || row.postingDate().isBlank()
                ? LocalDate.now()
                : LocalDate.parse(row.postingDate().trim());
        return postingDate.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private BigDecimal validatedAmount(int rowNumber, String field, String value, List<OpeningBalanceImportError> errors) {
        try {
            BigDecimal amount = amount(value);
            if (amount.compareTo(BigDecimal.ZERO) < 0) {
                errors.add(new OpeningBalanceImportError(rowNumber, field, "NEGATIVE_AMOUNT", "Opening balance cannot be negative."));
            }
            return amount;
        } catch (NumberFormatException error) {
            errors.add(new OpeningBalanceImportError(rowNumber, field, "INVALID_AMOUNT", "Opening balance amount must be numeric."));
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal amount(String value) {
        return Money.parse(value);
    }

    private String openingBalanceReference(OpeningBalanceImportRow row, String suffix) {
        String base = row.reference() == null || row.reference().isBlank()
                ? "OB-" + row.membershipNo().trim().toUpperCase(Locale.ROOT)
                : row.reference().trim().toUpperCase(Locale.ROOT);
        return base + "-" + suffix;
    }

    private String openingBalanceNarration(OpeningBalanceImportRow row, String suffix) {
        String label = switch (suffix) {
            case "SAV" -> "savings";
            case "SHR" -> "shares";
            default -> "welfare";
        };
        return (row.narration() == null || row.narration().isBlank()
                ? "Opening " + label + " balance"
                : row.narration().trim() + " - " + label);
    }

    private String openingBalanceCsvTemplate(List<OpeningBalanceImportRow> sampleRows) {
        String header = String.join(",", OPENING_BALANCE_IMPORT_HEADERS);
        List<String> rows = sampleRows.stream()
                .map(row -> String.join(",",
                        csv(row.membershipNo()),
                        csv(row.savingsBalance()),
                        csv(row.sharesBalance()),
                        csv(row.welfareBalance()),
                        csv(row.reference()),
                        csv(row.postingDate()),
                        csv(row.narration())))
                .toList();
        return header + "\n" + String.join("\n", rows) + "\n";
    }

    private String csv(String value) {
        if (value == null) return "";
        if (!value.contains(",") && !value.contains("\"") && !value.contains("\n")) return value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private List<SavingsImportError> validateSavingsRows(
            AuthService.CurrentSession currentSession, String tenantId, List<SavingsImportRow> rows) {
        List<SavingsImportError> errors = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add(new SavingsImportError(0, "rows", "IMPORT_EMPTY", "At least one savings row is required."));
            return errors;
        }
        if (rows.size() > 500) {
            errors.add(new SavingsImportError(0, "rows", "IMPORT_TOO_LARGE", "A single savings import cannot exceed 500 rows."));
            return errors;
        }
        Set<String> references = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            SavingsImportRow row = rows.get(index);
            Member member = row.membershipNo() == null ? null
                    : memberRepository.findFirstByTenantIdAndMembershipNoIgnoreCase(tenantId, row.membershipNo().trim()).orElse(null);
            if (member == null) {
                errors.add(new SavingsImportError(rowNumber, "membershipNo", "INVALID_MEMBER", "Member does not exist for this tenant."));
                continue;
            }
            if (!canAccessBranch(currentSession, tenantId, member.getBranchId())) {
                errors.add(new SavingsImportError(rowNumber, "membershipNo", "BRANCH_ACCESS_DENIED", "Member is outside your branch scope."));
            }
            ResponseEntity<?> depositAccess = memberDepositAccessCheck(member);
            if (depositAccess != null) {
                errors.add(new SavingsImportError(rowNumber, "membershipNo", "DEPOSIT_ACCESS_DENIED", "Member is not allowed to receive deposits."));
            }
            BigDecimal amount;
            try {
                amount = Money.parse(row.amount());
                if (amount.compareTo(BigDecimal.ZERO) <= 0) throw new NumberFormatException();
            } catch (NumberFormatException error) {
                errors.add(new SavingsImportError(rowNumber, "amount", "INVALID_AMOUNT", "Savings amount must be greater than zero."));
                amount = BigDecimal.ZERO;
            }
            if (row.reference() == null || row.reference().isBlank()) {
                errors.add(new SavingsImportError(rowNumber, "reference", "REQUIRED", "A unique transaction reference is required."));
            } else {
                String reference = row.reference().trim();
                if (!references.add(reference.toUpperCase(Locale.ROOT))) {
                    errors.add(new SavingsImportError(rowNumber, "reference", "DUPLICATE_REFERENCE_IN_FILE", "Reference is repeated in this import."));
                }
                if (transactionRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, reference)) {
                    errors.add(new SavingsImportError(rowNumber, "reference", "REFERENCE_EXISTS", "Reference already exists."));
                }
            }
            if (row.channel() == null || !ALLOWED_CHANNELS.contains(row.channel().trim())) {
                errors.add(new SavingsImportError(rowNumber, "channel", "INVALID_PAYMENT_CHANNEL", "Use mobile_money, cash, bank, or payroll_deduction."));
            }
            if (row.postingDate() != null && !row.postingDate().isBlank()) {
                try {
                    Instant postingDate = LocalDate.parse(row.postingDate().trim()).atStartOfDay(ZoneOffset.UTC).toInstant();
                    if (periodService.isClosed(tenantId, postingDate)) {
                        errors.add(new SavingsImportError(rowNumber, "postingDate", "ACCOUNTING_PERIOD_CLOSED", "Posting date falls in a closed accounting period."));
                    }
                } catch (DateTimeParseException error) {
                    errors.add(new SavingsImportError(rowNumber, "postingDate", "INVALID_DATE", "Posting date must use YYYY-MM-DD format."));
                }
            }
        }
        return errors;
    }

    private String savingsCsvTemplate(List<SavingsImportRow> rows) {
        return String.join(",", SAVINGS_IMPORT_HEADERS) + "\n" + rows.stream()
                .map(row -> String.join(",", csv(row.membershipNo()), csv(row.amount()), csv(row.postingDate()), csv(row.reference()), csv(row.channel()), csv(row.narration())))
                .collect(java.util.stream.Collectors.joining("\n")) + "\n";
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!canAccess(currentSession, tenantId)) return null;
        return tenantId;
    }

    private ResponseEntity<?> postingAuthorization(AuthService.CurrentSession currentSession) {
        if (!authService.canPostSaccoFunds(currentSession.user())) {
            return authService.fundPostingOfficialRequired();
        }
        if (!authService.hasPermission(currentSession.user(), "transactions:create")) {
            return authService.permissionRequired("transactions:create");
        }
        return null;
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

    private boolean canAccessTransaction(AuthService.CurrentSession currentSession, FinancialTransaction transaction) {
        return canAccess(currentSession, transaction.getTenantId())
                && canAccessBranch(currentSession, transaction.getTenantId(), transaction.getBranchId());
    }

    private boolean canAccessBranch(AuthService.CurrentSession currentSession, String tenantId, String branchId) {
        List<String> scopedBranchIds = branchScope(currentSession, tenantId);
        return scopedBranchIds.isEmpty() || scopedBranchIds.contains(branchId);
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access financial transactions for another tenant."));
    }

    private ResponseEntity<ApiErrorResponse> transactionAccessDenied(AuthService.CurrentSession currentSession, FinancialTransaction transaction) {
        return canAccess(currentSession, transaction.getTenantId()) ? branchAccessDenied() : tenantAccessDenied();
    }

    private ResponseEntity<ApiErrorResponse> branchAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", "Cannot access financial transactions outside assigned branch scope."));
    }

    private String searchTerm(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    static String approvalSearchTerm(String value) {
        if (value == null || value.isBlank()) return "";
        return value.trim();
    }

    private String searchable(String... values) {
        return String.join(" ", java.util.Arrays.stream(values)
                .map(value -> value == null ? "" : value)
                .toList()).toLowerCase(Locale.ROOT);
    }

    static boolean isContributionType(String type) {
        if (type == null) return false;
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        return "savings_deposit".equals(normalized)
                || "share_purchase".equals(normalized)
                || "welfare_contribution".equals(normalized)
                || normalized.endsWith("_contribution");
    }

    private Sort sortBy(boolean platformAll, String requestedSort, String requestedDirection, Map<String, String> allowed, String fallback, Sort.Direction fallbackDirection) {
        String property = allowed.getOrDefault(requestedSort == null ? "" : requestedSort.trim(), fallback);
        Sort.Direction resolvedDirection = requestedDirection == null || requestedDirection.isBlank()
                ? fallbackDirection
                : ("desc".equalsIgnoreCase(requestedDirection) ? Sort.Direction.DESC : Sort.Direction.ASC);
        Sort sort = Sort.by(resolvedDirection, property);
        return platformAll && !"tenantId".equals(property) ? Sort.by(Sort.Direction.ASC, "tenantId").and(sort) : sort;
    }

    record CreateTransactionRequest(
            String tenantId,
            String branchId,
            @NotBlank String memberId,
            @NotBlank String type,
            @NotBlank String channel,
            @NotNull BigDecimal amount,
            String narration,
            @Size(max = 120) String externalReference,
            String authorizationReference, BigDecimal expectedFee) {
        CreateTransactionRequest(String tenantId, String branchId, String memberId, String type,
                String channel, BigDecimal amount, String narration) {
            this(tenantId, branchId, memberId, type, channel, amount, narration, null, null, null);
        }

        CreateTransactionRequest(String tenantId, String branchId, String memberId, String type,
                String channel, BigDecimal amount, String narration,
                String authorizationReference, BigDecimal expectedFee) {
            this(tenantId, branchId, memberId, type, channel, amount, narration,
                    null, authorizationReference, expectedFee);
        }
    }

    record UpdateTransactionStatusRequest(@NotBlank String status, String reason) {
    }

    record PlatformFinancialApprovalSummary(
            long pendingCount,
            long mobileMoneyCount,
            long readyForCurrentUserCount,
            BigDecimal pendingAmount,
            Instant oldestCreatedAt,
            boolean canDecide) {
    }

    record ReverseTransactionRequest(@NotBlank @Size(min = 8, max = 240) String reason) {
    }

    record OpeningBalanceImportTemplateResponse(
            String tenantId,
            String filename,
            String contentType,
            List<String> headers,
            List<OpeningBalanceImportRow> sampleRows,
            String csv) {
    }

    record OpeningBalanceImportRequest(
            String tenantId,
            Boolean dryRun,
            List<OpeningBalanceImportRow> rows) {
    }

    record OpeningBalanceImportRow(
            String membershipNo,
            String savingsBalance,
            String sharesBalance,
            String welfareBalance,
            String reference,
            String postingDate,
            String narration) {
    }

    record OpeningBalanceImportError(
            int row,
            String field,
            String code,
            String message) {
    }

    record OpeningBalanceImportResult(
            String tenantId,
            boolean dryRun,
            boolean valid,
            int totalRows,
            int createdCount,
            int skippedCount,
            List<OpeningBalanceImportError> errors,
            List<FinancialTransactionResponse> createdTransactions) {
    }

    record SavingsImportTemplateResponse(String tenantId, String filename, String contentType, List<String> headers, List<SavingsImportRow> sampleRows, String csv) {
    }

    record SavingsImportRequest(String tenantId, Boolean dryRun, List<SavingsImportRow> rows) {
    }

    record SavingsImportRow(String membershipNo, String amount, String postingDate, String reference, String channel, String narration) {
    }

    record SavingsImportError(int row, String field, String code, String message) {
    }

    record SavingsImportResult(String tenantId, boolean dryRun, boolean valid, int totalRows, int createdCount, int skippedCount, List<SavingsImportError> errors, List<FinancialTransactionResponse> createdTransactions) {
    }
}
