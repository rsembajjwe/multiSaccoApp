package com.methaltech.sacco.accounting;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.config.IdempotencyGuard;
import com.methaltech.sacco.finance.FinancialTransaction;
import com.methaltech.sacco.finance.FinancialProductSourceService;
import com.methaltech.sacco.finance.PrepaidSharePostingJob;
import com.methaltech.sacco.finance.SharePurchaseService;
import com.methaltech.sacco.finance.FinancialProductSetupService;
import com.methaltech.sacco.finance.FinancialTransactionRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.loan.Loan;
import com.methaltech.sacco.loan.LoanRepayment;
import com.methaltech.sacco.loan.LoanRepaymentRepository;
import com.methaltech.sacco.loan.LoanRepaymentRules;
import com.methaltech.sacco.loan.LoanRepository;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberAuthService;
import com.methaltech.sacco.member.MemberFundBalanceService;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.member.MemberPasswordResetRequest;
import com.methaltech.sacco.member.MemberPasswordResetRequestRepository;
import com.methaltech.sacco.member.MemberSubscription;
import com.methaltech.sacco.member.MemberSubscriptionRepository;
import com.methaltech.sacco.member.MemberSubscriptionService;
import com.methaltech.sacco.money.Money;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.notification.SmsWalletService;
import com.methaltech.sacco.notification.MemberSmsWalletService;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionAccessService;
import com.methaltech.sacco.subscription.SubscriptionPayment;
import com.methaltech.sacco.subscription.SubscriptionPaymentRepository;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.subscription.SubscriptionService;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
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
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/integrations/mobile-money")
@RequiredArgsConstructor
class MobileMoneyController {

    private static final String SYSTEM_USER_ID = "user_platform_admin";

    @org.springframework.beans.factory.annotation.Value("${sacco.integrations.mobile-money.payments-enabled:false}")
    private boolean mobileMoneyPaymentsEnabled;

    private final MobileMoneyCallbackRepository callbackRepository;
    private final MemberRepository memberRepository;
    private final FinancialTransactionRepository transactionRepository;
    private final LoanRepository loanRepository;
    private final LoanRepaymentRepository repaymentRepository;
    private final StatementLineRepository statementLineRepository;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final AuthService authService;
    private final MemberAuthService memberAuthService;
    private final TenantService tenantService;
    private final MobileMoneyPaymentRequestRepository paymentRequestRepository;
    private final ObjectMapper objectMapper;
    private final MobileMoneyProviderRouter mobileMoneyRouter;
    private final IdempotencyGuard idempotencyGuard;
    private final com.methaltech.sacco.tenant.SaccoPaymentAccountRepository paymentAccountRepository;
    private final MemberSubscriptionRepository memberSubscriptionRepository;
    private final MemberSubscriptionService memberSubscriptionService;
    private final com.methaltech.sacco.member.SaccoMemberDuesService saccoMemberDues;
    private final MemberPasswordResetRequestRepository passwordResetRepository;
    private final SubscriptionAccessService subscriptionAccessService;
    private final com.methaltech.sacco.member.MemberFundBalanceService memberFundBalanceService;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPaymentRepository subscriptionPaymentRepository;
    private final SubscriptionService subscriptionService;
    private final SmsWalletService smsWalletService;
    private final MemberSmsWalletService memberSmsWalletService;

    private final FinancialProductSourceService financialProductSourceService;
    private final SharePurchaseService sharePurchases;
    private final PrepaidSharePostingJob prepaidSharePosting;
    private final FinancialProductSetupService financialProductSetupService;
    private final RelworxMobileMoneyProvider relworx;
    private final RelworxSaccoSettingsController relworxSettings;
    private final com.methaltech.sacco.tenant.TenantRepository tenants;
    private final com.methaltech.sacco.config.ProviderCredentialService providerCredentials;
    private final com.methaltech.sacco.branch.BranchRepository branches;

    @GetMapping("/staff-collections/options")
    ResponseEntity<?> staffCollectionOptions(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isTreasurer(session.user()) || !authService.hasPermission(session.user(), "transactions:create")) {
            return authService.treasurerRequired();
        }
        String tenantId = session.user().getTenantId();
        boolean available = relworx.enabled(tenantId) && financialProductSetupService.isConfirmed(tenantId)
                && tenantService.findById(tenantId).map(TenantResponse::mobileMoneyCollectionAvailable).orElse(false);
        return ResponseEntity.ok(ApiResponse.of(collectionOptions(tenantId,
                available ? List.of("mtn", "airtel") : List.of(), true)));
    }

    @PostMapping("/staff-collections")
    @Transactional
    ResponseEntity<?> requestStaffCollection(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody StaffCollectionRequest body,
            jakarta.servlet.http.HttpServletRequest request) {
        var session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        var user = session.user();
        if (!authService.isTreasurer(user) || !authService.hasPermission(user, "transactions:create")) {
            return authService.treasurerRequired();
        }
        String tenantId = user.getTenantId();
        tenants.lockById(tenantId);
        var member = memberRepository.findById(body.memberId()).filter(row -> tenantId.equals(row.getTenantId())).orElse(null);
        var managedBranches = branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, user.getId());
        if (member == null || (!authService.hasPermission(user, "tenants:manage") && !managedBranches.isEmpty()
                && managedBranches.stream().noneMatch(branch -> branch.getId().equals(member.getBranchId())))) {
            return ResponseEntity.status(404).body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "The member was not found."));
        }
        if (!"active".equals(member.getStatus())) return ResponseEntity.status(409).body(ApiErrorResponse.of(
                409, "MEMBER_NOT_ACTIVE", "Only active members can receive mobile-money payment prompts."));
        String purpose = body.purpose();
        boolean repayment = "loan_repayment".equals(purpose);
        if (!repayment && financialProductSourceService.contributionOptions(tenantId).stream()
                .noneMatch(option -> option.purpose().equals(purpose))) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_PAYMENT_PURPOSE", "Choose an available contribution product."));
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.signum() <= 0) return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                400, "INVALID_PAYMENT_AMOUNT", "Enter an amount greater than zero."));
        String loanId = repayment ? body.loanId() : null;
        if (repayment) {
            if (!authService.hasPermission(user, "loans:view")) return authService.permissionRequired("loans:view");
            var validation = validateLoanRepaymentRequest(loanId, member, amount);
            if (validation != null) return validation;
        }
        var access = memberDepositAccessCheck(member);
        if (access != null) return access;
        if (!financialProductSetupService.isConfirmed(tenantId)) return financialSetupRequired();
        var tenant = tenantService.findById(tenantId).orElse(null);
        var provider = collectionProvider(tenantId, body.network());
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable() || provider == null) {
            return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "COLLECTION_METHOD_NOT_ALLOWED",
                    "Verified mobile-money collections are unavailable for this SACCO."));
        }
        String phone = com.methaltech.sacco.security.PhoneNumberNormalizer.normalizeUgandan(body.phone());
        if (!com.methaltech.sacco.security.PhoneNumberNormalizer.isUgandanMobile(phone)) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_PAYER_PHONE", "Enter a valid Ugandan mobile number."));
        }
        var existing = paymentRequestRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, body.reference()).orElse(null);
        if (existing != null) {
            if (member.getId().equals(existing.getMemberId()) && purpose.equals(existing.getPurpose())
                    && amount.compareTo(existing.getAmount()) == 0 && phone.equals(existing.getPayerPhone())
                    && java.util.Objects.equals(loanId, existing.getLoanId())) {
                return ResponseEntity.accepted().body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(existing)));
            }
            return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "PAYMENT_REFERENCE_EXISTS", "This request reference is already in use."));
        }
        var shareTerms = sharePurchases.depositTerms(tenantId, purpose, amount);
        try {
            var result = provider.requestPayment(new MobileMoneyPaymentRequest(tenantId, member.getId(),
                    member.getMembershipNo(), loanId, purpose, amount, tenant.currencyCode() == null ? "UGX" : tenant.currencyCode(),
                    phone, body.reference(), body.network(), Map.of()));
            var payment = MobileMoneyPaymentRequestEntity.from(result, loanId, phone, "{}");
            if (shareTerms != null) payment.recordShareDeposit(shareTerms.unitPrice(), shareTerms.units());
            var saved = paymentRequestRepository.save(payment);
            auditService.record(tenantId, user, "Initiated member mobile-money collection " + saved.getExternalReference(),
                    "mobile_money_payment_request", saved.getId(), request.getRemoteAddr());
            return ResponseEntity.accepted().body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
        } catch (MobileMoneyProviderException error) {
            return ResponseEntity.status(502).body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", error.getMessage()));
        }
    }

    record StaffCollectionRequest(@NotBlank String memberId, @NotBlank String purpose, String loanId,
            @NotNull @jakarta.validation.constraints.Digits(integer = 16, fraction = 2) BigDecimal amount,
            @NotBlank String network, @NotBlank String phone,
            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]{8,36}") @NotBlank String reference) {}

    @GetMapping("/payment-options")
    ResponseEntity<?> paymentOptions(@RequestHeader(name = "Authorization", required = false) String authorization) {
        MemberAuthService.CurrentMemberSession session = memberAuthService.currentSession(authorization);
        if (session == null) return memberAuthService.authRequired();
        Member member = session.member();
        String tenantId = member.getTenantId();
        List<String> networks = List.of();
        if (relworx.enabled(tenantId) && "active".equals(member.getStatus())
                && tenantService.findById(tenantId).map(TenantResponse::mobileMoneyCollectionAvailable).orElse(false)
                && memberSubscriptionService.accessFor(member).allowed()
                && subscriptionAccessService.memberDepositAccess(member).allowed()) {
            networks = List.of("mtn", "airtel");
        }
        return ResponseEntity.ok(ApiResponse.of(collectionOptions(tenantId, networks, !networks.isEmpty())));
    }

    private Map<String, Object> collectionOptions(String tenantId, List<String> networks, boolean showFunds) {
        var options = new java.util.HashMap<String, Object>();
        options.put("networks", networks);
        options.put("funds", showFunds ? financialProductSourceService.contributionOptions(tenantId) : List.of());
        BigDecimal price = showFunds ? sharePurchases.price(tenantId) : null;
        if (price != null) options.put("shareUnitPrice", price);
        return options;
    }

    private MobileMoneyProvider collectionProvider(String tenantId, String network) {
        return List.of("mtn", "airtel").contains(network) && relworx.enabled(tenantId) ? relworx : null;
    }

    @PostMapping("/sacco-dues/{duesId}/payment-requests")
    @Transactional
    ResponseEntity<?> requestSaccoDuesPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String duesId, @Valid @RequestBody SaccoDuesPaymentRequest body) {
        var session = memberAuthService.currentSession(authorization);
        if (session == null) return memberAuthService.authRequired();
        var member = session.member();
        var tenantId = member.getTenantId();
        tenants.lockById(tenantId);
        var dues = saccoMemberDues.pendingMobileDues(member, duesId);
        if (dues == null) return ResponseEntity.status(404).body(ApiErrorResponse.of(
                404, "DUES_NOT_FOUND", "No pending mobile-money dues were found."));
        var tenant = tenantService.findById(tenantId).orElse(null);
        var provider = collectionProvider(tenantId, body.network());
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable() || provider == null) {
            return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "COLLECTION_METHOD_NOT_ALLOWED",
                    "Online dues collection is unavailable. Contact your SACCO office."));
        }
        String phone = com.methaltech.sacco.security.PhoneNumberNormalizer.normalizeUgandan(body.phone());
        if (!com.methaltech.sacco.security.PhoneNumberNormalizer.isUgandanMobile(phone)) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_PAYER_PHONE", "Enter a valid mobile number."));
        }
        if (!"UGX".equals(tenant.currencyCode()) || dues.amount().compareTo(BigDecimal.valueOf(500)) < 0
                || dues.amount().compareTo(BigDecimal.valueOf(5_000_000)) > 0) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_DUES_COLLECTION_AMOUNT",
                    "Mobile-money dues must be between UGX 500 and UGX 5,000,000."));
        }
        String prefix = phone.substring(4, 6);
        if (("mtn".equals(body.network()) && java.util.Set.of("70", "74", "75").contains(prefix))
                || ("airtel".equals(body.network()) && java.util.Set.of("76", "77", "78").contains(prefix))) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_PAYER_NETWORK",
                    "The payer’s phone number does not match the selected network."));
        }
        String previous = saccoMemberDues.mobileReference(duesId);
        if (previous != null) {
            var request = paymentRequestRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, previous).orElse(null);
            if (request == null) return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "DUES_REQUEST_UNCONFIRMED",
                    "The payment request could not be confirmed. Contact your SACCO before retrying."));
            if (!"failed".equals(request.getStatus())) {
                return ResponseEntity.accepted().body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(request)));
            }
        }
        String reference = "SD-" + UUID.randomUUID().toString().replace("-", "");
        saccoMemberDues.setMobileReference(duesId, reference);
        try {
            var result = provider.requestPayment(new MobileMoneyPaymentRequest(tenantId, member.getId(),
                    member.getMembershipNo(), "", "sacco_member_dues", dues.amount(), tenant.currencyCode(),
                    phone, reference, body.network(), Map.of()));
            var saved = paymentRequestRepository.save(MobileMoneyPaymentRequestEntity.from(result, null, phone, "{}"));
            return ResponseEntity.accepted().body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
        } catch (MobileMoneyProviderException error) {
            return ResponseEntity.status(502).body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", error.getMessage()));
        }
    }

    record SaccoDuesPaymentRequest(@NotBlank String network, @NotBlank String phone) {}

    @PostMapping("/payment-requests")
    @Transactional
    ResponseEntity<?> requestPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody MemberPaymentRequest body) {
        MemberAuthService.CurrentMemberSession currentSession = memberAuthService.currentSession(authorization);
        if (currentSession == null) return memberAuthService.authRequired();
        ResponseEntity<?> providerValidation = validatePaymentProvider(body.provider());
        if (providerValidation != null) return providerValidation;

        Member member = currentSession.member();
        if (!"active".equals(member.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_NOT_ACTIVE", "Only active members can initiate mobile-money payments."));
        }
        String purpose = body.purpose().trim();
        boolean customContribution = financialProductSourceService.contributionOptions(member.getTenantId()).stream()
                .anyMatch(option -> option.purpose().equals(purpose));
        boolean saccoCollection = customContribution || requiresMemberDepositAccess(purpose);
        if (saccoCollection && !financialProductSetupService.isConfirmed(member.getTenantId())) {
            return financialSetupRequired();
        }
        if (!saccoCollection && !mobileMoneyPaymentsEnabled) {
            return mobileMoneyPaymentsDisabled();
        }
        if (!customContribution && !MobileMoneyPaymentRules.contributionPurpose(purpose)
                && !"loan_repayment".equals(purpose)
                && !"membership_dues".equals(purpose)
                && !"platform_fee".equals(purpose)
                && !"personal_app_fee".equals(purpose)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_PURPOSE", "Unsupported mobile-money payment purpose."));
        }
        if ("membership_dues".equals(purpose)
                && memberSubscriptionRepository.findFirstByMemberIdOrderByCreatedAtDesc(member.getId()).isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_MEMBERSHIP", "You do not have a member subscription to pay. Contact your SACCO office."));
        }
        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_AMOUNT", "Payment amount must be greater than zero."));
        }
        String phone = body.payerPhone() == null || body.payerPhone().isBlank() ? member.getPhone() : body.payerPhone().trim();
        if (phone == null || phone.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAYER_PHONE_REQUIRED", "A mobile-money phone number is required."));
        }
        if ("loan_repayment".equals(purpose)) {
            ResponseEntity<?> loanValidation = validateLoanRepaymentRequest(body.loanId(), member, amount);
            if (loanValidation != null) return loanValidation;
        }
        if (!"membership_dues".equals(purpose)
                && !"personal_app_fee".equals(purpose)
                && !"platform_fee".equals(purpose)) {
            MemberSubscriptionService.MemberAppAccess memberAppAccess = memberSubscriptionService.accessFor(member);
            if (!memberAppAccess.allowed()) {
                return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED)
                        .body(ApiErrorResponse.of(402, memberAppAccess.code(), memberAppAccess.message()));
            }
        }
        if (saccoCollection) {
            ResponseEntity<?> accessCheck = memberDepositAccessCheck(member);
            if (accessCheck != null) return accessCheck;
        }
        TenantResponse tenant = tenantService.findById(member.getTenantId()).orElse(null);
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "COLLECTION_METHOD_NOT_ALLOWED",
                            "Online payment collection is not yet enabled for this SACCO. Please contact your SACCO office."));
        }
        String currencyCode = tenant.currencyCode() == null || tenant.currencyCode().isBlank()
                ? "UGX"
                : tenant.currencyCode();
        if (saccoCollection) {
            tenants.lockById(member.getTenantId());
        }
        String externalReference = body.externalReference() == null || body.externalReference().isBlank()
                ? UUID.randomUUID().toString()
                : body.externalReference().trim();
        if (paymentRequestRepository.existsByTenantIdAndExternalReferenceIgnoreCase(member.getTenantId(), externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAYMENT_REFERENCE_EXISTS", "A mobile-money payment request with that reference already exists."));
        }

        MobileMoneyProvider paymentProvider = saccoCollection
                ? collectionProvider(member.getTenantId(), body.provider())
                : mobileMoneyRouter.resolve(body.provider());
        if (paymentProvider == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiErrorResponse.of(503, "PAYMENT_NETWORK_UNAVAILABLE",
                            "This network is not configured for collections for your SACCO."));
        }
        var shareTerms = sharePurchases.depositTerms(member.getTenantId(), purpose, amount);
        MobileMoneyPaymentResult result;
        try {
            result = paymentProvider.requestPayment(new MobileMoneyPaymentRequest(
                    member.getTenantId(),
                    member.getId(),
                    member.getMembershipNo(),
                    body.loanId(),
                    purpose,
                    amount,
                    currencyCode,
                    phone,
                    externalReference,
                    body.provider(),
                    body.providerPayload()));
        } catch (MobileMoneyProviderException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()));
        }
        MobileMoneyPaymentRequestEntity payment = MobileMoneyPaymentRequestEntity.from(
                result,
                body.loanId(),
                phone,
                payload(body.providerPayload()));
        if (shareTerms != null) payment.recordShareDeposit(shareTerms.unitPrice(), shareTerms.units());
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(payment);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    @PostMapping("/payment-requests/staff")
    ResponseEntity<?> requestStaffMemberPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody StaffMemberPaymentRequest body,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!mobileMoneyPaymentsEnabled) return mobileMoneyPaymentsDisabled();
        String purpose = body.purpose().trim();
        if (!"membership_dues".equals(purpose) && !"savings_deposit".equals(purpose)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_PURPOSE", "Staff-initiated member prompts support membership dues and savings deposits."));
        }
        String requiredPermission = "savings_deposit".equals(purpose) ? "transactions:create" : "member-subscription:prompt";
        if (!authService.hasPermission(currentSession.user(), requiredPermission)
                && (!"membership_dues".equals(purpose)
                || !authService.hasPermission(currentSession.user(), "member-subscription:manage"))) {
            return authService.permissionRequired(requiredPermission);
        }
        ResponseEntity<?> providerValidation = validatePaymentProvider(body.provider());
        if (providerValidation != null) return providerValidation;
        Member member = memberRepository.findById(body.memberId().trim()).orElse(null);
        if (member == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "MEMBER_NOT_FOUND", "Member was not found."));
        }
        String tenantId = tenantScope(currentSession, member.getTenantId());
        if (tenantId == null || !tenantId.equals(member.getTenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot initiate payment for another SACCO's member."));
        }
        if (!"active".equals(member.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_NOT_ACTIVE", "Only active members can receive mobile-money payment prompts."));
        }
        BigDecimal amount = staffPromptAmount(body, member, purpose);
        if (amount == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_MEMBERSHIP", "This member has no matching subscription record."));
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_AMOUNT", "Payment amount must be greater than zero."));
        }
        if ("savings_deposit".equals(purpose)) {
            if (!financialProductSetupService.isConfirmed(tenantId)) return financialSetupRequired();
            ResponseEntity<?> accessCheck = memberDepositAccessCheck(member);
            if (accessCheck != null) return accessCheck;
        }
        String phone = body.payerPhone() == null || body.payerPhone().isBlank() ? member.getPhone() : body.payerPhone().trim();
        if (phone == null || phone.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAYER_PHONE_REQUIRED", "A mobile-money phone number is required."));
        }
        TenantResponse tenant = tenantService.findById(member.getTenantId()).orElse(null);
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "COLLECTION_METHOD_NOT_ALLOWED",
                            "Online payment collection is not enabled for this SACCO."));
        }
        String currencyCode = tenant.currencyCode() == null || tenant.currencyCode().isBlank() ? "UGX" : tenant.currencyCode();
        String externalReference = body.externalReference() == null || body.externalReference().isBlank()
                ? ("savings_deposit".equals(purpose) ? "SAV-" : "DUES-") + member.getMembershipNo() + "-" + UUID.randomUUID()
                : body.externalReference().trim();
        if (paymentRequestRepository.existsByTenantIdAndExternalReferenceIgnoreCase(member.getTenantId(), externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAYMENT_REFERENCE_EXISTS", "A mobile-money payment request with that reference already exists."));
        }

        MobileMoneyPaymentResult result;
        try {
            result = mobileMoneyRouter.resolve(body.provider()).requestPayment(new MobileMoneyPaymentRequest(
                    member.getTenantId(),
                    member.getId(),
                    member.getMembershipNo(),
                    "",
                    purpose,
                    amount,
                    currencyCode,
                    phone,
                    externalReference,
                    body.provider(),
                    body.providerPayload()));
        } catch (MobileMoneyProviderException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()));
        }
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(MobileMoneyPaymentRequestEntity.from(
                result,
                null,
                phone,
                payload(body.providerPayload())));
        auditService.record(
                member.getTenantId(),
                currentSession.user(),
                "Initiated member subscription mobile-money prompt " + saved.getExternalReference() + " for " + member.getMembershipNo(),
                "mobile_money_payment_request",
                saved.getId(),
                servletRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    private BigDecimal staffPromptAmount(StaffMemberPaymentRequest body, Member member, String purpose) {
        if ("savings_deposit".equals(purpose)) {
            return Money.normalize(body.amount());
        }
        MemberSubscription subscription = body.subscriptionId() == null || body.subscriptionId().isBlank()
                ? memberSubscriptionService.ensureMandatorySubscription(member)
                : memberSubscriptionRepository.findById(body.subscriptionId().trim()).orElse(null);
        if (subscription == null || !subscription.getTenantId().equals(member.getTenantId()) || !subscription.getMemberId().equals(member.getId())) {
            return null;
        }
        BigDecimal balanceDue = subscription.getAmount().subtract(subscription.getPaid() == null ? BigDecimal.ZERO : subscription.getPaid());
        if (!"expired".equals(subscription.getStatus()) && balanceDue.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        return Money.normalize(balanceDue.compareTo(BigDecimal.ZERO) > 0 ? balanceDue : subscription.getAmount());
    }

    private ResponseEntity<?> validatePaymentProvider(String provider) {
        if (provider == null || provider.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MOBILE_MONEY_PROVIDER_REQUIRED",
                            "Choose the mobile-money network for this prompt."));
        }
        if (!mobileMoneyRouter.recognizesNetwork(provider)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MOBILE_MONEY_PROVIDER_INVALID",
                            "Choose a supported mobile-money network."));
        }
        return null;
    }

    ResponseEntity<?> requestSaccoSubscriptionPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody StaffSaccoSubscriptionPaymentRequest body,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        ResponseEntity<?> providerValidation = validatePaymentProvider(body.provider());
        if (providerValidation != null) return providerValidation;
        String tenantId = authService.isPlatform(currentSession.user()) && body.tenantId() != null && !body.tenantId().isBlank()
                ? body.tenantId().trim()
                : currentSession.user().getTenantId();
        Subscription subscription = subscriptionRepository.findFirstByTenantIdOrderByCreatedAtDesc(tenantId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_SACCO_SUBSCRIPTION", "This SACCO has no platform subscription to pay."));
        }
        subscriptionService.refreshBilling(subscription);
        BigDecimal amount = body.amount() == null
                ? subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO)
                : Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_AMOUNT", "Payment amount must be greater than zero."));
        }
        BigDecimal due = subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO);
        if (subscriptionService.requiresFullPayment(subscription) && amount.compareTo(due) != 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FULL_PAYMENT_REQUIRED",
                            "Fixed annual packages must be paid in one full payment of the outstanding balance."));
        }
        String phone = body.payerPhone() == null ? "" : body.payerPhone().trim();
        if (phone.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAYER_PHONE_REQUIRED", "A mobile-money phone number is required."));
        }
        TenantResponse tenant = tenantService.findById(tenantId).orElse(null);
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "COLLECTION_METHOD_NOT_ALLOWED",
                            "Online payment collection is not enabled for this SACCO."));
        }
        String currencyCode = tenant.currencyCode() == null || tenant.currencyCode().isBlank() ? "UGX" : tenant.currencyCode();
        String externalReference = body.externalReference() == null || body.externalReference().isBlank()
                ? "SUB-" + tenant.abbreviation() + "-" + UUID.randomUUID()
                : body.externalReference().trim();
        if (paymentRequestRepository.existsByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAYMENT_REFERENCE_EXISTS", "A mobile-money payment request with that reference already exists."));
        }

        MobileMoneyPaymentResult result;
        try {
            result = mobileMoneyRouter.resolve(body.provider()).requestPayment(new MobileMoneyPaymentRequest(
                    tenantId,
                    "",
                    tenant.abbreviation(),
                    "",
                    "platform_fee",
                    amount,
                    currencyCode,
                    phone,
                    externalReference,
                    body.provider(),
                    body.providerPayload()));
        } catch (MobileMoneyProviderException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()));
        }
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(MobileMoneyPaymentRequestEntity.from(
                result,
                null,
                phone,
                payload(body.providerPayload())));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Initiated SACCO subscription mobile-money prompt " + saved.getExternalReference(),
                "mobile_money_payment_request",
                saved.getId(),
                servletRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    @PostMapping("/sms-payment-requests/staff")
    ResponseEntity<?> requestSmsTopUpPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody StaffSmsTopUpPaymentRequest body,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:manage")) {
            return authService.permissionRequired("notifications:manage");
        }
        ResponseEntity<?> providerValidation = validatePaymentProvider(body.provider());
        if (providerValidation != null) return providerValidation;
        String tenantId = authService.isPlatform(currentSession.user()) && body.tenantId() != null && !body.tenantId().isBlank()
                ? body.tenantId().trim()
                : currentSession.user().getTenantId();
        int smsCount = body.smsCount() == null ? 0 : body.smsCount();
        if (smsCount <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "SMS_COUNT_REQUIRED", "Enter the number of SMS credits to buy."));
        }
        BigDecimal amount = smsWalletService.amountFor(smsCount);
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SMS_RATE_NOT_CONFIGURED", "Platform admin must set a positive SMS rate first."));
        }
        String phone = body.payerPhone() == null ? "" : body.payerPhone().trim();
        if (phone.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PAYER_PHONE_REQUIRED", "A mobile-money phone number is required."));
        }
        TenantResponse tenant = tenantService.findById(tenantId).orElse(null);
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "COLLECTION_METHOD_NOT_ALLOWED",
                            "Online payment collection is not enabled for this SACCO."));
        }
        String currencyCode = tenant.currencyCode() == null || tenant.currencyCode().isBlank() ? "UGX" : tenant.currencyCode();
        String externalReference = body.externalReference() == null || body.externalReference().isBlank()
                ? "SMS-" + tenant.abbreviation() + "-" + UUID.randomUUID()
                : body.externalReference().trim();
        if (paymentRequestRepository.existsByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAYMENT_REFERENCE_EXISTS", "A mobile-money payment request with that reference already exists."));
        }

        Map<String, Object> payload = smsTopUpPayload(body.providerPayload(), smsCount);
        MobileMoneyPaymentResult result;
        try {
            result = mobileMoneyRouter.resolve(body.provider()).requestPayment(new MobileMoneyPaymentRequest(
                    tenantId,
                    "",
                    tenant.abbreviation(),
                    "",
                    "sms_topup",
                    amount,
                    currencyCode,
                    phone,
                    externalReference,
                    body.provider(),
                    payload));
        } catch (MobileMoneyProviderException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()));
        }
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(MobileMoneyPaymentRequestEntity.from(
                result,
                "",
                phone,
                payload(payload)));
        auditService.record(
                tenantId,
                currentSession.user(),
                "Initiated SMS top-up mobile-money prompt " + saved.getExternalReference() + " for " + smsCount + " SMS",
                "mobile_money_payment_request",
                saved.getId(),
                servletRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    @PostMapping("/sms-payment-requests/member")
    ResponseEntity<?> requestMemberSmsTopUpPayment(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody MemberSmsTopUpPaymentRequest body,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        MemberAuthService.CurrentMemberSession currentSession = memberAuthService.currentSession(authorization);
        if (currentSession == null) return memberAuthService.authRequired();
        ResponseEntity<?> providerValidation = validatePaymentProvider(body.provider());
        if (providerValidation != null) return providerValidation;
        Member member = currentSession.member();
        int smsCount = body.smsCount() == null ? 0 : body.smsCount();
        if (smsCount <= 0) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "SMS_COUNT_REQUIRED", "Enter the number of SMS credits to buy."));
        }
        BigDecimal amount = memberSmsWalletService.amountFor(smsCount);
        if (amount.signum() <= 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "SMS_RATE_NOT_CONFIGURED", "Platform admin must set a positive SMS rate first."));
        }
        String phone = body.payerPhone() == null || body.payerPhone().isBlank() ? member.getPhone() : body.payerPhone().trim();
        if (phone == null || phone.isBlank()) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "PAYER_PHONE_REQUIRED", "A mobile-money phone number is required."));
        }
        TenantResponse tenant = tenantService.findById(member.getTenantId()).orElse(null);
        if (tenant == null || !tenant.mobileMoneyCollectionAvailable()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(403, "COLLECTION_METHOD_NOT_ALLOWED", "Online payment collection is not enabled for this SACCO."));
        }
        String reference = "MEMBER-SMS-" + UUID.randomUUID();
        Map<String, Object> providerPayload = smsTopUpPayload(body.providerPayload(), smsCount);
        MobileMoneyPaymentResult result;
        try {
            result = mobileMoneyRouter.resolve(body.provider()).requestPayment(new MobileMoneyPaymentRequest(
                    member.getTenantId(), member.getId(), member.getMembershipNo(), "", "member_sms_topup",
                    amount, tenant.currencyCode(), phone, reference, body.provider(), providerPayload));
        } catch (MobileMoneyProviderException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ApiErrorResponse.of(502, "PAYMENT_PROVIDER_UNAVAILABLE", exception.getMessage()));
        }
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(MobileMoneyPaymentRequestEntity.from(
                result, "", phone, payload(providerPayload)));
        auditService.record(member.getTenantId(), member.getId(), member.getFullName(),
                "Initiated personal SMS top-up for " + smsCount + " credits", "member_sms_wallet", member.getId(), servletRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    @PostMapping("/callback")
    @Transactional
    ResponseEntity<?> receiveCallback(@Valid @RequestBody MobileMoneyCallbackRequest body) {
        return postCallback(body, false);
    }

    @PostMapping("/relworx/webhook")
    @Transactional
    ResponseEntity<?> relworxWebhook(
            @RequestParam String tenantId,
            @RequestHeader(name = "Relworx-Signature", required = false) String signature,
            @RequestBody tools.jackson.databind.JsonNode body) {
        String reference = body.path("customer_reference").asText("");
        String internalReference = body.path("internal_reference").asText("");
        String status = body.path("status").asText("");
        if (!reference.matches("[A-Za-z0-9_-]{8,36}") || !internalReference.matches("[A-Za-z0-9_-]{8,128}")
                || !List.of("success", "failed").contains(status)) {
            return ResponseEntity.badRequest().build();
        }
        if (tenants.lockById(tenantId).isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        Map<String, String> settings = relworx.settings(tenantId);
        if (!RelworxWebhookSignature.valid(signature, settings.get(RelworxMobileMoneyProvider.WEBHOOK_KEY),
                relworxSettings.webhookUrl(tenantId), reference, internalReference, status, java.time.Instant.now())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        MobileMoneyPaymentRequestEntity request = paymentRequestRepository
                .findLockedByTenantIdAndExternalReferenceIgnoreCase(tenantId, reference)
                .filter(candidate -> RelworxMobileMoneyProvider.ID.equals(candidate.getProvider()))
                .filter(candidate -> internalReference.equals(candidate.getProviderReference()))
                .orElse(null);
        if (request == null) {
            if (RelworxMobileMoneyProvider.flag(settings, RelworxMobileMoneyProvider.API_VERIFIED)
                    && !RelworxMobileMoneyProvider.flag(settings, RelworxMobileMoneyProvider.WEBHOOK_VERIFIED)) {
                if (!relworx.webhookMatchesAccount(settings, reference, internalReference)) {
                    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
                }
                providerCredentials.save(tenantId, RelworxMobileMoneyProvider.ID,
                        RelworxMobileMoneyProvider.WEBHOOK_VERIFIED, "true", false, SYSTEM_USER_ID);
            }
            return ResponseEntity.ok().build();
        }
        if (!MobileMoneyPaymentRules.providerStatusRefreshable(request.getStatus())) return ResponseEntity.ok().build();
        try {
            MobileMoneyProviderStatusResult result = relworx.queryPaymentStatus(request);
            if ("pending_provider_callback".equals(result.status())) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            }
            ResponseEntity<?> processed = applyProviderStatus(request, result);
            return processed.getStatusCode().is2xxSuccessful() ? ResponseEntity.ok().build() : processed;
        } catch (MobileMoneyProviderException error) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    private ResponseEntity<?> postCallback(MobileMoneyCallbackRequest body, boolean confirmedRelworx) {
        String tenantId = body.tenantId().trim();
        String externalReference = body.externalReference().trim();
        MobileMoneyCallback duplicate = callbackRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .orElse(null);
        if (duplicate != null) {
            return ResponseEntity.ok(ApiResponse.of(MobileMoneyCallbackResponse.from(duplicate, true)));
        }

        BigDecimal amount = Money.normalize(body.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_CALLBACK_AMOUNT", "Mobile-money amount must be greater than zero."));
        }

        String purpose = body.purpose().trim();
        String provider = mobileMoneyRouter.resolveRecordedProvider(body.provider()).normalizeProvider(body.provider());
        MobileMoneyPaymentRequestEntity matchingRequest = paymentRequestRepository
                .findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .orElse(null);
        if (!confirmedRelworx && (RelworxMobileMoneyProvider.ID.equalsIgnoreCase(provider)
                || (matchingRequest != null && RelworxMobileMoneyProvider.ID.equals(matchingRequest.getProvider())))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if ("sms_topup".equals(purpose) && matchingRequest != null
                && (matchingRequest.getMemberId() == null || matchingRequest.getMemberId().isBlank())) {
            return postSmsTopUp(body, tenantId, externalReference, provider, amount, matchingRequest);
        }
        if ("platform_fee".equals(purpose) && matchingRequest != null
                && (matchingRequest.getMemberId() == null || matchingRequest.getMemberId().isBlank())) {
            return postSaccoPlatformFee(body, tenantId, externalReference, provider, amount, matchingRequest);
        }

        Member member = resolveMember(tenantId, body);
        if (member == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_CALLBACK_MEMBER", "Callback member could not be matched for this tenant."));
        }
        if (!"active".equals(member.getStatus()) && !(confirmedRelworx && "sacco_member_dues".equals(purpose))) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_NOT_ACTIVE", "Only active members can receive mobile-money postings."));
        }

        if (requiresMemberDepositAccess(purpose)) {
            ResponseEntity<?> accessCheck = memberDepositAccessCheck(member);
            if (accessCheck != null) return accessCheck;
        }
        boolean matchingFundContribution = matchingRequest != null
                && purpose.endsWith("_contribution")
                && MemberFundBalanceService.fundCodeForType(purpose) != null
                && purpose.equals(matchingRequest.getPurpose())
                && member.getId().equals(matchingRequest.getMemberId())
                && amount.compareTo(matchingRequest.getAmount()) == 0
                && matchingRequest.getProvider().equals(provider);
        if (matchingFundContribution || MobileMoneyPaymentRules.contributionPurpose(purpose)) {
            return postContribution(body, tenantId, externalReference, provider, member, amount, matchingRequest);
        }
        if ("loan_repayment".equals(purpose)) {
            return postLoanRepayment(body, tenantId, externalReference, provider, member, amount);
        }
        if ("membership_dues".equals(purpose)) {
            return postMembershipDues(body, tenantId, externalReference, provider, member, amount);
        }
        if ("sacco_member_dues".equals(purpose)) {
            if (!confirmedRelworx || matchingRequest == null || !"sacco_member_dues".equals(matchingRequest.getPurpose())
                    || !member.getId().equals(matchingRequest.getMemberId()) || amount.compareTo(matchingRequest.getAmount()) != 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                        409, "DUES_PAYMENT_MISMATCH", "The confirmed payment does not match a SACCO dues request."));
            }
            String duesId = saccoMemberDues.postMobilePayment(member, externalReference, amount);
            if (duesId == null) return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                    409, "DUES_PAYMENT_MISMATCH", "No pending SACCO dues match the confirmed payment."));
            createStatementLine(tenantId, amount, externalReference, "Mobile-money SACCO member dues");
            var callback = callbackRepository.save(new MobileMoneyCallback("callback_" + UUID.randomUUID(),
                    tenantId, member.getId(), purpose, amount, externalReference, provider,
                    payload(body.providerPayload()), "posted", "sacco_member_dues", duesId));
            markMatchingPaymentRequestPosted(tenantId, externalReference, "sacco_member_dues", duesId);
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
        }
        if ("platform_fee".equals(purpose)) {
            return postMemberPlatformFee(body, tenantId, externalReference, provider, member, amount);
        }
        if ("personal_app_fee".equals(purpose)) {
            return postMembershipDues(body, tenantId, externalReference, provider, member, amount);
        }
        if ("password_reset_sms".equals(purpose)) {
            return activatePasswordResetSms(body, tenantId, externalReference, provider, member, amount);
        }
        if ("member_sms_topup".equals(purpose) && matchingRequest != null) {
            return postMemberSmsTopUp(body, tenantId, externalReference, provider, member, amount, matchingRequest);
        }
        return ResponseEntity.badRequest()
                .body(ApiErrorResponse.of(400, "INVALID_CALLBACK_PURPOSE", "Unsupported mobile-money payment purpose."));
    }

    private boolean requiresMemberDepositAccess(String purpose) {
        return MobileMoneyPaymentRules.contributionPurpose(purpose) || "loan_repayment".equals(purpose);
    }

    private ResponseEntity<?> memberDepositAccessCheck(Member member) {
        SubscriptionAccessService.MemberDepositAccess access = subscriptionAccessService.memberDepositAccess(member);
        if (access.allowed()) return null;
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, access.code(), access.message()));
    }

    private ResponseEntity<ApiErrorResponse> mobileMoneyPaymentsDisabled() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiErrorResponse.of(
                        503,
                        "MOBILE_MONEY_PAYMENTS_DISABLED",
                        "Mobile-money payments to SACCOs are temporarily unavailable while configuration is completed."));
    }

    private ResponseEntity<ApiErrorResponse> financialSetupRequired() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(
                409, "FINANCIAL_PRODUCT_SETUP_REQUIRED",
                "The Chairperson must complete SACCO setup before mobile-money deposits or loan repayments."));
    }

    /**
     * Live account/float balances for the SACCO's configured mobile-money providers (MTN, Airtel).
     * Gated on finance-source:view so leadership (treasurer, chairperson) and admins can see them.
     * Returns an empty list when no provider is configured with balance support.
     */
    @GetMapping("/balances")
    ResponseEntity<?> providerBalances(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "finance-source:view")) {
            return authService.permissionRequired("finance-source:view");
        }
        return ResponseEntity.ok(ApiResponse.of(mobileMoneyRouter.balances()));
    }

    @GetMapping("/callbacks")
    ResponseEntity<?> listCallbacks(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
            return authService.permissionRequired("accounting:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access mobile-money callbacks for another tenant."));
        }

        var callbacks = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                ? callbackRepository.findAllByOrderByTenantIdAscReceivedAtDesc()
                : callbackRepository.findByTenantIdOrderByReceivedAtDesc(tenantId);

        java.util.Map<String, java.util.List<com.methaltech.sacco.tenant.SaccoPaymentAccount>> accountsByTenant =
                new java.util.HashMap<>();
        return ResponseEntity.ok(ApiResponse.of(callbacks.stream()
                .map(callback -> {
                    java.util.List<com.methaltech.sacco.tenant.SaccoPaymentAccount> tenantAccounts =
                            accountsByTenant.computeIfAbsent(
                                    callback.getTenantId(),
                                    paymentAccountRepository::findByTenantIdOrderByChannelAscCreatedAtAsc);
                    return MobileMoneyCallbackResponse.from(
                            callback,
                            false,
                            suggestCollectionAccount(callback, tenantAccounts),
                            confirmedCollectionAccount(callback, tenantAccounts));
                })
                .toList()));
    }

    /**
     * Best-effort attribution of a mobile-money callback to the SACCO-owned collection account whose
     * network matches the callback provider (e.g. an {@code mtn_momo} callback → the SACCO's MTN account),
     * so callbacks can be reconciled against the right destination account. Returns null when the SACCO has
     * no active mobile-money account for that network.
     */
    private com.methaltech.sacco.tenant.SaccoPaymentAccount suggestCollectionAccount(
            MobileMoneyCallback callback,
            java.util.List<com.methaltech.sacco.tenant.SaccoPaymentAccount> tenantAccounts) {
        String network = providerNetwork(callback.getProvider());
        if (network == null) return null;
        return tenantAccounts.stream()
                .filter(com.methaltech.sacco.tenant.SaccoPaymentAccount::isActive)
                .filter(com.methaltech.sacco.tenant.SaccoPaymentAccount::isMobileMoney)
                .filter(account -> network.equals(providerNetwork(account.getNetwork())))
                .findFirst()
                .orElse(null);
    }

    /** The account a staff member persisted on the callback (may be deactivated), or null. */
    private com.methaltech.sacco.tenant.SaccoPaymentAccount confirmedCollectionAccount(
            MobileMoneyCallback callback,
            java.util.List<com.methaltech.sacco.tenant.SaccoPaymentAccount> tenantAccounts) {
        if (callback.getCollectionAccountId() == null) return null;
        return tenantAccounts.stream()
                .filter(account -> callback.getCollectionAccountId().equals(account.getId()))
                .findFirst()
                .orElse(null);
    }

    /** Normalises provider ids and account networks (mtn_momo, airtel_money, mpesa_daraja, mtn, airtel...) to a common network key. */
    private static String providerNetwork(String value) {
        if (value == null) return null;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("mtn")) return "mtn";
        if (lower.contains("airtel")) return "airtel";
        if (lower.contains("mpesa") || lower.contains("m-pesa")) return "mpesa";
        return null;
    }

    @GetMapping("/payment-requests")
    ResponseEntity<?> listPaymentRequests(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession != null) {
            if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
                return authService.permissionRequired("accounting:view");
            }
            String tenantId = tenantScope(currentSession, requestedTenantId);
            if (tenantId == null && !authService.isPlatform(currentSession.user())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access mobile-money payment requests for another SACCO."));
            }
            var requests = authService.isPlatform(currentSession.user()) && requestedTenantId == null
                    ? paymentRequestRepository.findAllByOrderByTenantIdAscRequestedAtDesc()
                    : paymentRequestRepository.findByTenantIdOrderByRequestedAtDesc(tenantId);
            var scopedMembers = paymentScopeMembers(currentSession.user(), tenantId);
            if (scopedMembers != null) requests = requests.stream()
                    .filter(row -> scopedMembers.contains(row.getMemberId())).toList();
            Map<String, String> memberNames = paymentMemberNames(requests, tenantId);
            return ResponseEntity.ok(ApiResponse.of(requests.stream()
                    .map(row -> MobileMoneyPaymentRequestResponse.from(row, memberNames.get(row.getMemberId())))
                    .toList()));
        }

        MemberAuthService.CurrentMemberSession memberSession = memberAuthService.currentSession(authorization);
        if (memberSession == null) return authService.authRequired();
        var requests = paymentRequestRepository.findByMemberIdOrderByRequestedAtDesc(memberSession.member().getId());
        return ResponseEntity.ok(ApiResponse.of(requests.stream()
                .map(row -> MobileMoneyPaymentRequestResponse.from(row, memberSession.member().getFullName()))
                .toList()));
    }

    @GetMapping("/payment-requests/{requestId}/provider-status")
    @Transactional
    ResponseEntity<?> refreshProviderStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String requestId,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        MobileMoneyPaymentRequestEntity request = paymentRequestRepository.lockById(requestId).orElse(null);
        if (request == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "PAYMENT_REQUEST_NOT_FOUND", "Mobile-money payment request was not found."));
        }

        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession != null) {
            if (!authService.hasPermission(currentSession.user(), "accounting:view")) {
                return authService.permissionRequired("accounting:view");
            }
            String tenantId = tenantScope(currentSession, requestedTenantId);
            if (tenantId == null && authService.isPlatform(currentSession.user())) tenantId = request.getTenantId();
            if (!request.getTenantId().equals(tenantId) || !paymentMemberInScope(currentSession.user(), request)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot refresh another SACCO's mobile-money payment request."));
            }
            return refreshAndSaveProviderStatus(request);
        }

        MemberAuthService.CurrentMemberSession memberSession = memberAuthService.currentSession(authorization);
        if (memberSession == null) return authService.authRequired();
        if (!memberSession.member().getId().equals(request.getMemberId())
                || !memberSession.member().getTenantId().equals(request.getTenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "MEMBER_ACCESS_DENIED", "Cannot refresh another member's mobile-money payment request."));
        }
        return refreshAndSaveProviderStatus(request);
    }

    @PatchMapping("/payment-requests/{requestId}/status")
    ResponseEntity<?> updatePaymentRequestStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String requestId,
            @Valid @RequestBody UpdatePaymentRequestStatusRequest body,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }
        String status = body.status().trim();
        if (!MobileMoneyPaymentRules.staffClosureStatus(status)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_REQUEST_STATUS", "Payment requests can only be marked failed, expired or cancelled by staff."));
        }
        MobileMoneyPaymentRequestEntity request = paymentRequestRepository.findById(requestId).orElse(null);
        if (request == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "PAYMENT_REQUEST_NOT_FOUND", "Mobile-money payment request was not found."));
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot update another SACCO's mobile-money payment request."));
        }
        if (tenantId == null) tenantId = request.getTenantId();
        if (!authService.isPlatform(currentSession.user()) && !request.getTenantId().equals(tenantId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot update another SACCO's mobile-money payment request."));
        }
        if (authService.isPlatform(currentSession.user()) && requestedTenantId != null && !requestedTenantId.isBlank() && !request.getTenantId().equals(requestedTenantId.trim())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Requested SACCO scope does not match this mobile-money payment request."));
        }
        if (!paymentMemberInScope(currentSession.user(), request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED",
                    "Cannot update payments for another branch."));
        }
        if (MobileMoneyPaymentRules.providerFundsReceived(request.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PAYMENT_REQUEST_ALREADY_POSTED",
                            "Payment requests with received provider funds cannot be changed manually."));
        }
        request.updateStatus(status, body.reason());
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(request);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                "Marked mobile-money payment request " + saved.getExternalReference() + " " + status,
                "mobile_money_payment_request",
                saved.getId(),
                servletRequest.getRemoteAddr());
        notificationService.notifyPaymentRequestManuallyClosed(
                saved.getTenantId(),
                saved.getExternalReference(),
                status,
                saved.getAmount(),
                saved.getCurrencyCode(),
                body.reason(),
                saved.getId());
        return ResponseEntity.ok(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    private boolean paymentMemberInScope(com.methaltech.sacco.identity.User user, MobileMoneyPaymentRequestEntity request) {
        var scope = paymentScopeMembers(user, request.getTenantId());
        return scope == null || scope.contains(request.getMemberId());
    }

    private java.util.Set<String> paymentScopeMembers(com.methaltech.sacco.identity.User user, String tenantId) {
        if (authService.isPlatform(user) || authService.hasPermission(user, "tenants:manage")) return null;
        var branchIds = branches.findByTenantIdAndManagerUserIdOrderByCodeAsc(tenantId, user.getId()).stream()
                .map(com.methaltech.sacco.branch.Branch::getId).toList();
        return branchIds.isEmpty() ? null : new java.util.HashSet<>(
                memberRepository.withdrawalMemberIdsForBranches(tenantId, branchIds));
    }

    private Map<String, String> paymentMemberNames(
            List<MobileMoneyPaymentRequestEntity> requests,
            String tenantId) {
        List<String> memberIds = requests.stream()
                .map(MobileMoneyPaymentRequestEntity::getMemberId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (memberIds.isEmpty()) return Map.of();
        var members = tenantId == null
                ? memberRepository.findNamesByIds(memberIds)
                : memberRepository.findNamesByTenantIdAndIds(tenantId, memberIds);
        Map<String, String> names = new java.util.HashMap<>();
        members.forEach(member -> {
            if (member.getId() != null && member.getFullName() != null && !member.getFullName().isBlank()) {
                names.put(member.getId(), member.getFullName());
            }
        });
        return names;
    }

    @PatchMapping("/callbacks/{callbackId}/collection-account")
    ResponseEntity<?> assignCallbackCollectionAccount(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String callbackId,
            @Valid @RequestBody AssignCallbackCollectionAccountRequest body,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "accounting:post")) {
            return authService.permissionRequired("accounting:post");
        }
        MobileMoneyCallback callback = callbackRepository.findById(callbackId).orElse(null);
        if (callback == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "CALLBACK_NOT_FOUND", "Mobile-money callback was not found."));
        }
        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot update another SACCO's mobile-money callback."));
        }
        if (!authService.isPlatform(currentSession.user()) && !callback.getTenantId().equals(tenantId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot update another SACCO's mobile-money callback."));
        }

        String requestedAccountId = body.collectionAccountId() == null || body.collectionAccountId().isBlank()
                ? null
                : body.collectionAccountId().trim();
        com.methaltech.sacco.tenant.SaccoPaymentAccount account = null;
        if (requestedAccountId != null) {
            account = paymentAccountRepository.findByIdAndTenantId(requestedAccountId, callback.getTenantId()).orElse(null);
            if (account == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiErrorResponse.of(404, "PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO."));
            }
            if (!account.isActive()) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(ApiErrorResponse.of(409, "PAYMENT_ACCOUNT_INACTIVE", "Cannot attribute reconciliation to a deactivated collection account."));
            }
        }

        callback.assignCollectionAccount(requestedAccountId);
        MobileMoneyCallback saved = callbackRepository.save(callback);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                requestedAccountId == null
                        ? "Cleared collection account for mobile-money callback " + saved.getExternalReference()
                        : "Attributed mobile-money callback " + saved.getExternalReference() + " to collection account " + account.getAccountNumber(),
                "mobile_money_callback",
                saved.getId(),
                servletRequest.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(MobileMoneyCallbackResponse.from(saved, false, null, account)));
    }

    /** Confirm/override the SACCO collection account for a callback; null/blank clears the attribution. */
    record AssignCallbackCollectionAccountRequest(String collectionAccountId) {
    }

    private ResponseEntity<?> refreshAndSaveProviderStatus(MobileMoneyPaymentRequestEntity request) {
        if (!MobileMoneyPaymentRules.providerStatusRefreshable(request.getStatus())) {
            return ResponseEntity.ok(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(request)));
        }
        try {
            MobileMoneyProviderStatusResult result = mobileMoneyRouter.resolveRecordedProvider(request.getProvider()).queryPaymentStatus(request);
            return applyProviderStatus(request, result);
        } catch (MobileMoneyProviderException exception) {
            request.recordProviderStatusCheckFailure("Provider status check failed: " + exception.getMessage());
            MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(request);
            return ResponseEntity.ok(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
        }
    }

    @Transactional
    public boolean reconcileRelworxRequest(String requestId) {
        MobileMoneyPaymentRequestEntity request = paymentRequestRepository.lockById(requestId).orElse(null);
        if (request == null || !RelworxMobileMoneyProvider.ID.equals(request.getProvider())
                || !MobileMoneyPaymentRules.providerStatusRefreshable(request.getStatus())) return true;
        return applyProviderStatus(request, relworx.queryPaymentStatus(request)).getStatusCode().is2xxSuccessful();
    }

    private ResponseEntity<?> applyProviderStatus(MobileMoneyPaymentRequestEntity request, MobileMoneyProviderStatusResult result) {
        request.syncProviderStatus(result);
        MobileMoneyPaymentRequestEntity saved = paymentRequestRepository.save(request);
        if ("paid_pending_callback".equals(saved.getStatus())) {
            ResponseEntity<?> posting = postProviderConfirmedRequest(saved, result);
            if (!posting.getStatusCode().is2xxSuccessful()) return posting;
            saved = paymentRequestRepository.findById(saved.getId()).orElse(saved);
        }
        return ResponseEntity.ok(ApiResponse.of(MobileMoneyPaymentRequestResponse.from(saved)));
    }

    private ResponseEntity<?> postProviderConfirmedRequest(
            MobileMoneyPaymentRequestEntity request,
            MobileMoneyProviderStatusResult providerStatus) {
        Map<String, Object> providerPayload = new java.util.LinkedHashMap<>();
        providerPayload.put("source", "authenticated_provider_status_check");
        providerPayload.put("providerStatus", providerStatus.providerStatus());
        if (providerStatus.providerReference() != null) {
            providerPayload.put("providerReference", providerStatus.providerReference());
        }
        return postCallback(new MobileMoneyCallbackRequest(
                request.getTenantId(),
                request.getMemberId(),
                null,
                request.getLoanId(),
                request.getPurpose(),
                request.getAmount(),
                request.getExternalReference(),
                request.getProvider(),
                providerPayload), RelworxMobileMoneyProvider.ID.equals(request.getProvider()));
    }

    private ResponseEntity<?> postContribution(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount,
            MobileMoneyPaymentRequestEntity matchingRequest) {
        if (sharePurchases.isSharePurpose(tenantId, body.purpose().trim())) {
            boolean exactRequest = matchingRequest != null
                    && matchingRequest.getShareUnitPrice() != null && matchingRequest.getShareUnits() != null
                    && member.getId().equals(matchingRequest.getMemberId())
                    && body.purpose().trim().equals(matchingRequest.getPurpose())
                    && amount.compareTo(matchingRequest.getAmount()) == 0
                    && matchingRequest.getProvider().equals(provider);
            if (exactRequest) {
                return postFundedShareContribution(body, tenantId, externalReference, provider, member,
                        amount, matchingRequest);
            }
            if (matchingRequest == null || matchingRequest.getSharePurchaseDay() == null) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                        "SHARE_PAYMENT_REQUEST_MISMATCH",
                        "The confirmed share payment does not match an initiated share request."));
            }
        }
        if (transactionRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "FINANCIAL_REFERENCE_EXISTS", "A financial transaction with that reference already exists."));
        }
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        FinancialTransaction transaction = FinancialTransaction.pendingProviderTransaction(
                "txn_" + UUID.randomUUID(),
                tenantId,
                member.getBranchId(),
                member.getId(),
                body.purpose().trim(),
                "mobile_money",
                amount,
                externalReference,
                "Mobile-money " + body.purpose().trim().replace('_', ' '),
                SYSTEM_USER_ID);
        paymentRequestRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .filter(payment -> member.getId().equals(payment.getMemberId())
                        && body.purpose().trim().equals(payment.getPurpose()) && amount.compareTo(payment.getAmount()) == 0)
                .map(MobileMoneyPaymentRequestEntity::getSharePurchaseDay)
                .ifPresent(transaction::recordSharePurchaseDay);
        transactionRepository.save(transaction);
        notificationService.notifyPaymentPendingApproval(member, body.purpose().trim(), amount, "financial_transaction", transaction.getId());

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                member.getId(),
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "pending_approval",
                "financial_transaction",
                transaction.getId()));
        markMatchingPaymentRequestPendingApproval(tenantId, externalReference, "financial_transaction", transaction.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postFundedShareContribution(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount,
            MobileMoneyPaymentRequestEntity paymentRequest) {
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;
        Member lockedMember = memberRepository.lockWithdrawalMember(member.getId(), tenantId).orElse(null);
        if (lockedMember == null || !"active".equalsIgnoreCase(lockedMember.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409,
                    "MEMBER_NOT_ACTIVE", "Only active members can receive share deposits."));
        }
        var quote = sharePurchases.quoteFundedDeposit(tenantId, lockedMember.getId(), body.purpose().trim(), amount,
                paymentRequest.getShareUnitPrice(), paymentRequest.getShareUnits());
        var receipt = sharePurchases.receipt(tenantId, externalReference, lockedMember.getId(), body.purpose().trim(),
                amount, "mobile_money");
        if (receipt == null) {
            if (!sharePurchases.reserveReceipt(tenantId, externalReference, lockedMember.getId(), quote,
                    "mobile_money", paymentRequest.getId())) {
                receipt = sharePurchases.receipt(tenantId, externalReference, lockedMember.getId(),
                        body.purpose().trim(), amount, "mobile_money");
            } else {
                for (int index = 0; index < quote.slots().size(); index++) {
                    var slot = quote.slots().get(index);
                    String reference = index == 0 ? externalReference : externalReference + "-S" + (index + 1);
                    sharePurchases.recordFundedSlot(tenantId, lockedMember.getId(), externalReference, reference,
                            SYSTEM_USER_ID, quote, slot, null, "mobile_money", paymentRequest.getId());
                }
                receipt = sharePurchases.receipt(tenantId, externalReference, lockedMember.getId(),
                        body.purpose().trim(), amount, "mobile_money");
            }
        }
        if (receipt == null) throw new IllegalStateException("Funded share receipt was not persisted.");
        int postedToday = prepaidSharePosting.postDueSharesNow(tenantId, lockedMember.getId());
        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(), tenantId, lockedMember.getId(), body.purpose().trim(), amount,
                externalReference, provider, payload(body.providerPayload()), "posted",
                "share_deposit_receipt", externalReference));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "share_deposit_receipt", externalReference);
        auditService.record(tenantId, null,
                "Scheduled " + receipt.shareUnits() + " provider-confirmed shares; " + postedToday + " due share(s) posted",
                "share_deposit_receipt", externalReference, null);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postSmsTopUp(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            BigDecimal amount,
            MobileMoneyPaymentRequestEntity matchingRequest) {
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        int requestedSms = smsCountFromPayload(matchingRequest.getProviderPayload());
        BigDecimal expectedAmount = smsWalletService.amountFor(requestedSms);
        if (requestedSms <= 0 || amount.compareTo(expectedAmount) < 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SMS_TOPUP_UNDERPAID",
                            "SMS top-up payment does not match the requested SMS credits."));
        }
        int credits = smsWalletService.creditFromPayment(tenantId, amount, externalReference);
        createStatementLine(tenantId, amount, externalReference, "Mobile-money SMS credit top-up");

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                null,
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "posted",
                "sms_wallet",
                tenantId));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "sms_wallet", tenantId);
        auditService.record(
                tenantId,
                null,
                "Posted SMS top-up " + externalReference + " for " + credits + " SMS",
                "sms_wallet",
                tenantId,
                null);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postMemberSmsTopUp(
            MobileMoneyCallbackRequest body, String tenantId, String externalReference, String provider,
            Member member, BigDecimal amount, MobileMoneyPaymentRequestEntity matchingRequest) {
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;
        int requestedSms = smsCountFromPayload(matchingRequest.getProviderPayload());
        BigDecimal expectedAmount = memberSmsWalletService.amountFor(requestedSms);
        if (requestedSms <= 0 || amount.compareTo(expectedAmount) < 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, "SMS_TOPUP_UNDERPAID", "SMS top-up payment does not match the requested credits."));
        }
        int credits = memberSmsWalletService.creditFromPayment(tenantId, member.getId(), amount, externalReference);
        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(), tenantId, member.getId(), body.purpose().trim(), amount,
                externalReference, provider, payload(body.providerPayload()), "posted", "member_sms_wallet", member.getId()));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "member_sms_wallet", member.getId());
        auditService.record(tenantId, member.getId(), member.getFullName(),
                "Posted personal SMS top-up for " + credits + " credits", "member_sms_wallet", member.getId(), null);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    /**
     * Applies a confirmed mobile-money dues payment to the member's membership. Unlike member-fund
     * contributions (which enter maker-checker before crediting a member balance), dues are the member's
     * own obligation paid into the SACCO's collection account, so they are applied directly: a full
     * payment activates and renews the membership. A callback record and statement line are written for
     * reconciliation.
     */
    private ResponseEntity<?> postMembershipDues(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount) {
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        MemberSubscription membership = memberSubscriptionRepository.findFirstByMemberIdOrderByCreatedAtDesc(member.getId()).orElse(null);
        if (membership == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_MEMBERSHIP", "This member has no subscription to apply payment to."));
        }
        MemberSubscription updated;
        try {
            updated = memberSubscriptionService.recordPayment(membership, amount);
        } catch (IllegalStateException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_APP_SUBSCRIPTION_NOT_AVAILABLE", exception.getMessage()));
        }
        createStatementLine(tenantId, amount, externalReference, "Mobile-money member subscription");
        notificationService.notifyPaymentPosted(member, "membership_dues", amount, "member_subscription", updated.getId());

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                member.getId(),
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "posted",
                "member_subscription",
                updated.getId()));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "member_subscription", updated.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postMemberPlatformFee(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount) {
        Subscription subscription = subscriptionRepository.findFirstByTenantIdOrderByCreatedAtDesc(tenantId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_SACCO_SUBSCRIPTION", "This SACCO has no platform subscription to apply payment to."));
        }
        subscriptionService.refreshBilling(subscription);
        if (subscription.getUnitPrice() == null || subscription.getUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "MEMBER_PLATFORM_FEE_NOT_ALLOWED",
                            "Member-by-member platform fee payment is only available for the up-to-250-member Community package."));
        }
        if (amount.compareTo(subscription.getUnitPrice()) < 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "PLATFORM_FEE_UNDERPAID",
                            "The member platform fee must cover at least one member slot."));
        }

        SubscriptionPayment payment = subscriptionPaymentRepository.save(new SubscriptionPayment(
                "subscription_payment_" + UUID.randomUUID(),
                subscription.getId(),
                tenantId,
                amount,
                "mobile_money:member_platform_fee:" + provider,
                externalReference,
                java.time.Instant.now(),
                SYSTEM_USER_ID));
        subscription.recordPayment(amount, java.time.LocalDate.now().plusYears(1));
        Subscription savedSubscription = subscriptionRepository.save(subscription);
        createStatementLine(tenantId, amount, externalReference, "Mobile-money member-paid platform fee");
        notificationService.notifyPaymentPosted(member, "platform_fee", amount, "subscription", savedSubscription.getId());

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                member.getId(),
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "posted",
                "subscription",
                payment.getId()));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "subscription", payment.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postSaccoPlatformFee(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            BigDecimal amount,
            MobileMoneyPaymentRequestEntity matchingRequest) {
        Subscription subscription = subscriptionRepository.findFirstByTenantIdOrderByCreatedAtDesc(tenantId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "NO_SACCO_SUBSCRIPTION", "This SACCO has no platform subscription to apply payment to."));
        }
        subscriptionService.refreshBilling(subscription);
        BigDecimal due = subscription.getAmount().subtract(subscription.getPaid()).max(BigDecimal.ZERO);
        if (subscriptionService.requiresFullPayment(subscription) && amount.compareTo(due) != 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "FULL_PAYMENT_REQUIRED",
                            "Fixed annual packages must be paid in one full payment of the outstanding balance."));
        }
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        SubscriptionPayment payment = subscriptionPaymentRepository.save(new SubscriptionPayment(
                "subscription_payment_" + UUID.randomUUID(),
                subscription.getId(),
                tenantId,
                amount,
                "mobile_money:sacco_platform_fee:" + provider,
                externalReference,
                java.time.Instant.now(),
                SYSTEM_USER_ID));
        subscription.recordPayment(amount, java.time.LocalDate.now().plusYears(1));
        Subscription savedSubscription = subscriptionRepository.save(subscription);
        createStatementLine(tenantId, amount, externalReference, "Mobile-money SACCO platform subscription");

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                null,
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "posted",
                "subscription",
                payment.getId()));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "subscription", payment.getId());
        auditService.record(
                tenantId,
                null,
                "Posted SACCO staff-app subscription payment " + externalReference,
                "subscription",
                savedSubscription.getId(),
                null);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    /**
     * Confirms the UGX 500 SMS password-reset fee. The reset request was created in {@code pending_payment}
     * state; once the mobile-money payment is confirmed here, it is activated and the reset code is sent by
     * SMS. A callback record and statement line are written for reconciliation of the fee.
     */
    private ResponseEntity<?> activatePasswordResetSms(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount) {
        MemberPasswordResetRequest reset = passwordResetRepository
                .findFirstByTenantIdAndExternalReferenceAndStatus(tenantId, externalReference, "pending_payment")
                .orElse(null);
        if (reset == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "RESET_REQUEST_NOT_FOUND", "No pending SMS password-reset request matches this payment."));
        }
        if (!reset.getMemberId().equals(member.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "RESET_MEMBER_MISMATCH", "Payment member does not match the reset request."));
        }
        if (amount.compareTo(reset.getAmount()) < 0) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "RESET_FEE_UNDERPAID", "The SMS reset fee was underpaid."));
        }
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        reset.activate();
        passwordResetRepository.save(reset);
        notificationService.sendPasswordResetCode(member, reset.getToken(), "sms");
        createStatementLine(tenantId, amount, externalReference, "Mobile-money SMS password-reset fee");

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                member.getId(),
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "posted",
                "member_password_reset",
                reset.getId()));
        markMatchingPaymentRequestPosted(tenantId, externalReference, "member_password_reset", reset.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> postLoanRepayment(
            MobileMoneyCallbackRequest body,
            String tenantId,
            String externalReference,
            String provider,
            Member member,
            BigDecimal amount) {
        if (body.loanId() == null || body.loanId().isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "LOAN_REQUIRED", "Loan id is required for mobile-money loan repayments."));
        }
        Loan loan = loanRepository.findById(body.loanId().trim())
                .filter(candidate -> candidate.getTenantId().equals(tenantId))
                .filter(candidate -> candidate.getMemberId().equals(member.getId()))
                .orElse(null);
        if (loan == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_CALLBACK_LOAN", "Loan does not exist for this member and tenant."));
        }
        if (!"active".equals(loan.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "LOAN_NOT_ACTIVE", "Only active loans can receive repayments."));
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
        if (repaymentRepository.existsByTenantIdAndReferenceIgnoreCase(tenantId, externalReference)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "DUPLICATE_REPAYMENT_REFERENCE", "Repayment reference already exists for this SACCO."));
        }
        ResponseEntity<?> idempotencyConflict = reserveCallbackReference(tenantId, externalReference);
        if (idempotencyConflict != null) return idempotencyConflict;

        // Member mobile-money loan repayments are RECEIVED but not auto-posted: they enter the
        // approval queue (maker = system) so a treasurer/authorised checker confirms them before the
        // loan balance is reduced. The reduction happens on approval in
        // LoanController#decideRepayment.
        LoanRepayment repayment = repaymentRepository.save(LoanRepayment.pendingMobileMoney(
                "repayment_" + UUID.randomUUID(),
                tenantId,
                loan.getId(),
                member.getId(),
                amount,
                externalReference,
                "Mobile-money loan repayment",
                SYSTEM_USER_ID));
        createStatementLine(tenantId, amount, externalReference, "Mobile-money loan repayment");
        notificationService.notifyPaymentPendingApproval(member, "loan_repayment", amount, "loan_repayment", repayment.getId());

        MobileMoneyCallback callback = callbackRepository.save(new MobileMoneyCallback(
                "callback_" + UUID.randomUUID(),
                tenantId,
                member.getId(),
                body.purpose().trim(),
                amount,
                externalReference,
                provider,
                payload(body.providerPayload()),
                "pending_approval",
                "loan_repayment",
                repayment.getId()));
        markMatchingPaymentRequestPendingApproval(tenantId, externalReference, "loan_repayment", repayment.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(MobileMoneyCallbackResponse.from(callback)));
    }

    private ResponseEntity<?> reserveCallbackReference(String tenantId, String externalReference) {
        boolean reserved = idempotencyGuard.reserve("mobile-money-callback:" + tenantId, externalReference);
        if (reserved) {
            return null;
        }
        MobileMoneyCallback duplicate = callbackRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .orElse(null);
        if (duplicate != null) {
            return ResponseEntity.ok(ApiResponse.of(MobileMoneyCallbackResponse.from(duplicate, true)));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(409, "CALLBACK_ALREADY_PROCESSING",
                        "A callback with that reference is already being processed for this SACCO."));
    }

    private void markMatchingPaymentRequestPosted(String tenantId, String externalReference, String resourceType, String resourceId) {
        paymentRequestRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .ifPresent(request -> {
                    request.markPosted(resourceType, resourceId);
                    paymentRequestRepository.save(request);
                });
    }

    private void markMatchingPaymentRequestPendingApproval(
            String tenantId,
            String externalReference,
            String resourceType,
            String resourceId) {
        paymentRequestRepository.findByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)
                .ifPresent(request -> {
                    request.markPendingApproval(resourceType, resourceId);
                    paymentRequestRepository.save(request);
                });
    }

    private ResponseEntity<?> validateLoanRepaymentRequest(String loanId, Member member, BigDecimal amount) {
        if (loanId == null || loanId.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "LOAN_REQUIRED", "Loan id is required for mobile-money loan repayments."));
        }
        Loan loan = loanRepository.findById(loanId.trim())
                .filter(candidate -> candidate.getTenantId().equals(member.getTenantId()))
                .filter(candidate -> candidate.getMemberId().equals(member.getId()))
                .orElse(null);
        if (loan == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_PAYMENT_LOAN", "Loan does not exist for this member and SACCO."));
        }
        if (!"active".equals(loan.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "LOAN_NOT_ACTIVE", "Only active loans can receive repayments."));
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
        return null;
    }

    private Member resolveMember(String tenantId, MobileMoneyCallbackRequest body) {
        if (body.memberId() != null && !body.memberId().isBlank()) {
            return memberRepository.findById(body.memberId().trim())
                    .filter(member -> member.getTenantId().equals(tenantId))
                    .orElse(null);
        }
        if (body.memberIdentifier() == null || body.memberIdentifier().isBlank()) return null;
        String identifier = body.memberIdentifier().trim();
        return memberRepository.findFirstByMembershipNoIgnoreCaseOrPhoneIgnoreCaseOrEmailIgnoreCase(identifier, identifier, identifier)
                .filter(member -> member.getTenantId().equals(tenantId))
                .orElse(null);
    }

    private void createStatementLine(String tenantId, BigDecimal amount, String externalReference, String description) {
        if (statementLineRepository.existsByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference)) return;
        statementLineRepository.save(new StatementLine(
                "statement_" + UUID.randomUUID(),
                tenantId,
                "1020",
                "mobile_money",
                amount,
                externalReference,
                description,
                java.time.LocalDate.now(),
                SYSTEM_USER_ID));
    }

    private String payload(Object providerPayload) {
        if (providerPayload == null) return "{}";
        try {
            return objectMapper.writeValueAsString(providerPayload);
        } catch (Exception ignored) {
            return String.valueOf(providerPayload);
        }
    }

    private Map<String, Object> smsTopUpPayload(Map<String, Object> providerPayload, int smsCount) {
        java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
        if (providerPayload != null) {
            payload.putAll(providerPayload);
        }
        payload.put("smsCount", smsCount);
        return payload;
    }

    private int smsCountFromPayload(String storedPayload) {
        if (storedPayload == null || storedPayload.isBlank()) return 0;
        try {
            return objectMapper.readTree(storedPayload).path("smsCount").asInt();
        } catch (Exception ignored) {
            return 0;
        }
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

    record MobileMoneyCallbackRequest(
            @NotBlank String tenantId,
            String memberId,
            String memberIdentifier,
            String loanId,
            @NotBlank String purpose,
            @NotNull BigDecimal amount,
            @NotBlank String externalReference,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record MemberPaymentRequest(
            String loanId,
            @NotBlank String purpose,
            @NotNull BigDecimal amount,
            String payerPhone,
            String externalReference,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record StaffMemberPaymentRequest(
            @NotBlank String memberId,
            String subscriptionId,
            @NotBlank String purpose,
            @NotNull BigDecimal amount,
            String payerPhone,
            String externalReference,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record StaffSaccoSubscriptionPaymentRequest(
            String tenantId,
            BigDecimal amount,
            @NotBlank String payerPhone,
            String externalReference,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record StaffSmsTopUpPaymentRequest(
            String tenantId,
            @NotNull Integer smsCount,
            @NotBlank String payerPhone,
            String externalReference,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record MemberSmsTopUpPaymentRequest(
            @NotNull Integer smsCount,
            String payerPhone,
            String provider,
            Map<String, Object> providerPayload) {
    }

    record UpdatePaymentRequestStatusRequest(@NotBlank String status, String reason) {
    }
}
