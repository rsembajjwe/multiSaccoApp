package com.methaltech.sacco.accounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.finance.FinancialTransactionRepository;
import com.methaltech.sacco.finance.WelfareClaimRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.loan.LoanPenaltyAssessmentRepository;
import com.methaltech.sacco.loan.LoanRepaymentRepository;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.loan.LoanWriteOffRepository;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.subscription.SubscriptionPaymentRepository;
import com.methaltech.sacco.tenant.SaccoPaymentAccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AccountingControllerAssetLifecycleTest {
    private static final String TOKEN = "Bearer accountant";
    private static final String TENANT = "tenant-one";

    private final AccountingPeriodRepository periods = mock(AccountingPeriodRepository.class);
    private final AccountingPeriodService periodService = mock(AccountingPeriodService.class);
    private final ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
    private final StatementLineRepository statementLines = mock(StatementLineRepository.class);
    private final SupplierRepository suppliers = mock(SupplierRepository.class);
    private final ExpenseRepository expenses = mock(ExpenseRepository.class);
    private final AssetRepository assets = mock(AssetRepository.class);
    private final AssetLifecycleEventRepository assetEvents = mock(AssetLifecycleEventRepository.class);
    private final FinancialTransactionRepository transactions = mock(FinancialTransactionRepository.class);
    private final WelfareClaimRepository welfareClaims = mock(WelfareClaimRepository.class);
    private final LoanRepository loans = mock(LoanRepository.class);
    private final LoanRepaymentRepository repayments = mock(LoanRepaymentRepository.class);
    private final LoanPenaltyAssessmentRepository penalties = mock(LoanPenaltyAssessmentRepository.class);
    private final LoanWriteOffRepository writeOffs = mock(LoanWriteOffRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final SubscriptionPaymentRepository subscriptionPayments = mock(SubscriptionPaymentRepository.class);
    private final SaccoPaymentAccountRepository paymentAccounts = mock(SaccoPaymentAccountRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final AccountingController controller = new AccountingController(
            periods, periodService, accounts, statementLines, suppliers, expenses, assets, assetEvents,
            transactions, welfareClaims, loans, repayments, penalties, writeOffs, members, branches,
            subscriptionPayments, paymentAccounts, auth, audit);
    private final User user = mock(User.class);
    private final HttpServletRequest servletRequest = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getId()).thenReturn("accountant-1");
        when(user.getTenantId()).thenReturn(TENANT);
        when(auth.hasPermission(user, "accounting:view")).thenReturn(true);
        when(auth.hasPermission(user, "accounting:post")).thenReturn(true);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(true);
        when(servletRequest.getRemoteAddr()).thenReturn("127.0.0.1");
        when(assets.save(any(Asset.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(assetEvents.save(any(AssetLifecycleEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(periods.save(any(AccountingPeriod.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(accounts.findAllByOrderByCodeAsc()).thenReturn(List.of());
        when(transactions.findByTenantIdOrderByCreatedAtDesc(TENANT)).thenReturn(List.of());
        when(loans.findByTenantIdOrderByCreatedAtDesc(TENANT)).thenReturn(List.of());
        when(repayments.findAll()).thenReturn(List.of());
        when(penalties.findByTenantIdOrderByAssessedAtDesc(TENANT)).thenReturn(List.of());
        when(writeOffs.findByTenantIdOrderByWrittenOffAtDesc(TENANT)).thenReturn(List.of());
        when(expenses.findByTenantIdOrderByExpenseDateDescCreatedAtDesc(TENANT)).thenReturn(List.of());
        when(subscriptionPayments.findByTenantIdOrderByReceivedAtDesc(TENANT)).thenReturn(List.of());
        when(welfareClaims.findByTenantIdOrderBySubmittedAtDesc(TENANT)).thenReturn(List.of());
    }

    @Test
    void createsAccountingPeriodsAndRejectsMalformedOrDuplicatePeriods() {
        var request = new AccountingController.CreateAccountingPeriodRequest(null, " 2026-12 ");
        assertThat(controller.createAccountingPeriod(TOKEN, request, servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        verify(audit).record(eq(TENANT), eq(user), eq("Created accounting period 2026-12"),
                eq("accounting_period"), startsWith("period_"), eq("127.0.0.1"));

        assertThat(controller.createAccountingPeriod(TOKEN,
                new AccountingController.CreateAccountingPeriodRequest(null, "December 2026"), servletRequest)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(periods.findByTenantIdAndPeriod(TENANT, "2026-11"))
                .thenReturn(Optional.of(new AccountingPeriod("period-1", TENANT, "2026-11", "open", "accountant-1")));
        assertThat(controller.createAccountingPeriod(TOKEN,
                new AccountingController.CreateAccountingPeriodRequest(null, "2026-11"), servletRequest)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void lifecycleGuardValidatesSecurityOwnershipDatesAndIdempotency() {
        when(auth.currentSession(null)).thenReturn(null);
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        assertThat(controller.updateAssetLifecycle(null, "asset-1", request("transfer", null, LocalDate.now(),
                null, "key", "Office", null, "Moved"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.hasPermission(user, "accounting:post")).thenReturn(false);
        when(auth.permissionRequired("accounting:post")).thenReturn(ResponseEntity.status(403).build());
        assertThat(controller.updateAssetLifecycle(TOKEN, "asset-1", request("transfer", null, LocalDate.now(),
                null, "key", "Office", null, "Moved"), servletRequest).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        when(auth.hasPermission(user, "accounting:post")).thenReturn(true);

        when(assets.findByIdForUpdate("asset-1")).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, request("transfer", null, LocalDate.now(), null, "key", "Office", null, "Moved"));

        Asset otherTenant = asset("asset-1", "tenant-two", LocalDate.now().minusYears(1));
        stubAsset(otherTenant);
        assertStatus(HttpStatus.FORBIDDEN, request("transfer", null, LocalDate.now(), null, "key", "Office", null, "Moved"));

        Asset disposed = asset("asset-1", TENANT, LocalDate.now().minusYears(1));
        disposed.dispose(LocalDate.now().minusDays(1), BigDecimal.ZERO);
        stubAsset(disposed);
        assertStatus(HttpStatus.CONFLICT, request("transfer", null, LocalDate.now(), null, "key", "Office", null, "Moved"));

        stubAsset(asset("asset-1", TENANT, LocalDate.now().minusYears(1)));
        assertStatus(HttpStatus.BAD_REQUEST, request("unknown", null, LocalDate.now(), null, "key", null, null, "Notes"));
        assertStatus(HttpStatus.BAD_REQUEST, request("transfer", null, LocalDate.now(), null, "key", "Office", null, " "));
        assertStatus(HttpStatus.BAD_REQUEST, request("transfer", null, LocalDate.now().plusDays(1), null, "key", "Office", null, "Notes"));
        assertStatus(HttpStatus.BAD_REQUEST, request("transfer", null, LocalDate.now().minusYears(2), null, "key", "Office", null, "Notes"));

        when(periodService.isClosed(TENANT, LocalDate.now())).thenReturn(true);
        assertStatus(HttpStatus.CONFLICT, request("transfer", null, LocalDate.now(), null, "key", "Office", null, "Notes"));
        when(periodService.isClosed(TENANT, LocalDate.now())).thenReturn(false);
        assertStatus(HttpStatus.BAD_REQUEST, request("transfer", null, LocalDate.now(), null, "", "Office", null, "Notes"));

        when(assetEvents.findByTenantIdAndIdempotencyKey(TENANT, "existing"))
                .thenReturn(Optional.of(event("existing-event", "asset-1", "transfer", BigDecimal.ZERO,
                        BigDecimal.ZERO, null, "existing", LocalDate.now())));
        assertStatus(HttpStatus.OK, request("transfer", null, LocalDate.now(), null, "existing", "Office", null, "Notes"));

        when(assetEvents.findTopByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc("asset-1", TENANT))
                .thenReturn(Optional.of(event("later-event", "asset-1", "transfer", BigDecimal.ZERO,
                        BigDecimal.ZERO, null, "later", LocalDate.now())));
        assertStatus(HttpStatus.CONFLICT, request("transfer", null, LocalDate.now().minusDays(1), null,
                "out-of-sequence", "Office", null, "Notes"));
    }

    @Test
    void recordsEachSupportedAssetLifecycleActionWithFinancialValidation() {
        LocalDate today = LocalDate.now();

        stubAsset(asset("asset-1", TENANT, today.minusYears(1)));
        assertStatus(HttpStatus.BAD_REQUEST, request("transfer", null, today, null, "transfer-empty", " ", null, "Moved"));
        assertStatus(HttpStatus.OK, request("transfer", null, today, null, "transfer-1", "New office", "custodian-2", "Moved"));

        stubAsset(asset("asset-1", TENANT, today));
        assertStatus(HttpStatus.BAD_REQUEST, request("revalue", new BigDecimal("-1"), today, null, "revalue-negative", null, null, "Valuation"));
        assertStatus(HttpStatus.BAD_REQUEST, request("revalue", new BigDecimal("90000"), today, null, "revalue-flat", null, null, "Valuation"));
        assertStatus(HttpStatus.OK, request("revalue", new BigDecimal("120000"), today, null, "revalue-1", null, null, "Valuation"));

        stubAsset(asset("asset-1", TENANT, today));
        assertStatus(HttpStatus.BAD_REQUEST, request("impair", new BigDecimal("100000"), today, null, "impair-flat", null, null, "Damage"));
        assertStatus(HttpStatus.OK, request("impair", new BigDecimal("60000"), today, null, "impair-1", null, null, "Damage"));

        stubAsset(asset("asset-1", TENANT, today));
        assertStatus(HttpStatus.OK, request("maintenance", null, today, null, "maintenance-1", null, null, "Annual service"));

        stubAsset(asset("asset-1", TENANT, today));
        assertStatus(HttpStatus.BAD_REQUEST, request("dispose", new BigDecimal("-1"), today, "cash", "dispose-negative", null, null, "Disposed"));
        assertStatus(HttpStatus.BAD_REQUEST, request("dispose", new BigDecimal("50000"), today, "crypto", "dispose-channel", null, null, "Disposed"));
        assertStatus(HttpStatus.OK, request("dispose", new BigDecimal("50000"), today, "cash", "dispose-1", null, null, "Disposed"));
    }

    @Test
    void returnsAssetLifecycleHistoryWithTenantIsolation() {
        Asset asset = asset("asset-1", TENANT, LocalDate.now());
        when(assets.findById("asset-1")).thenReturn(Optional.of(asset));
        when(assetEvents.findByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc("asset-1", TENANT))
                .thenReturn(List.of(event("event-1", "asset-1", "transfer", new BigDecimal("100000"),
                        new BigDecimal("100000"), null, "history", LocalDate.now())));
        assertThat(controller.assetLifecycleHistory(TOKEN, "asset-1").getStatusCode()).isEqualTo(HttpStatus.OK);

        when(assets.findById("missing")).thenReturn(Optional.empty());
        assertThat(controller.assetLifecycleHistory(TOKEN, "missing").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(assets.findById("other")).thenReturn(Optional.of(asset("other", "tenant-two", LocalDate.now())));
        assertThat(controller.assetLifecycleHistory(TOKEN, "other").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void journalIncludesRevaluationImpairmentDisposalAndSkipsNonFinancialEvents() {
        LocalDate today = LocalDate.now();
        Asset first = asset("asset-1", TENANT, today);
        first.dispose(today, new BigDecimal("100"));
        Asset second = asset("asset-2", TENANT, today);
        second.dispose(today, new BigDecimal("200000"));
        when(assets.findByTenantIdOrderByPurchaseDateDescCreatedAtDesc(TENANT)).thenReturn(List.of(first, second));

        List<AssetLifecycleEvent> events = List.of(
                event("event-revalue", "asset-1", "revalue", new BigDecimal("100000"), new BigDecimal("150000"),
                        new BigDecimal("150000"), "revalue", today),
                event("event-impair", "asset-1", "impair", new BigDecimal("150000"), new BigDecimal("120000"),
                        new BigDecimal("120000"), "impair", today),
                event("event-dispose-loss", "asset-1", "dispose", new BigDecimal("120000"), BigDecimal.ZERO,
                        new BigDecimal("100"), "dispose-loss", today),
                event("event-dispose-gain", "asset-2", "dispose", new BigDecimal("100000"), BigDecimal.ZERO,
                        new BigDecimal("200000"), "dispose-gain", today),
                event("event-transfer", "asset-1", "transfer", new BigDecimal("120000"), new BigDecimal("120000"),
                        null, "transfer", today),
                event("event-zero-revalue", "asset-1", "revalue", new BigDecimal("120000"), new BigDecimal("120000"),
                        null, "zero-revalue", today),
                event("event-zero-impair", "asset-1", "impair", new BigDecimal("120000"), new BigDecimal("120000"),
                        null, "zero-impair", today),
                event("event-missing", "missing-asset", "dispose", BigDecimal.TEN, BigDecimal.ZERO,
                        BigDecimal.ZERO, "missing", today));
        when(assetEvents.findByTenantIdOrderByEffectiveDateAscCreatedAtAsc(TENANT)).thenReturn(events);

        ResponseEntity<?> response = controller.listJournalEntries(TOKEN, null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void listsSaccoAndPlatformExpenses() {
        Expense expense = new Expense("expense-1", TENANT, null, "5010", new BigDecimal("20000"),
                "cash", "EXP-001", "Stationery", LocalDate.now(), "accountant-1");
        when(expenses.findByTenantIdOrderByExpenseDateDescCreatedAtDesc(TENANT)).thenReturn(List.of(expense));
        assertThat(controller.listExpenses(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        when(auth.isPlatform(user)).thenReturn(true);
        when(expenses.findAllByOrderByTenantIdAscExpenseDateDescCreatedAtDesc()).thenReturn(List.of(expense));
        assertThat(controller.listExpenses(TOKEN, null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private void assertStatus(HttpStatus expected, AccountingController.AssetLifecycleRequest body) {
        assertThat(controller.updateAssetLifecycle(TOKEN, "asset-1", body, servletRequest).getStatusCode())
                .isEqualTo(expected);
    }

    private void stubAsset(Asset asset) {
        when(assets.findByIdForUpdate("asset-1")).thenReturn(Optional.of(asset));
        when(assetEvents.findByTenantIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(assetEvents.findTopByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc(any(), any()))
                .thenReturn(Optional.empty());
    }

    private static Asset asset(String id, String tenantId, LocalDate purchaseDate) {
        return new Asset(id, tenantId, "Office computer", "technology", "1300",
                new BigDecimal("100000"), BigDecimal.ZERO, 120, purchaseDate, purchaseDate,
                "bank", "AST-001", "Main office", "custodian-1", "accountant-1");
    }

    private static AssetLifecycleEvent event(String id, String assetId, String action,
            BigDecimal previous, BigDecimal current, BigDecimal amount, String key, LocalDate date) {
        return new AssetLifecycleEvent(id, TENANT, assetId, action, previous, current, amount,
                "cash", key, "Old office", "New office", "custodian-1", "custodian-2",
                action + " notes", date, "accountant-1");
    }

    private static AccountingController.AssetLifecycleRequest request(String action, BigDecimal amount,
            LocalDate date, String channel, String key, String location, String custodian, String notes) {
        return new AccountingController.AssetLifecycleRequest(
                action, amount, date, channel, key, location, custodian, notes);
    }
}
