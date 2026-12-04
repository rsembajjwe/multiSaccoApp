package com.methaltech.sacco.accounting;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.finance.FinancialTransaction;
import com.methaltech.sacco.finance.FinancialTransactionRepository;
import com.methaltech.sacco.finance.WelfareClaim;
import com.methaltech.sacco.finance.WelfareClaimRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanRepayment;
import com.methaltech.sacco.loan.LoanRepaymentRepository;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.loan.LoanPenaltyAssessment;
import com.methaltech.sacco.loan.LoanPenaltyAssessmentRepository;
import com.methaltech.sacco.loan.LoanWriteOff;
import com.methaltech.sacco.loan.LoanWriteOffRepository;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.subscription.SubscriptionPayment;
import com.methaltech.sacco.subscription.SubscriptionPaymentRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class AccountingController {

    private static final Set<String> PERIOD_STATUSES = Set.of("open", "closed");
    private static final Set<String> STATEMENT_RECONCILIATION_ACCOUNTS = Set.of("1010", "1020", "1030");
    private static final Set<String> EXPENSE_CHANNELS = Set.of("mobile_money", "cash", "bank", "payroll_deduction");
    private static final Set<String> ASSET_CATEGORIES = Set.of("equipment", "furniture", "vehicle", "building", "technology", "other");
    private static final Set<String> ASSET_ACTIONS = Set.of("transfer", "revalue", "impair", "maintenance", "dispose");

    private final AccountingPeriodRepository periodRepository;
    private final AccountingPeriodService periodService;
    private final ChartOfAccountRepository chartRepository;
    private final StatementLineRepository statementLineRepository;
    private final SupplierRepository supplierRepository;
    private final ExpenseRepository expenseRepository;
    private final AssetRepository assetRepository;
    private final AssetLifecycleEventRepository assetLifecycleEventRepository;
    private final FinancialTransactionRepository transactionRepository;
    private final WelfareClaimRepository welfareClaimRepository;
    private final LoanRepository loanRepository;
    private final LoanRepaymentRepository repaymentRepository;
    private final LoanPenaltyAssessmentRepository penaltyRepository;
    private final LoanWriteOffRepository writeOffRepository;
    private final MemberRepository memberRepository;
    private final BranchRepository branchRepository;
    private final SubscriptionPaymentRepository subscriptionPaymentRepository;
    private final com.methaltech.sacco.tenant.SaccoPaymentAccountRepository paymentAccountRepository;
    private final AuthService authService;
    private final AuditService auditService;

    AccountingController(
            AccountingPeriodRepository periodRepository,
            AccountingPeriodService periodService,
            ChartOfAccountRepository chartRepository,
            StatementLineRepository statementLineRepository,
            SupplierRepository supplierRepository,
            ExpenseRepository expenseRepository,
            AssetRepository assetRepository,
            AssetLifecycleEventRepository assetLifecycleEventRepository,
            FinancialTransactionRepository transactionRepository,
            WelfareClaimRepository welfareClaimRepository,
            LoanRepository loanRepository,
            LoanRepaymentRepository repaymentRepository,
            LoanPenaltyAssessmentRepository penaltyRepository,
            LoanWriteOffRepository writeOffRepository,
            MemberRepository memberRepository,
            BranchRepository branchRepository,
            SubscriptionPaymentRepository subscriptionPaymentRepository,
            com.methaltech.sacco.tenant.SaccoPaymentAccountRepository paymentAccountRepository,
            AuthService authService,
            AuditService auditService) {
        this.periodRepository = periodRepository;
        this.periodService = periodService;
        this.chartRepository = chartRepository;
        this.statementLineRepository = statementLineRepository;
        this.supplierRepository = supplierRepository;
        this.expenseRepository = expenseRepository;
        this.assetRepository = assetRepository;
        this.assetLifecycleEventRepository = assetLifecycleEventRepository;
        this.transactionRepository = transactionRepository;
        this.welfareClaimRepository = welfareClaimRepository;
        this.loanRepository = loanRepository;
        this.repaymentRepository = repaymentRepository;
        this.penaltyRepository = penaltyRepository;
        this.writeOffRepository = writeOffRepository;
        this.memberRepository = memberRepository;
        this.branchRepository = branchRepository;
        this.subscriptionPaymentRepository = subscriptionPaymentRepository;
        this.paymentAccountRepository = paymentAccountRepository;
        this.authService = authService;
        this.auditService = auditService;
    }

    @GetMapping("/accounting-periods")
    ResponseEntity<?> listAccountingPeriods(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        List<AccountingPeriod> periods = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? periodRepository.findAllByOrderByTenantIdAscPeriodDesc()
                : periodRepository.findByTenantIdOrderByPeriodDesc(tenantId);

        return ResponseEntity.ok(ApiResponse.of(periods.stream().map(AccountingPeriodResponse::from).toList()));
    }

    @PostMapping("/accounting-periods")
    ResponseEntity<?> createAccountingPeriod(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateAccountingPeriodRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }
        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();
        String periodKey;
        try {
            periodKey = YearMonth.parse(body.period().trim()).toString();
        } catch (DateTimeParseException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_ACCOUNTING_PERIOD", "Accounting period must use YYYY-MM format."));
        }
        if (periodRepository.findByTenantIdAndPeriod(tenantId, periodKey).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "ACCOUNTING_PERIOD_EXISTS", "That accounting period already exists."));
        }
        AccountingPeriod saved = periodRepository.save(new AccountingPeriod(
                "period_" + UUID.randomUUID(), tenantId, periodKey, "open", currentSession.user().getId()));
        auditService.record(tenantId, currentSession.user(), "Created accounting period " + periodKey,
                "accounting_period", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(AccountingPeriodResponse.from(saved)));
    }

    @PatchMapping("/accounting-periods/{periodId}/status")
    ResponseEntity<?> updateAccountingPeriodStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String periodId,
            @Valid @RequestBody UpdateAccountingPeriodStatusRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String status = body.status().trim();
        if (!PERIOD_STATUSES.contains(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ACCOUNTING_PERIOD_STATUS", "Accounting period can only be open or closed."));
        }

        return periodRepository.findById(periodId)
                .<ResponseEntity<?>>map(period -> {
                    if (!canAccess(currentSession, period.getTenantId())) return tenantAccessDenied();
                    period.updateStatus(status, currentSession.user().getId());
                    AccountingPeriod saved = periodRepository.save(period);
                    auditService.record(
                            saved.getTenantId(),
                            currentSession.user(),
                            ("closed".equals(status) ? "Closed" : "Reopened") + " accounting period " + saved.getPeriod(),
                            "accounting_period",
                            saved.getId(),
                            request.getRemoteAddr());
                    return ResponseEntity.ok(ApiResponse.of(AccountingPeriodResponse.from(saved)));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "ACCOUNTING_PERIOD_NOT_FOUND", "Accounting period not found.")));
    }

    @GetMapping("/chart-of-accounts")
    ResponseEntity<?> listChartOfAccounts(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        return ResponseEntity.ok(ApiResponse.of(chartRepository.findAllByOrderByCodeAsc()
                .stream()
                .map(ChartOfAccountResponse::from)
                .toList()));
    }

    @GetMapping("/journal-entries")
    ResponseEntity<?> listJournalEntries(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();

        Map<String, ChartOfAccount> accounts = chartRepository.findAllByOrderByCodeAsc()
                .stream()
                .collect(java.util.stream.Collectors.toMap(ChartOfAccount::getCode, account -> account));

        List<JournalEntryResponse> entries = java.util.stream.Stream.concat(
                java.util.stream.Stream.concat(
                        java.util.stream.Stream.concat(
                                transactionJournalEntries(tenantId, currentSession, accounts).stream(),
                                loanDisbursementJournalEntries(tenantId, currentSession, accounts).stream()),
                        java.util.stream.Stream.concat(
                                loanRepaymentJournalEntries(tenantId, currentSession, accounts).stream(),
                                java.util.stream.Stream.concat(
                                        subscriptionPaymentJournalEntries(tenantId, currentSession, accounts).stream(),
                                        java.util.stream.Stream.concat(
                                                expenseJournalEntries(tenantId, currentSession, accounts).stream(),
                                                java.util.stream.Stream.concat(
                                                        welfareClaimJournalEntries(tenantId, currentSession, accounts).stream(),
                                                        assetJournalEntries(tenantId, currentSession, accounts).stream()))))),
                loanServicingJournalEntries(tenantId, currentSession, accounts).stream())
                .sorted(Comparator.comparing(JournalEntryResponse::postedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();

        return ResponseEntity.ok(ApiResponse.of(entries));
    }

    @GetMapping("/suppliers")
    ResponseEntity<?> listSuppliers(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();

        List<Supplier> suppliers = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? supplierRepository.findAllByOrderByTenantIdAscNameAsc()
                : supplierRepository.findByTenantIdOrderByNameAsc(tenantId);

        return ResponseEntity.ok(ApiResponse.of(suppliers.stream().map(SupplierResponse::from).toList()));
    }

    @PostMapping("/suppliers")
    ResponseEntity<?> createSupplier(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateSupplierRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        String name = body.name().trim();
        if (supplierRepository.existsByTenantIdAndNameIgnoreCase(tenantId, name)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SUPPLIER_EXISTS", "A supplier with that name already exists for this tenant."));
        }

        Supplier supplier = supplierRepository.save(new Supplier(
                "supplier_" + UUID.randomUUID(),
                tenantId,
                name,
                blankToNull(body.phone()),
                blankToNull(body.email()),
                blankToNull(body.taxId()),
                currentSession.user().getId()));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Created supplier " + supplier.getName(),
                "supplier",
                supplier.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(SupplierResponse.from(supplier)));
    }

    @GetMapping("/expenses")
    ResponseEntity<?> listExpenses(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();

        List<Expense> expenses = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? expenseRepository.findAllByOrderByTenantIdAscExpenseDateDescCreatedAtDesc()
                : expenseRepository.findByTenantIdOrderByExpenseDateDescCreatedAtDesc(tenantId);

        return ResponseEntity.ok(ApiResponse.of(expenses.stream().map(ExpenseResponse::from).toList()));
    }

    @PostMapping("/expenses")
    ResponseEntity<?> createExpense(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateExpenseRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        String accountCode = body.accountCode().trim();
        ChartOfAccount account = chartRepository.findById(accountCode).orElse(null);
        if (account == null || !"expense".equals(account.getType())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_EXPENSE_ACCOUNT", "Expense account code must exist and be an expense account."));
        }

        String channel = body.channel().trim();
        if (!EXPENSE_CHANNELS.contains(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_EXPENSE_CHANNEL", "Unsupported expense payment channel."));
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_EXPENSE_AMOUNT", "Expense amount must be greater than zero."));
        }

        String supplierId = blankToNull(body.supplierId());
        if (supplierId != null && supplierRepository.findById(supplierId)
                .filter(supplier -> supplier.getTenantId().equals(tenantId))
                .isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_SUPPLIER", "Supplier does not exist for this tenant."));
        }

        LocalDate expenseDate = body.expenseDate() == null ? LocalDate.now() : body.expenseDate();
        if (periodService.isClosed(tenantId, expenseDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Accounting period " + periodService.periodKey(expenseDate) + " is closed."));
        }

        String reference = body.reference() == null || body.reference().isBlank()
                ? referenceForExpense(tenantId)
                : body.reference().trim();
        if (expenseRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, reference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "EXPENSE_REFERENCE_EXISTS", "An expense with that reference already exists for this tenant."));
        }

        Expense expense = expenseRepository.save(new Expense(
                "expense_" + UUID.randomUUID(),
                tenantId,
                supplierId,
                accountCode,
                amount,
                channel,
                reference,
                body.description() == null ? "" : body.description().trim(),
                expenseDate,
                currentSession.user().getId()));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Posted expense " + expense.getReference(),
                "expense",
                expense.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(ExpenseResponse.from(expense)));
    }

    @GetMapping("/assets")
    ResponseEntity<?> listAssets(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) return tenantAccessDenied();

        List<Asset> assets = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? assetRepository.findAllByOrderByTenantIdAscPurchaseDateDescCreatedAtDesc()
                : assetRepository.findByTenantIdOrderByPurchaseDateDescCreatedAtDesc(tenantId);

        return ResponseEntity.ok(ApiResponse.of(assets.stream().map(this::assetResponse).toList()));
    }

    @PostMapping("/assets")
    ResponseEntity<?> createAsset(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateAssetRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        String category = body.category().trim();
        if (!ASSET_CATEGORIES.contains(category)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_CATEGORY", "Unsupported fixed asset category."));
        }

        String assetAccountCode = body.assetAccountCode().trim();
        ChartOfAccount account = chartRepository.findById(assetAccountCode).orElse(null);
        if (account == null || !"asset".equals(account.getType()) || "1310".equals(assetAccountCode)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_ACCOUNT", "Asset account code must be a fixed asset account."));
        }

        String channel = body.channel().trim();
        if (!EXPENSE_CHANNELS.contains(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_CHANNEL", "Unsupported asset payment channel."));
        }
        BigDecimal cost = Money.normalize(body.cost());
        if (cost.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_COST", "Asset cost must be greater than zero."));
        }

        BigDecimal salvageValue = body.salvageValue() == null ? Money.normalize(BigDecimal.ZERO) : Money.normalize(body.salvageValue());
        if (salvageValue.compareTo(BigDecimal.ZERO) < 0 || salvageValue.compareTo(cost) >= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_SALVAGE_VALUE", "Salvage value must be at least zero and less than cost."));
        }
        if (body.usefulLifeMonths() == null || body.usefulLifeMonths() <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_LIFE", "Useful life must be greater than zero months."));
        }

        LocalDate purchaseDate = body.purchaseDate() == null ? LocalDate.now() : body.purchaseDate();
        if (purchaseDate.isAfter(LocalDate.now())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FUTURE_POSTING_DATE", "Asset purchase date cannot be in the future."));
        }
        if (periodService.isClosed(tenantId, purchaseDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Accounting period " + periodService.periodKey(purchaseDate) + " is closed."));
        }

        String reference = body.reference() == null || body.reference().isBlank()
                ? referenceForAsset(tenantId)
                : body.reference().trim();
        if (assetRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, reference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ASSET_REFERENCE_EXISTS", "An asset with that reference already exists for this tenant."));
        }

        Asset asset = assetRepository.save(new Asset(
                "asset_" + UUID.randomUUID(),
                tenantId,
                body.name().trim(),
                category,
                assetAccountCode,
                cost,
                salvageValue,
                body.usefulLifeMonths(),
                purchaseDate,
                body.depreciationStartDate() == null ? purchaseDate.withDayOfMonth(1) : body.depreciationStartDate(),
                channel,
                reference,
                blankToNull(body.location()),
                blankToNull(body.custodianUserId()),
                currentSession.user().getId()));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Registered asset " + asset.getReference(),
                "asset",
                asset.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(assetResponse(asset)));
    }

    @PatchMapping("/assets/{assetId}/lifecycle")
    @Transactional
    ResponseEntity<?> updateAssetLifecycle(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String assetId,
            @Valid @RequestBody AssetLifecycleRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }
        Asset asset = assetRepository.findByIdForUpdate(assetId).orElse(null);
        if (asset == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "ASSET_NOT_FOUND", "Fixed asset not found."));
        }
        if (!canAccess(currentSession, asset.getTenantId())) return tenantAccessDenied();
        if ("disposed".equals(asset.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ASSET_ALREADY_DISPOSED", "Disposed assets cannot be changed."));
        }
        String action = body.action().trim().toLowerCase();
        if (!ASSET_ACTIONS.contains(action)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_ASSET_ACTION", "Unsupported fixed asset lifecycle action."));
        }
        if (body.notes() == null || body.notes().isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "ASSET_ACTION_NOTES_REQUIRED", "Enter the reason or supporting notes for this asset action."));
        }
        LocalDate effectiveDate = body.effectiveDate() == null ? LocalDate.now() : body.effectiveDate();
        if (effectiveDate.isAfter(LocalDate.now())) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FUTURE_POSTING_DATE", "Asset action date cannot be in the future."));
        }
        if (effectiveDate.isBefore(asset.getPurchaseDate())) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "ASSET_ACTION_BEFORE_PURCHASE", "Asset action date cannot be before the purchase date."));
        }
        if (periodService.isClosed(asset.getTenantId(), effectiveDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "The accounting period for this action is closed."));
        }
        String idempotencyKey = body.idempotencyKey() == null ? "" : body.idempotencyKey().trim();
        if (idempotencyKey.isEmpty() || idempotencyKey.length() > 160) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "IDEMPOTENCY_KEY_REQUIRED", "Provide an idempotency key of at most 160 characters for this asset action."));
        }
        if (assetLifecycleEventRepository.findByTenantIdAndIdempotencyKey(asset.getTenantId(), idempotencyKey).isPresent()) {
            return ResponseEntity.ok(ApiResponse.of(assetResponse(asset)));
        }
        AssetLifecycleEvent latestEvent = assetLifecycleEventRepository
                .findTopByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc(asset.getId(), asset.getTenantId())
                .orElse(null);
        if (latestEvent != null && effectiveDate.isBefore(latestEvent.getEffectiveDate())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "ASSET_ACTION_OUT_OF_SEQUENCE", "Asset actions must be recorded in effective-date order."));
        }
        BigDecimal previousValue = AssetValuation.carryingValue(asset);
        String previousLocation = asset.getLocation();
        String previousCustodianUserId = asset.getCustodianUserId();
        switch (action) {
            case "transfer" -> {
                if (body.location() == null || body.location().isBlank()) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "ASSET_LOCATION_REQUIRED", "Enter the new asset location."));
                }
                asset.transfer(body.location().trim(), blankToNull(body.custodianUserId()));
            }
            case "revalue", "impair" -> {
                BigDecimal value = body.amount() == null ? null : Money.normalize(body.amount());
                if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "ASSET_VALUE_REQUIRED", "Enter a valid current asset value."));
                }
                BigDecimal current = AssetValuation.netBookValue(asset, effectiveDate);
                if ("impair".equals(action) && value.compareTo(current) >= 0) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_IMPAIRMENT_VALUE", "Impaired value must be below the current net book value."));
                }
                if ("revalue".equals(action) && value.compareTo(current) <= 0) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_REVALUATION_VALUE", "Revalued amount must be above the current net book value."));
                }
                asset.setCurrentValue(value, effectiveDate, AssetValuation.accumulatedDepreciation(asset, effectiveDate));
            }
            case "maintenance" -> {
                if (body.notes() == null || body.notes().isBlank()) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "MAINTENANCE_NOTES_REQUIRED", "Enter maintenance details."));
                }
                asset.recordMaintenance(effectiveDate, body.notes().trim());
            }
            case "dispose" -> {
                BigDecimal proceeds = body.amount() == null ? Money.normalize(BigDecimal.ZERO) : Money.normalize(body.amount());
                if (proceeds.compareTo(BigDecimal.ZERO) < 0) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_DISPOSAL_PROCEEDS", "Disposal proceeds cannot be negative."));
                }
                if (proceeds.compareTo(BigDecimal.ZERO) > 0
                        && (body.channel() == null || !EXPENSE_CHANNELS.contains(body.channel().trim()))) {
                    return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                            400, "DISPOSAL_CHANNEL_REQUIRED", "Choose the account that received the disposal proceeds."));
                }
                asset.dispose(effectiveDate, proceeds);
            }
            default -> throw new IllegalStateException("Unhandled asset action");
        }
        Asset saved = assetRepository.save(asset);
        BigDecimal newValue = AssetValuation.carryingValue(saved);
        BigDecimal actionAmount = body.amount() == null ? null : Money.normalize(body.amount());
        assetLifecycleEventRepository.save(new AssetLifecycleEvent(
                "asset_event_" + UUID.randomUUID(),
                saved.getTenantId(),
                saved.getId(),
                action,
                previousValue,
                newValue,
                actionAmount,
                blankToNull(body.channel()),
                idempotencyKey,
                previousLocation,
                saved.getLocation(),
                previousCustodianUserId,
                saved.getCustodianUserId(),
                body.notes().trim(),
                effectiveDate,
                currentSession.user().getId()));
        auditService.record(asset.getTenantId(), currentSession.user(),
                "Recorded " + action + " for fixed asset " + asset.getReference(),
                "asset", asset.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(assetResponse(saved)));
    }

    @GetMapping("/assets/{assetId}/lifecycle")
    ResponseEntity<?> assetLifecycleHistory(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String assetId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }
        Asset asset = assetRepository.findById(assetId).orElse(null);
        if (asset == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "ASSET_NOT_FOUND", "Fixed asset not found."));
        }
        if (!canAccess(currentSession, asset.getTenantId())) return tenantAccessDenied();
        return ResponseEntity.ok(ApiResponse.of(assetLifecycleEventRepository
                .findByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc(assetId, asset.getTenantId())
                .stream()
                .map(AssetLifecycleEventResponse::from)
                .toList()));
    }

    @GetMapping("/statement-lines")
    ResponseEntity<?> listStatementLines(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        if (!branchScope(currentSession, tenantId).isEmpty()) return branchAccessDenied("Cannot access SACCO-wide statement lines from a branch-scoped account.");

        List<StatementLine> lines = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? statementLineRepository.findAllByOrderByTenantIdAscStatementDateDescCreatedAtDesc()
                : statementLineRepository.findByTenantIdOrderByStatementDateDescCreatedAtDesc(tenantId);

        return ResponseEntity.ok(ApiResponse.of(lines.stream().map(StatementLineResponse::from).toList()));
    }

    @PostMapping("/statement-lines")
    ResponseEntity<?> createStatementLine(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateStatementLineRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        String channel = body.channel().trim();
        if (!AccountingRules.statementChannel(channel)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_STATEMENT_CHANNEL", "Unsupported statement channel."));
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_STATEMENT_AMOUNT", "Statement amount cannot be zero."));
        }

        String externalReference = body.externalReference().trim();
        if (statementLineRepository.existsByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "STATEMENT_LINE_EXISTS", "A statement line with that reference already exists for this tenant."));
        }

        LocalDate statementDate = body.statementDate() == null ? LocalDate.now() : body.statementDate();
        if (periodService.isClosed(tenantId, statementDate)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "ACCOUNTING_PERIOD_CLOSED", "Accounting period " + periodService.periodKey(statementDate) + " is closed."));
        }

        StatementLine line = statementLineRepository.save(new StatementLine(
                "statement_" + UUID.randomUUID(),
                tenantId,
                accountForChannel(channel),
                channel,
                amount,
                externalReference,
                body.description() == null ? "" : body.description().trim(),
                statementDate,
                currentSession.user().getId()));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported statement line " + line.getExternalReference(),
                "statement_line",
                line.getId(),
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(StatementLineResponse.from(line)));
    }

    @PatchMapping("/statement-lines/{lineId}/collection-account")
    ResponseEntity<?> assignStatementLineCollectionAccount(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String lineId,
            @Valid @RequestBody AssignCollectionAccountRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        StatementLine line = statementLineRepository.findById(lineId).orElse(null);
        if (line == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "STATEMENT_LINE_NOT_FOUND", "Statement line not found."));
        }
        if (!canAccess(currentSession, line.getTenantId())) return tenantAccessDenied();
        if (!branchScope(currentSession, line.getTenantId()).isEmpty()) {
            return branchAccessDenied("Cannot reconcile SACCO-wide statement lines from a branch-scoped account.");
        }

        String requestedAccountId = body.collectionAccountId() == null || body.collectionAccountId().isBlank()
                ? null
                : body.collectionAccountId().trim();
        com.methaltech.sacco.tenant.SaccoPaymentAccount account = null;
        if (requestedAccountId != null) {
            account = paymentAccountRepository.findByIdAndTenantId(requestedAccountId, line.getTenantId()).orElse(null);
            if (account == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO."));
            }
            if (!account.isActive()) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "PAYMENT_ACCOUNT_INACTIVE", "Cannot attribute reconciliation to a deactivated collection account."));
            }
        }

        line.assignCollectionAccount(requestedAccountId);
        StatementLine saved = statementLineRepository.save(line);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                requestedAccountId == null
                        ? "Cleared collection account for statement line " + saved.getExternalReference()
                        : "Attributed statement line " + saved.getExternalReference() + " to collection account " + account.getAccountNumber(),
                "statement_line",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(StatementLineResponse.from(saved, null, account)));
    }

    @PostMapping("/statement-lines/batch")
    ResponseEntity<?> importStatementLines(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ImportStatementLinesRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }

        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();
        if (body.lines() == null || body.lines().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "EMPTY_STATEMENT_IMPORT", "Bank statement import requires at least one line."));
        }

        List<StatementImportError> errors = validateStatementImport(tenantId, body.lines());
        if (!errors.isEmpty()) {
            return ResponseEntity.badRequest().body(ApiResponse.of(new StatementImportResponse(List.of(), errors)));
        }

        List<StatementLine> imported = body.lines().stream()
                .map(line -> statementLineRepository.save(new StatementLine(
                        "statement_" + UUID.randomUUID(),
                        tenantId,
                        accountForChannel(line.channel().trim()),
                        line.channel().trim(),
                        Money.normalize(line.amount()),
                        line.externalReference().trim(),
                        line.description() == null ? "" : line.description().trim(),
                        line.statementDate() == null ? LocalDate.now() : line.statementDate(),
                        currentSession.user().getId())))
                .toList();
        auditService.record(
                tenantId,
                currentSession.user(),
                "Imported " + imported.size() + " statement lines",
                "statement_line_import",
                tenantId,
                request.getRemoteAddr());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(new StatementImportResponse(imported.stream().map(StatementLineResponse::from).toList(), List.of())));
    }

    @GetMapping("/reconciliation")
    ResponseEntity<?> getReconciliation(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null) return tenantAccessDenied();
        if (!branchScope(currentSession, tenantId).isEmpty()) return branchAccessDenied("Cannot access SACCO-wide reconciliation from a branch-scoped account.");

        List<String> tenantIds = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? statementLineRepository.findAll().stream().map(StatementLine::getTenantId).distinct().toList()
                : List.of(tenantId);
        return ResponseEntity.ok(ApiResponse.of(reconciliationForTenants(tenantIds, currentSession)));
    }

    private List<JournalEntryResponse> transactionJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<FinancialTransaction> transactions = authService.isPlatform(currentSession.user()) && tenantId == null
                ? transactionRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : transactionRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            transactions = transactionRepository.findByTenantIdAndBranchIdInOrderByCreatedAtDesc(tenantId, branchScope);
        }

        return transactions.stream()
                .filter(transaction -> "posted".equals(transaction.getStatus()))
                .map(transaction -> {
                    String cashAccount = accountForChannel(transaction.getChannel());
                    boolean reversal = transaction.getOriginalTransactionId() != null;
                    List<JournalLineResponse> lines;
                    if ("withdrawal".equals(transaction.getType())) {
                        lines = new java.util.ArrayList<>();
                        lines.add(line("2000", reversal ? BigDecimal.ZERO : transaction.getTotalDebit(),
                                reversal ? transaction.getTotalDebit() : BigDecimal.ZERO, transaction.getMemberId(), accounts));
                        lines.add(line(cashAccount, reversal ? transaction.getAmount() : BigDecimal.ZERO,
                                reversal ? BigDecimal.ZERO : transaction.getAmount(), transaction.getMemberId(), accounts));
                        if (transaction.getWithdrawalFee().signum() > 0) {
                            BigDecimal fee = transaction.getWithdrawalFee();
                            lines.add(line("4030", reversal ? fee : BigDecimal.ZERO,
                                    reversal ? BigDecimal.ZERO : fee, transaction.getMemberId(), accounts));
                        }
                    } else {
                        lines = reversal
                                ? List.of(
                                        line(accountForTransactionType(transaction.getType()), transaction.getAmount(), BigDecimal.ZERO, transaction.getMemberId(), accounts),
                                        line(cashAccount, BigDecimal.ZERO, transaction.getAmount(), transaction.getMemberId(), accounts))
                                : List.of(
                                        line(cashAccount, transaction.getAmount(), BigDecimal.ZERO, transaction.getMemberId(), accounts),
                                        line(accountForTransactionType(transaction.getType()), BigDecimal.ZERO, transaction.getAmount(), transaction.getMemberId(), accounts));
                    }
                    return journal(
                            "je_" + transaction.getId(),
                            transaction.getTenantId(),
                            reversal ? "financial_transaction_reversal" : "financial_transaction",
                            transaction.getId(),
                            transaction.getReference(),
                            transaction.getNarration() == null || transaction.getNarration().isBlank()
                                    ? "Posted " + transaction.getType().replace('_', ' ')
                                    : transaction.getNarration(),
                            transaction.getPostedAt() == null ? transaction.getUpdatedAt() : transaction.getPostedAt(),
                            lines);
                })
                .toList();
    }

    private List<JournalEntryResponse> loanDisbursementJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<Loan> loans = authService.isPlatform(currentSession.user()) && tenantId == null
                ? loanRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : loanRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            loans = loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope);
        }

        return loans.stream()
                .filter(loan -> loan.getDisbursedAt() != null)
                .map(loan -> journal(
                        "je_disbursement_" + loan.getId(),
                        loan.getTenantId(),
                        "loan_disbursement",
                        loan.getId(),
                        loan.getId(),
                        "Disbursed " + loan.getProduct(),
                        loan.getDisbursedAt(),
                        List.of(
                                line("1100", loan.getAmount(), BigDecimal.ZERO, loan.getMemberId(), accounts),
                                line(accountForChannel(loan.getChannel()), BigDecimal.ZERO, loan.getAmount(), loan.getMemberId(), accounts))))
                .toList();
    }

    private List<JournalEntryResponse> loanRepaymentJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<LoanRepayment> repayments = repaymentRepository.findAll();
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            List<String> loanIds = loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branchScope).stream()
                    .map(Loan::getId)
                    .toList();
            repayments = loanIds.isEmpty() ? List.of() : repaymentRepository.findByLoanIdIn(loanIds);
        }

        return repayments.stream()
                .filter(repayment -> authService.isPlatform(currentSession.user()) && tenantId == null
                        || repayment.getTenantId().equals(tenantId))
                .map(repayment -> journal(
                        "je_" + repayment.getId(),
                        repayment.getTenantId(),
                        "loan_repayment",
                        repayment.getId(),
                        repayment.getReference(),
                        repayment.getNarration() == null || repayment.getNarration().isBlank()
                                ? "Recorded loan repayment"
                                : repayment.getNarration(),
                        repayment.getReceivedAt(),
                        List.of(
                                line(accountForChannel(repayment.getChannel()), repayment.getAmount(), BigDecimal.ZERO, repayment.getMemberId(), accounts),
                                line("1100", BigDecimal.ZERO, repayment.getAmount(), repayment.getMemberId(), accounts))))
                .toList();
    }

    private List<JournalEntryResponse> loanServicingJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<LoanPenaltyAssessment> penaltyItems = authService.isPlatform(currentSession.user()) && tenantId == null
                ? penaltyRepository.findAllByOrderByAssessedAtDesc()
                : penaltyRepository.findByTenantIdOrderByAssessedAtDesc(tenantId);
        List<LoanWriteOff> writeOffItems = authService.isPlatform(currentSession.user()) && tenantId == null
                ? writeOffRepository.findAllByOrderByWrittenOffAtDesc()
                : writeOffRepository.findByTenantIdOrderByWrittenOffAtDesc(tenantId);
        List<String> branches = branchScope(currentSession, tenantId);
        if (!branches.isEmpty()) {
            Set<String> loanIds = new HashSet<>(loanRepository.findByTenantIdAndMemberBranchIds(tenantId, branches).stream()
                    .map(Loan::getId).toList());
            penaltyItems = penaltyItems.stream().filter(item -> loanIds.contains(item.getLoanId())).toList();
            writeOffItems = writeOffItems.stream().filter(item -> loanIds.contains(item.getLoanId())).toList();
        }
        List<JournalEntryResponse> penalties = penaltyItems.stream()
                .map(item -> penaltyJournal(item, accounts))
                .toList();
        List<JournalEntryResponse> writeOffs = writeOffItems.stream()
                .map(item -> writeOffJournal(item, accounts))
                .toList();
        return java.util.stream.Stream.concat(penalties.stream(), writeOffs.stream()).toList();
    }

    private JournalEntryResponse penaltyJournal(LoanPenaltyAssessment item, Map<String, ChartOfAccount> accounts) {
        return journal("je_" + item.getId(), item.getTenantId(), "loan_penalty", item.getId(), item.getReference(),
                item.getReason(), item.getAssessedAt(), List.of(
                        line("1100", item.getAmount(), BigDecimal.ZERO, null, accounts),
                        line("4010", BigDecimal.ZERO, item.getAmount(), null, accounts)));
    }

    private JournalEntryResponse writeOffJournal(LoanWriteOff item, Map<String, ChartOfAccount> accounts) {
        return journal("je_" + item.getId(), item.getTenantId(), "loan_write_off", item.getId(),
                item.getResolutionReference(), item.getReason(), item.getWrittenOffAt(), List.of(
                        line("5060", item.getAmount(), BigDecimal.ZERO, null, accounts),
                        line("1100", BigDecimal.ZERO, item.getAmount(), null, accounts)));
    }

    private List<JournalEntryResponse> expenseJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<Expense> expenses = authService.isPlatform(currentSession.user()) && tenantId == null
                ? expenseRepository.findAllByOrderByTenantIdAscExpenseDateDescCreatedAtDesc()
                : expenseRepository.findByTenantIdOrderByExpenseDateDescCreatedAtDesc(tenantId);
        if (!branchScope(currentSession, tenantId).isEmpty()) {
            return List.of();
        }

        return expenses.stream()
                .filter(expense -> "posted".equals(expense.getStatus()))
                .map(expense -> journal(
                        "je_" + expense.getId(),
                        expense.getTenantId(),
                        "expense",
                        expense.getId(),
                        expense.getReference(),
                        expense.getDescription() == null || expense.getDescription().isBlank()
                                ? "Posted operating expense"
                                : expense.getDescription(),
                        expense.getCreatedAt(),
                        List.of(
                                line(expense.getAccountCode(), expense.getAmount(), BigDecimal.ZERO, null, accounts),
                                line(accountForChannel(expense.getChannel()), BigDecimal.ZERO, expense.getAmount(), null, accounts))))
                .toList();
    }

    private List<JournalEntryResponse> subscriptionPaymentJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<SubscriptionPayment> payments = authService.isPlatform(currentSession.user()) && tenantId == null
                ? subscriptionPaymentRepository.findAllByOrderByTenantIdAscReceivedAtDesc()
                : subscriptionPaymentRepository.findByTenantIdOrderByReceivedAtDesc(tenantId);
        if (!branchScope(currentSession, tenantId).isEmpty()) {
            return List.of();
        }

        return payments.stream()
                .map(payment -> journal(
                        "je_" + payment.getId(),
                        payment.getTenantId(),
                        "subscription_payment",
                        payment.getId(),
                        payment.getExternalReference(),
                        "Recorded platform subscription payment",
                        payment.getReceivedAt(),
                        List.of(
                                line("6100", payment.getAmount(), BigDecimal.ZERO, null, accounts),
                                line(accountForChannel(payment.getChannel()), BigDecimal.ZERO, payment.getAmount(), null, accounts))))
                .toList();
    }

    private List<JournalEntryResponse> welfareClaimJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<WelfareClaim> claims = authService.isPlatform(currentSession.user()) && tenantId == null
                ? welfareClaimRepository.findAllByOrderByTenantIdAscSubmittedAtDesc()
                : welfareClaimRepository.findByTenantIdOrderBySubmittedAtDesc(tenantId);
        List<String> branchScope = branchScope(currentSession, tenantId);
        if (!branchScope.isEmpty()) {
            Set<String> memberIds = memberRepository.findByTenantIdAndBranchIdInOrderByMembershipNoAsc(tenantId, branchScope)
                    .stream()
                    .map(Member::getId)
                    .collect(java.util.stream.Collectors.toSet());
            claims = claims.stream()
                    .filter(claim -> memberIds.contains(claim.getMemberId()))
                    .toList();
        }

        return claims.stream()
                .filter(claim -> "paid".equals(claim.getStatus()))
                .map(claim -> journal(
                        "je_" + claim.getId(),
                        claim.getTenantId(),
                        "welfare_claim",
                        claim.getId(),
                        claim.getReference(),
                        claim.getDescription() == null || claim.getDescription().isBlank()
                                ? "Paid welfare claim"
                                : claim.getDescription(),
                        claim.getPaidAt(),
                        List.of(
                                line("2200", claim.getAmount(), BigDecimal.ZERO, claim.getMemberId(), accounts),
                                line(accountForChannel(claim.getChannel()), BigDecimal.ZERO, claim.getAmount(), claim.getMemberId(), accounts))))
                .toList();
    }

    private List<JournalEntryResponse> assetJournalEntries(
            String tenantId,
            AuthService.CurrentSession currentSession,
            Map<String, ChartOfAccount> accounts) {
        List<Asset> assets = authService.isPlatform(currentSession.user()) && tenantId == null
                ? assetRepository.findAllByOrderByTenantIdAscPurchaseDateDescCreatedAtDesc()
                : assetRepository.findByTenantIdOrderByPurchaseDateDescCreatedAtDesc(tenantId);
        if (!branchScope(currentSession, tenantId).isEmpty()) {
            return List.of();
        }

        List<JournalEntryResponse> entries = new ArrayList<>();
        for (Asset asset : assets) {
            entries.add(journal(
                            "je_acquisition_" + asset.getId(),
                            asset.getTenantId(),
                            "asset_acquisition",
                            asset.getId(),
                            asset.getReference(),
                            "Registered fixed asset " + asset.getName(),
                            asset.getPurchaseDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant(),
                            List.of(
                                    line(asset.getAssetAccountCode(), asset.getCost(), BigDecimal.ZERO, null, accounts),
                                    line(accountForChannel(asset.getChannel()), BigDecimal.ZERO, asset.getCost(), null, accounts))));
            LocalDate depreciationDate = asset.getDisposedAt() == null ? LocalDate.now() : asset.getDisposedAt();
            BigDecimal depreciation = AssetValuation.accumulatedDepreciation(asset, depreciationDate);
            if (depreciation.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(journal(
                            "je_depreciation_" + asset.getId(),
                            asset.getTenantId(),
                            "asset_depreciation",
                            asset.getId(),
                            asset.getReference() + "-DEP",
                            "Accumulated depreciation for " + asset.getName(),
                            depreciationDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(),
                            List.of(
                                    line("5050", depreciation, BigDecimal.ZERO, null, accounts),
                                    line("1310", BigDecimal.ZERO, depreciation, null, accounts))));
            }
        }

        Map<String, Asset> assetsById = assets.stream()
                .collect(java.util.stream.Collectors.toMap(Asset::getId, asset -> asset));
        List<AssetLifecycleEvent> events = authService.isPlatform(currentSession.user()) && tenantId == null
                ? assetLifecycleEventRepository.findAllByOrderByTenantIdAscEffectiveDateAscCreatedAtAsc()
                : assetLifecycleEventRepository.findByTenantIdOrderByEffectiveDateAscCreatedAtAsc(tenantId);
        for (AssetLifecycleEvent event : events) {
            Asset asset = assetsById.get(event.getAssetId());
            if (asset == null) continue;
            List<JournalLineResponse> lines = lifecycleLines(event, asset, events, accounts);
            if (lines.isEmpty()) continue;
            entries.add(journal(
                    "je_asset_event_" + event.getId(),
                    event.getTenantId(),
                    "asset_" + event.getAction(),
                    event.getAssetId(),
                    asset.getReference() + "-" + event.getAction().toUpperCase(),
                    event.getNotes(),
                    event.getEffectiveDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant(),
                    lines));
        }
        return entries;
    }

    private List<JournalLineResponse> lifecycleLines(
            AssetLifecycleEvent event,
            Asset asset,
            List<AssetLifecycleEvent> events,
            Map<String, ChartOfAccount> accounts) {
        BigDecimal previous = event.getPreviousValue() == null ? BigDecimal.ZERO : event.getPreviousValue();
        BigDecimal current = event.getNewValue() == null ? BigDecimal.ZERO : event.getNewValue();
        if ("revalue".equals(event.getAction())) {
            BigDecimal increase = current.subtract(previous);
            if (increase.compareTo(BigDecimal.ZERO) <= 0) return List.of();
            return List.of(
                    line(asset.getAssetAccountCode(), increase, BigDecimal.ZERO, null, accounts),
                    line("3200", BigDecimal.ZERO, increase, null, accounts));
        }
        if ("impair".equals(event.getAction())) {
            BigDecimal reduction = previous.subtract(current);
            if (reduction.compareTo(BigDecimal.ZERO) <= 0) return List.of();
            AssetAdjustmentState state = adjustmentStateBefore(event, events);
            BigDecimal reserveReduction = state.reserve().min(reduction);
            List<JournalLineResponse> lines = new ArrayList<>();
            if (reserveReduction.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(line("3200", reserveReduction, BigDecimal.ZERO, null, accounts));
            }
            BigDecimal expense = reduction.subtract(reserveReduction);
            if (expense.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(line("5070", expense, BigDecimal.ZERO, null, accounts));
            }
            lines.add(line("1320", BigDecimal.ZERO, reduction, null, accounts));
            return lines;
        }
        if (!"dispose".equals(event.getAction()) || previous.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        AssetAdjustmentState state = adjustmentStateBefore(event, events);
        BigDecimal proceeds = event.getAmount() == null ? BigDecimal.ZERO : event.getAmount();
        BigDecimal depreciation = AssetValuation.accumulatedDepreciation(asset, event.getEffectiveDate());
        BigDecimal grossAsset = asset.getCost().add(state.grossRevaluation());
        BigDecimal ledgerCarryingValue = grossAsset.subtract(depreciation).subtract(state.accumulatedImpairment())
                .max(BigDecimal.ZERO);
        List<JournalLineResponse> lines = new ArrayList<>();
        if (proceeds.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(line(accountForChannel(event.getSettlementChannel()), proceeds, BigDecimal.ZERO, null, accounts));
        }
        if (depreciation.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(line("1310", depreciation, BigDecimal.ZERO, null, accounts));
        }
        if (state.accumulatedImpairment().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(line("1320", state.accumulatedImpairment(), BigDecimal.ZERO, null, accounts));
        }
        if (ledgerCarryingValue.compareTo(proceeds) > 0) {
            lines.add(line("5080", ledgerCarryingValue.subtract(proceeds), BigDecimal.ZERO, null, accounts));
        } else if (proceeds.compareTo(ledgerCarryingValue) > 0) {
            lines.add(line("4020", BigDecimal.ZERO, proceeds.subtract(ledgerCarryingValue), null, accounts));
        }
        lines.add(line(asset.getAssetAccountCode(), BigDecimal.ZERO, grossAsset, null, accounts));
        if (state.reserve().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(line("3200", state.reserve(), BigDecimal.ZERO, null, accounts));
            lines.add(line("3210", BigDecimal.ZERO, state.reserve(), null, accounts));
        }
        return lines;
    }

    private AssetAdjustmentState adjustmentStateBefore(
            AssetLifecycleEvent target,
            List<AssetLifecycleEvent> events) {
        BigDecimal grossRevaluation = BigDecimal.ZERO;
        BigDecimal reserve = BigDecimal.ZERO;
        BigDecimal accumulatedImpairment = BigDecimal.ZERO;
        for (AssetLifecycleEvent event : events) {
            if (!event.getAssetId().equals(target.getAssetId())) continue;
            if (event.getId().equals(target.getId())) break;
            BigDecimal previous = event.getPreviousValue() == null ? BigDecimal.ZERO : event.getPreviousValue();
            BigDecimal current = event.getNewValue() == null ? BigDecimal.ZERO : event.getNewValue();
            if ("revalue".equals(event.getAction())) {
                BigDecimal increase = current.subtract(previous).max(BigDecimal.ZERO);
                grossRevaluation = grossRevaluation.add(increase);
                reserve = reserve.add(increase);
            } else if ("impair".equals(event.getAction())) {
                BigDecimal reduction = previous.subtract(current).max(BigDecimal.ZERO);
                accumulatedImpairment = accumulatedImpairment.add(reduction);
                reserve = reserve.subtract(reserve.min(reduction));
            }
        }
        return new AssetAdjustmentState(grossRevaluation, reserve, accumulatedImpairment);
    }

    private ReconciliationResponse reconciliationForTenants(List<String> tenantIds, AuthService.CurrentSession currentSession) {
        Map<String, ChartOfAccount> accounts = chartRepository.findAllByOrderByCodeAsc()
                .stream()
                .collect(java.util.stream.Collectors.toMap(ChartOfAccount::getCode, account -> account));
        List<JournalEntryResponse> entries = tenantIds.stream()
                .flatMap(tenantId -> java.util.stream.Stream.concat(
                        java.util.stream.Stream.concat(
                                transactionJournalEntries(tenantId, currentSession, accounts).stream(),
                                loanDisbursementJournalEntries(tenantId, currentSession, accounts).stream()),
                        java.util.stream.Stream.concat(
                                loanRepaymentJournalEntries(tenantId, currentSession, accounts).stream(),
                                java.util.stream.Stream.concat(
                                        subscriptionPaymentJournalEntries(tenantId, currentSession, accounts).stream(),
                                        java.util.stream.Stream.concat(
                                                expenseJournalEntries(tenantId, currentSession, accounts).stream(),
                                                assetJournalEntries(tenantId, currentSession, accounts).stream())))))
                .toList();
        List<StatementLine> statementLines = (tenantIds.size() == 1
                ? statementLineRepository.findByTenantIdOrderByStatementDateDescCreatedAtDesc(tenantIds.get(0))
                : statementLineRepository.findAllByOrderByTenantIdAscStatementDateDescCreatedAtDesc()
                        .stream()
                        .filter(line -> tenantIds.contains(line.getTenantId()))
                        .toList())
                .stream()
                .filter(line -> STATEMENT_RECONCILIATION_ACCOUNTS.contains(line.getAccountCode()))
                .toList();
        List<LedgerLineResponse> ledgerLines = cashLedgerLines(entries);
        Map<String, List<com.methaltech.sacco.tenant.SaccoPaymentAccount>> collectionAccountsByTenant = new java.util.HashMap<>();
        Map<String, com.methaltech.sacco.tenant.SaccoPaymentAccount> collectionAccountsById = new java.util.HashMap<>();
        for (String tenantId : tenantIds.stream().distinct().toList()) {
            List<com.methaltech.sacco.tenant.SaccoPaymentAccount> tenantAccounts =
                    paymentAccountRepository.findByTenantIdOrderByChannelAscCreatedAtAsc(tenantId);
            // Suggestions only consider active accounts; confirmed lookups resolve any account (even deactivated).
            collectionAccountsByTenant.put(tenantId, tenantAccounts.stream()
                    .filter(com.methaltech.sacco.tenant.SaccoPaymentAccount::isActive)
                    .toList());
            tenantAccounts.forEach(account -> collectionAccountsById.put(account.getId(), account));
        }
        List<ReconciliationResponse.ReconciliationMatch> matches = new java.util.ArrayList<>();
        Set<String> matchedStatementIds = new HashSet<>();
        Set<String> matchedLedgerIds = new HashSet<>();

        for (StatementLine statementLine : statementLines) {
            LedgerLineResponse match = ledgerLines.stream()
                    .filter(ledgerLine -> !matchedLedgerIds.contains(ledgerLine.id()))
                    .filter(ledgerLine -> ledgerLine.tenantId().equals(statementLine.getTenantId()))
                    .filter(ledgerLine -> ledgerLine.accountCode().equals(statementLine.getAccountCode()))
                    .filter(ledgerLine -> ledgerLine.reference().equals(statementLine.getExternalReference()))
                    .filter(ledgerLine -> ledgerLine.amount().compareTo(statementLine.getAmount()) == 0)
                    .findFirst()
                    .orElse(null);
            if (match == null) continue;
            matchedStatementIds.add(statementLine.getId());
            matchedLedgerIds.add(match.id());
            matches.add(new ReconciliationResponse.ReconciliationMatch(
                    StatementLineResponse.from(
                            statementLine,
                            suggestCollectionAccount(statementLine, collectionAccountsByTenant),
                            collectionAccountsById.get(statementLine.getCollectionAccountId())),
                    match));
        }

        List<StatementLineResponse> unmatchedStatementLines = statementLines.stream()
                .filter(line -> !matchedStatementIds.contains(line.getId()))
                .map(line -> StatementLineResponse.from(
                        line,
                        suggestCollectionAccount(line, collectionAccountsByTenant),
                        collectionAccountsById.get(line.getCollectionAccountId())))
                .toList();
        List<LedgerLineResponse> unmatchedLedgerLines = ledgerLines.stream()
                .filter(line -> !matchedLedgerIds.contains(line.id()))
                .toList();

        BigDecimal matchedAmount = matches.stream()
                .map(match -> match.statementLine().amount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unmatchedStatementAmount = unmatchedStatementLines.stream()
                .map(line -> line.amount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unmatchedLedgerAmount = unmatchedLedgerLines.stream()
                .map(line -> line.amount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new ReconciliationResponse(
                new ReconciliationResponse.ReconciliationSummary(
                        statementLines.size(),
                        ledgerLines.size(),
                        matches.size(),
                        unmatchedStatementLines.size(),
                        unmatchedLedgerLines.size(),
                        matchedAmount,
                        unmatchedStatementAmount,
                        unmatchedLedgerAmount),
                matches,
                unmatchedStatementLines,
                unmatchedLedgerLines);
    }

    /**
     * Best-effort suggestion of which SACCO-owned collection account a statement line settled into,
     * so imported bank/mobile-money lines can be attributed to the right destination account. A line is
     * attributed to the first active collection account (for the line's tenant) whose account number
     * appears in the line's external reference or description. Returns null when no account matches.
     */
    private com.methaltech.sacco.tenant.SaccoPaymentAccount suggestCollectionAccount(
            StatementLine line,
            Map<String, List<com.methaltech.sacco.tenant.SaccoPaymentAccount>> collectionAccountsByTenant) {
        List<com.methaltech.sacco.tenant.SaccoPaymentAccount> accounts =
                collectionAccountsByTenant.get(line.getTenantId());
        if (accounts == null || accounts.isEmpty()) return null;
        String haystack = ((line.getExternalReference() == null ? "" : line.getExternalReference())
                + " " + (line.getDescription() == null ? "" : line.getDescription()))
                .toLowerCase(java.util.Locale.ROOT);
        if (haystack.isBlank()) return null;
        return accounts.stream()
                .filter(account -> account.getAccountNumber() != null && !account.getAccountNumber().isBlank())
                .filter(account -> haystack.contains(account.getAccountNumber().toLowerCase(java.util.Locale.ROOT)))
                .findFirst()
                .orElse(null);
    }

    private List<LedgerLineResponse> cashLedgerLines(List<JournalEntryResponse> entries) {
        List<LedgerLineResponse> lines = new java.util.ArrayList<>();
        for (JournalEntryResponse entry : entries) {
            for (int i = 0; i < entry.lines().size(); i++) {
                JournalLineResponse line = entry.lines().get(i);
                if (!STATEMENT_RECONCILIATION_ACCOUNTS.contains(line.accountCode())) continue;
                lines.add(new LedgerLineResponse(
                        entry.id() + "_" + i,
                        entry.tenantId(),
                        entry.id(),
                        entry.sourceType(),
                        entry.sourceId(),
                        entry.reference(),
                        entry.description(),
                        entry.postedAt(),
                        line.accountCode(),
                        line.accountName(),
                        line.debit().subtract(line.credit())));
            }
        }
        return lines;
    }

    private JournalEntryResponse journal(
            String id,
            String tenantId,
            String sourceType,
            String sourceId,
            String reference,
            String description,
            Instant postedAt,
            List<JournalLineResponse> lines) {
        BigDecimal debitTotal = lines.stream().map(JournalLineResponse::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal creditTotal = lines.stream().map(JournalLineResponse::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new JournalEntryResponse(
                id,
                tenantId,
                sourceType,
                sourceId,
                reference,
                description,
                postedAt,
                debitTotal,
                creditTotal,
                debitTotal.compareTo(creditTotal) == 0,
                lines);
    }

    private JournalLineResponse line(
            String accountCode,
            BigDecimal debit,
            BigDecimal credit,
            String memberId,
            Map<String, ChartOfAccount> accounts) {
        ChartOfAccount account = accounts.get(accountCode);
        return new JournalLineResponse(
                accountCode,
                account == null ? accountCode : account.getName(),
                account == null ? "unknown" : account.getType(),
                memberId,
                debit,
                credit);
    }

    private AssetResponse assetResponse(Asset asset) {
        BigDecimal depreciation = AssetValuation.accumulatedDepreciation(asset);
        return AssetResponse.from(asset, depreciation, AssetValuation.carryingValue(asset));
    }

    private String accountForChannel(String channel) {
        if (channel == null || channel.isBlank()) return "1010";
        return switch (channel) {
            case "cash" -> "1000";
            case "mobile_money" -> "1020";
            case "payroll_deduction", "payroll" -> "1030";
            case "bank", "manual" -> "1010";
            default -> "1010";
        };
    }

    private String accountForTransactionType(String type) {
        return switch (type) {
            case "share_purchase" -> "2100";
            case "welfare_contribution" -> "2200";
            case "savings_deposit", "withdrawal" -> "2000";
            default -> "2000";
        };
    }

    private String referenceForExpense(String tenantId) {
        return "EXP-" + tenantId.replace("tenant_", "").toUpperCase() + "-" + String.format("%04d", expenseRepository.countByTenantId(tenantId) + 1);
    }

    private String referenceForAsset(String tenantId) {
        return "AST-" + tenantId.replace("tenant_", "").toUpperCase() + "-" + String.format("%04d", assetRepository.countByTenantId(tenantId) + 1);
    }

    private List<StatementImportError> validateStatementImport(String tenantId, List<CreateStatementLineRequest> lines) {
        return StatementImportValidator.validate(
                        lines.stream()
                                .map(line -> new StatementImportValidator.ImportLine(
                                        line.channel(),
                                        line.amount(),
                                        line.externalReference(),
                                        line.statementDate()))
                                .toList(),
                        reference -> statementLineRepository.existsByTenantIdAndExternalReferenceIgnoreCase(tenantId, reference),
                        statementDate -> periodService.isClosed(tenantId, statementDate),
                        periodService::periodKey)
                .stream()
                .map(error -> new StatementImportError(error.rowNumber(), error.field(), error.code(), error.message()))
                .toList();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user()) && (requestedTenantId == null || requestedTenantId.isBlank())) {
            return null;
        }
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!authService.isPlatform(currentSession.user()) && !tenantId.equals(currentSession.user().getTenantId())) return null;
        return tenantId;
    }

    private boolean canAccess(AuthService.CurrentSession currentSession, String tenantId) {
        return authService.isPlatform(currentSession.user()) || tenantId.equals(currentSession.user().getTenantId());
    }

    private List<String> branchScope(AuthService.CurrentSession currentSession, String tenantId) {
        if (tenantId == null || authService.isPlatform(currentSession.user()) || authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return List.of();
        }
        return branchRepository.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, currentSession.user().getId()).stream()
                .map(Branch::getId)
                .toList();
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access accounting data for another tenant."));
    }

    private ResponseEntity<ApiErrorResponse> branchAccessDenied(String message) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", message));
    }

    record UpdateAccountingPeriodStatusRequest(@NotBlank String status) {
    }

    record CreateAccountingPeriodRequest(String tenantId, @NotBlank String period) {
    }

    record CreateStatementLineRequest(
            String tenantId,
            @NotBlank String channel,
            @NotNull BigDecimal amount,
            @NotBlank String externalReference,
            String description,
            LocalDate statementDate) {
    }

    record ImportStatementLinesRequest(
            String tenantId,
            @NotNull List<CreateStatementLineRequest> lines) {
    }

    /** Confirm/override the SACCO collection account for a statement line; null/blank clears the attribution. */
    record AssignCollectionAccountRequest(String collectionAccountId) {
    }

    record StatementImportResponse(
            List<StatementLineResponse> imported,
            List<StatementImportError> errors) {
    }

    record StatementImportError(
            int rowNumber,
            String field,
            String code,
            String message) {
    }

    record CreateSupplierRequest(
            String tenantId,
            @NotBlank String name,
            String phone,
            String email,
            String taxId) {
    }

    record CreateExpenseRequest(
            String tenantId,
            String supplierId,
            @NotBlank String accountCode,
            @NotNull BigDecimal amount,
            @NotBlank String channel,
            String reference,
            String description,
            LocalDate expenseDate) {
    }

    record CreateAssetRequest(
            String tenantId,
            @NotBlank String name,
            @NotBlank String category,
            @NotBlank String assetAccountCode,
            @NotNull BigDecimal cost,
            BigDecimal salvageValue,
            Integer usefulLifeMonths,
            LocalDate purchaseDate,
            LocalDate depreciationStartDate,
            @NotBlank String channel,
            String reference,
            String location,
            String custodianUserId) {
    }

    record AssetLifecycleRequest(
            @NotBlank String action,
            BigDecimal amount,
            LocalDate effectiveDate,
            String channel,
            String idempotencyKey,
            String location,
            String custodianUserId,
            String notes) {
    }

    private record AssetAdjustmentState(
            BigDecimal grossRevaluation,
            BigDecimal reserve,
            BigDecimal accumulatedImpairment) {
    }
}
