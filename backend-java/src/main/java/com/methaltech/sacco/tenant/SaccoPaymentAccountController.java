package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.DocumentStorageObject;
import com.methaltech.sacco.member.DocumentStorageException;
import com.methaltech.sacco.member.DocumentStorageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Management of payment/collection accounts. SACCO staff manage their own collection accounts;
 * platform administrators can manage accounts for a selected SACCO, and platform-owned receiving
 * accounts under the platform tenant. A SACCO channel can only be configured if the platform's
 * allowed collection mode permits it.
 */
@RestController
@RequestMapping("/api/v1/sacco-payment-accounts")
class SaccoPaymentAccountController {

    private static final Set<String> CHANNELS = Set.of(
            SaccoPaymentAccount.CHANNEL_MOBILE_MONEY, SaccoPaymentAccount.CHANNEL_BANK);

    private final SaccoPaymentAccountRepository accountRepository;
    private final TenantRepository tenantRepository;
    private final AuthService authService;
    private final AuditService auditService;
    private final DocumentStorageService documentStorageService;

    SaccoPaymentAccountController(
            SaccoPaymentAccountRepository accountRepository,
            TenantRepository tenantRepository,
            AuthService authService,
            AuditService auditService,
            DocumentStorageService documentStorageService) {
        this.accountRepository = accountRepository;
        this.tenantRepository = tenantRepository;
        this.authService = authService;
        this.auditService = auditService;
        this.documentStorageService = documentStorageService;
    }

    @GetMapping
    ResponseEntity<?> list(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:view")) {
            return authService.permissionRequired("tenants:view");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();

        return ResponseEntity.ok(ApiResponse.of(accountRepository.findByTenantIdOrderByChannelAscCreatedAtAsc(tenantId)
                .stream().map(SaccoPaymentAccountResponse::from).toList()));
    }

    @PostMapping
    ResponseEntity<?> create(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @Valid @RequestBody PaymentAccountRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();

        Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) return notFound("TENANT_NOT_FOUND", "SACCO not found.");

        String channel = body.channel() == null ? "" : body.channel().trim();
        ResponseEntity<?> validation = validate(tenant, channel, body);
        if (validation != null) return validation;

        SaccoPaymentAccount account = accountRepository.save(new SaccoPaymentAccount(
                "paymentaccount_" + UUID.randomUUID(),
                tenantId,
                channel,
                normalize(body.network()),
                body.accountName().trim(),
                body.accountNumber().trim(),
                trimOrNull(body.bankName()),
                trimOrNull(body.branch()),
                trimOrNull(body.swiftCode()),
                trimOrNull(body.instructions())));
        auditService.record(tenantId, currentSession.user(),
                "Added " + channel.replace('_', ' ') + " collection account " + account.getAccountNumber(),
                "sacco_payment_account", account.getId(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(SaccoPaymentAccountResponse.from(account)));
    }

    @PatchMapping("/{accountId}")
    ResponseEntity<?> update(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @PathVariable String accountId,
            @Valid @RequestBody PaymentAccountRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();

        Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) return notFound("TENANT_NOT_FOUND", "SACCO not found.");
        SaccoPaymentAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId).orElse(null);
        if (account == null) return notFound("PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO.");

        boolean active = body.active() == null || body.active();
        // Only re-validate the allowed-mode rule when the account is (or becomes) active.
        if (active) {
            ResponseEntity<?> validation = validate(tenant, account.getChannel(), body);
            if (validation != null) return validation;
        }
        account.update(
                normalize(body.network()),
                body.accountName().trim(),
                body.accountNumber().trim(),
                trimOrNull(body.bankName()),
                trimOrNull(body.branch()),
                trimOrNull(body.swiftCode()),
                trimOrNull(body.instructions()),
                active);
        SaccoPaymentAccount saved = accountRepository.save(account);
        auditService.record(tenantId, currentSession.user(),
                "Updated collection account " + saved.getAccountNumber() + " (active=" + active + ")",
                "sacco_payment_account", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(SaccoPaymentAccountResponse.from(saved)));
    }

    @DeleteMapping("/{accountId}")
    ResponseEntity<?> delete(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @PathVariable String accountId,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();

        SaccoPaymentAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId).orElse(null);
        if (account == null) return notFound("PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO.");
        accountRepository.delete(account);
        auditService.record(tenantId, currentSession.user(),
                "Removed collection account " + account.getAccountNumber(),
                "sacco_payment_account", account.getId(), request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = "/{accountId}/bank-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> submitBankDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @PathVariable String accountId,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        SaccoPaymentAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId).orElse(null);
        if (account == null) return notFound("PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO.");
        if (!account.isBank()) return badRequest("BANK_ACCOUNT_REQUIRED", "Bank evidence can only be submitted for a bank account.");
        ResponseEntity<?> invalid = validateBankDocument(file);
        if (invalid != null) return invalid;
        try {
            String storageKey = documentStorageService.storeTenantEvidence(
                    tenantId,
                    "bank-account",
                    accountId,
                    file.getOriginalFilename(),
                    file.getContentType(),
                    file.getBytes());
            account.submitBankDocument(storageKey, safeFilename(file.getOriginalFilename()), currentSession.user().getId());
            SaccoPaymentAccount saved = accountRepository.save(account);
            auditService.record(tenantId, currentSession.user(),
                    "Submitted bank account evidence for proprietor review",
                    "sacco_payment_account", accountId, request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(SaccoPaymentAccountResponse.from(saved)));
        } catch (java.io.IOException exception) {
            return badRequest("BANK_DOCUMENT_UNREADABLE", "The bank document could not be read.");
        } catch (DocumentStorageException exception) {
            return badRequest("BANK_DOCUMENT_REJECTED", exception.getMessage());
        }
    }

    @GetMapping("/{accountId}/bank-document")
    ResponseEntity<?> bankDocument(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @PathVariable String accountId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "tenants:view")) {
            return authService.permissionRequired("tenants:view");
        }
        String tenantId = resolveTenant(currentSession, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        SaccoPaymentAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId).orElse(null);
        if (account == null) return notFound("PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO.");
        if (account.getBankDocumentStorageKey() == null || account.getBankDocumentStorageKey().isBlank()) {
            return notFound("BANK_DOCUMENT_NOT_FOUND", "No bank evidence document has been submitted.");
        }
        DocumentStorageObject document = documentStorageService.read(account.getBankDocumentStorageKey());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + safeFilename(account.getBankDocumentOriginalName()) + "\"")
                .body(document.content());
    }

    @PatchMapping("/{accountId}/verification")
    ResponseEntity<?> reviewBankAccount(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId") String tenantId,
            @PathVariable String accountId,
            @RequestBody BankVerificationRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())
                || !authService.hasPermission(currentSession.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        SaccoPaymentAccount account = accountRepository.findByIdAndTenantId(accountId, tenantId).orElse(null);
        if (account == null) return notFound("PAYMENT_ACCOUNT_NOT_FOUND", "Collection account not found for this SACCO.");
        if (!account.isBank()) return badRequest("BANK_ACCOUNT_REQUIRED", "Only bank accounts require proprietor confirmation.");
        if (account.getBankDocumentStorageKey() == null || account.getBankDocumentStorageKey().isBlank()) {
            return conflict("BANK_DOCUMENT_REQUIRED", "The SACCO must submit a bank document before review.");
        }
        if (account.wasSubmittedBy(currentSession.user().getId())) {
            return conflict("MAKER_CHECKER_REQUIRED", "The user who submitted bank evidence cannot review it.");
        }
        String status = body.status() == null ? "" : body.status().trim().toLowerCase();
        if (!Set.of("confirmed", "rejected").contains(status)) {
            return badRequest("INVALID_BANK_VERIFICATION", "Status must be confirmed or rejected.");
        }
        String reason = body.reason() == null ? "" : body.reason().trim();
        if ("rejected".equals(status) && reason.isBlank()) {
            return badRequest("BANK_REJECTION_REASON_REQUIRED", "A rejection reason is required.");
        }
        account.reviewBankDocument(status, reason, currentSession.user().getId());
        SaccoPaymentAccount saved = accountRepository.save(account);
        auditService.record(tenantId, currentSession.user(),
                "Bank account evidence " + status + (reason.isBlank() ? "" : ": " + reason),
                "sacco_payment_account", accountId, request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(SaccoPaymentAccountResponse.from(saved)));
    }

    private ResponseEntity<?> validateBankDocument(MultipartFile file) {
        if (file == null || file.isEmpty()) return badRequest("BANK_DOCUMENT_REQUIRED", "Select a bank document.");
        if (file.getSize() > 10L * 1024L * 1024L) return badRequest("BANK_DOCUMENT_TOO_LARGE", "Bank documents must not exceed 10 MB.");
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!Set.of("application/pdf", "image/jpeg", "image/png", "image/webp").contains(contentType)) {
            return badRequest("INVALID_BANK_DOCUMENT", "Upload a PDF, JPEG, PNG, or WebP bank document.");
        }
        return null;
    }

    private static String safeFilename(String value) {
        String filename = value == null ? "bank-document" : value.replaceAll("[\\r\\n\\\"]", "").trim();
        return filename.isBlank() ? "bank-document" : filename;
    }

    private ResponseEntity<?> validate(Tenant tenant, String channel, PaymentAccountRequest body) {
        if (!CHANNELS.contains(channel)) {
            return badRequest("INVALID_COLLECTION_CHANNEL", "Channel must be 'mobile_money' or 'bank'.");
        }
        if ("tenant_platform".equals(tenant.getId())) {
            if (!SaccoPaymentAccount.CHANNEL_MOBILE_MONEY.equals(channel)) {
                return badRequest("INVALID_COLLECTION_CHANNEL", "Platform receiving accounts must be mobile-money accounts.");
            }
            if (!Set.of("mtn", "airtel").contains(normalize(body.network()))) {
                return badRequest("INVALID_COLLECTION_ACCOUNT", "Platform mobile-money accounts must be MTN or Airtel.");
            }
            if (body.accountName() == null || body.accountName().isBlank()
                    || body.accountNumber() == null || body.accountNumber().isBlank()) {
                return badRequest("INVALID_COLLECTION_ACCOUNT", "Account name and account number are required.");
            }
            return null;
        }
        CollectionMode allowed = tenant.getAllowedCollectionMode();
        if (SaccoPaymentAccount.CHANNEL_MOBILE_MONEY.equals(channel) && !allowed.allowsMobileMoney()) {
            return conflict("COLLECTION_METHOD_NOT_ALLOWED", "Mobile money collection is not allowed for this SACCO by the platform.");
        }
        if (SaccoPaymentAccount.CHANNEL_BANK.equals(channel) && !allowed.allowsBank()) {
            return conflict("COLLECTION_METHOD_NOT_ALLOWED", "Bank collection is not allowed for this SACCO by the platform.");
        }
        if (body.accountName() == null || body.accountName().isBlank()
                || body.accountNumber() == null || body.accountNumber().isBlank()) {
            return badRequest("INVALID_COLLECTION_ACCOUNT", "Account name and account number are required.");
        }
        if (SaccoPaymentAccount.CHANNEL_BANK.equals(channel) && (body.bankName() == null || body.bankName().isBlank())) {
            return badRequest("INVALID_COLLECTION_ACCOUNT", "Bank name is required for a bank account.");
        }
        return null;
    }

    private String resolveTenant(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user())) {
            return requestedTenantId == null || requestedTenantId.isBlank() ? null : requestedTenantId.trim();
        }
        return currentSession.user().getTenantId();
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String trimOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ResponseEntity<ApiErrorResponse> tenantRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_REQUIRED", "A SACCO must be selected to manage its collection accounts."));
    }

    private ResponseEntity<ApiErrorResponse> notFound(String code, String message) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiErrorResponse.of(404, code, message));
    }

    private ResponseEntity<ApiErrorResponse> badRequest(String code, String message) {
        return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, code, message));
    }

    private ResponseEntity<ApiErrorResponse> conflict(String code, String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, code, message));
    }

    record PaymentAccountRequest(
            @NotBlank String channel,
            String network,
            String accountName,
            String accountNumber,
            String bankName,
            String branch,
            String swiftCode,
            String instructions,
            Boolean active) {
    }

    record BankVerificationRequest(String status, String reason) {
    }
}
