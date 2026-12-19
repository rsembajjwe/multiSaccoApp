package com.methaltech.sacco.accounting;

import static com.methaltech.sacco.accounting.RelworxMobileMoneyProvider.*;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.config.ProviderCredentialService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.tenant.CollectionMode;
import com.methaltech.sacco.tenant.Tenant;
import com.methaltech.sacco.tenant.TenantRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.List;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/relworx")
@RequiredArgsConstructor
class RelworxSaccoSettingsController {
    static final String WEBHOOK_PATH = "/api/v1/integrations/mobile-money/relworx/webhook";

    private final AuthService auth;
    private final AuditService audit;
    private final TenantRepository tenants;
    private final ProviderCredentialService credentials;
    private final RelworxMobileMoneyProvider relworx;
    private final MobileMoneyPaymentRequestRepository paymentRequests;

    @Value("${sacco.integrations.relworx.callback-origin:https://globalntereka.com}")
    private String callbackOrigin;

    @GetMapping
    ResponseEntity<?> settings(@RequestHeader(name = "Authorization", required = false) String authorization,
                               @PathVariable String tenantId) {
        return requireAccess(authorization, session -> {
            Tenant tenant = tenants.findById(tenantId).orElseThrow(RelworxSaccoSettingsController::missing);
            return response(tenant);
        });
    }

    @PutMapping
    @Transactional
    ResponseEntity<?> save(@RequestHeader(name = "Authorization", required = false) String authorization,
                           @PathVariable String tenantId, @RequestBody Setup body, HttpServletRequest request) {
        return requireAccess(authorization, session -> {
            Tenant tenant = lock(tenantId);
            Map<String, String> current = relworx.settings(tenantId);
            String account = body.accountNumber() == null ? "" : body.accountNumber().strip();
            if (!account.matches("[A-Za-z0-9_-]{5,64}")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid Relworx business account number.");
            }
            if (!account.equals(current.get(ACCOUNT))
                    && (!supplied(body.apiKey()) || !supplied(body.webhookAuthenticationKey()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter both keys for the new business account.");
            }
            if (supplied(body.apiKey()) || supplied(body.webhookAuthenticationKey())
                    || !account.equals(current.get(ACCOUNT))) {
                if (!account.equals(current.get(ACCOUNT))
                        && paymentRequests.existsByTenantIdAndProviderAndStatusIn(tenantId, ID,
                                List.of("pending_provider_callback", "paid_pending_callback"))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Reconcile pending payments before changing the business account.");
                }
                String uid = session.user().getId();
                credentials.save(tenantId, ID, ACCOUNT, account, false, uid);
                saveSecret(tenantId, API_KEY, body.apiKey(), uid);
                saveSecret(tenantId, WEBHOOK_KEY, body.webhookAuthenticationKey(), uid);
                setFlag(tenantId, API_VERIFIED, false, uid);
                setFlag(tenantId, WEBHOOK_VERIFIED, false, uid);
                setFlag(tenantId, ENABLED, false, uid);
                audit.record(tenantId, session.user(), "Updated Relworx settings", "provider_credentials",
                        ID, request.getRemoteAddr());
            }
            return response(tenant);
        });
    }

    @PostMapping("/verify")
    @Transactional
    ResponseEntity<?> verify(@RequestHeader(name = "Authorization", required = false) String authorization,
                             @PathVariable String tenantId) {
        return requireAccess(authorization, session -> {
            Tenant tenant = lock(tenantId);
            Map<String, String> current = relworx.settings(tenantId);
            if (!supplied(current.get(ACCOUNT)) || !supplied(current.get(API_KEY))
                    || !supplied(current.get(WEBHOOK_KEY))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Save the account number and both keys first.");
            }
            try {
                relworx.verifyAccount(current);
            } catch (MobileMoneyProviderException error) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                        ApiErrorResponse.of(502, "RELWORX_VERIFICATION_FAILED", error.getMessage()));
            }
            setFlag(tenantId, API_VERIFIED, true, session.user().getId());
            return response(tenant);
        });
    }

    @PutMapping("/activation")
    @Transactional
    ResponseEntity<?> activate(@RequestHeader(name = "Authorization", required = false) String authorization,
                               @PathVariable String tenantId, @RequestBody Activation body, HttpServletRequest request) {
        return requireAccess(authorization, session -> {
            Tenant tenant = lock(tenantId);
            Map<String, String> current = relworx.settings(tenantId);
            if (body.enabled() && (!flag(current, API_VERIFIED) || !flag(current, WEBHOOK_VERIFIED))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Verify the Relworx wallet and webhook first.");
            }
            if (body.enabled()) {
                tenant.updateAllowedCollectionMode(tenant.getAllowedCollectionMode().allowsBank()
                        ? CollectionMode.BOTH : CollectionMode.MOBILE_MONEY_ONLY);
                tenant.updateCollectionActivation(true, tenant.isBankCollectionActive());
            } else {
                tenant.updateCollectionActivation(false, tenant.isBankCollectionActive());
            }
            setFlag(tenantId, ENABLED, body.enabled(), session.user().getId());
            audit.record(tenantId, session.user(), body.enabled() ? "Enabled Relworx collections" : "Disabled Relworx collections",
                    "provider_credentials", ID, request.getRemoteAddr());
            return response(tenant);
        });
    }

    String webhookUrl(String tenantId) {
        return callbackOrigin.replaceFirst("/+$", "") + WEBHOOK_PATH + "?tenantId=" + tenantId;
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiErrorResponse> handleSettingsError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(ApiErrorResponse.of(
                error.getStatusCode().value(), "RELWORX_SETTINGS_ERROR", error.getReason()));
    }

    private ResponseEntity<?> response(Tenant tenant) {
        String tenantId = tenant.getId();
        Map<String, String> current = relworx.settings(tenantId);
        return ResponseEntity.ok(ApiResponse.of(Map.of(
                "accountNumber", current.getOrDefault(ACCOUNT, ""),
                "apiKeyStored", supplied(current.get(API_KEY)),
                "webhookKeyStored", supplied(current.get(WEBHOOK_KEY)),
                "apiVerified", flag(current, API_VERIFIED),
                "webhookVerified", flag(current, WEBHOOK_VERIFIED),
                "enabled", flag(current, ENABLED) && tenant.mobileMoneyCollectionAvailable(),
                "webhookUrl", webhookUrl(tenantId))));
    }

    private ResponseEntity<?> requireAccess(String authorization,
            Function<AuthService.CurrentSession, ResponseEntity<?>> action) {
        AuthService.CurrentSession session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        var user = session.user();
        boolean platformManager = auth.isPlatform(user) && auth.hasPermission(user, "tenants:manage");
        return platformManager ? action.apply(session) : auth.permissionRequired("tenants:manage");
    }

    private Tenant lock(String id) {
        return tenants.lockById(id).orElseThrow(RelworxSaccoSettingsController::missing);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "SACCO not found.");
    }

    private void setFlag(String tenantId, String key, boolean value, String userId) {
        credentials.save(tenantId, ID, key, Boolean.toString(value), false, userId);
    }

    private void saveSecret(String tenantId, String key, String value, String userId) {
        if (!supplied(value)) return;
        String clean = value.strip();
        if (clean.length() > 1024 || clean.startsWith("enc:v1:") || clean.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Relworx credential format.");
        }
        credentials.save(tenantId, ID, key, clean, true, userId);
    }

    private static boolean supplied(String value) {
        return value != null && !value.isBlank();
    }

    record Setup(String accountNumber, String apiKey, String webhookAuthenticationKey) {}
    record Activation(boolean enabled) {}
}
