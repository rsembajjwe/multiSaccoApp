package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.RequestMethod;
import tools.jackson.databind.JsonNode;

@RestController
class PesapalPaymentController {

    private static final Logger LOGGER = LoggerFactory.getLogger(PesapalPaymentController.class);

    private final PesapalSubscriptionPaymentService paymentService;
    private final SubscriptionRepository subscriptionRepository;
    private final AuthService authService;
    private final PesapalMemberPurchaseService memberPurchases;

    PesapalPaymentController(
            PesapalSubscriptionPaymentService paymentService,
            SubscriptionRepository subscriptionRepository,
            AuthService authService,
            PesapalMemberPurchaseService memberPurchases) {
        this.paymentService = paymentService;
        this.subscriptionRepository = subscriptionRepository;
        this.authService = authService;
        this.memberPurchases = memberPurchases;
    }

    @PostMapping("/api/v1/subscriptions/{subscriptionId}/pesapal-checkout")
    ResponseEntity<?> checkout(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable String subscriptionId,
            @RequestBody(required = false) PesapalSubscriptionPaymentService.CheckoutRequest body) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "subscriptions:manage")) {
            return authService.permissionRequired("subscriptions:manage");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "IDEMPOTENCY_KEY_REQUIRED", "An Idempotency-Key is required for Pesapal checkout."));
        }
        Subscription subscription = subscriptionRepository.findById(subscriptionId).orElse(null);
        if (subscription == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SUBSCRIPTION_NOT_FOUND", "Subscription not found."));
        }
        if (!authService.isPlatform(session.user())
                && !subscription.getTenantId().equals(session.user().getTenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot pay another SACCO's subscription."));
        }
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(paymentService.createCheckout(
                    subscription,
                    body,
                    idempotencyKey.trim(),
                    session.user())));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "PESAPAL_CHECKOUT_INVALID", exception.getMessage()));
        } catch (IllegalStateException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "PESAPAL_NOT_READY", exception.getMessage()));
        } catch (PesapalGatewayException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PESAPAL_UNAVAILABLE", exception.getMessage()));
        }
    }

    @GetMapping("/api/v1/pesapal-orders/{orderId}")
    ResponseEntity<?> order(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String orderId) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "subscriptions:view")) {
            return authService.permissionRequired("subscriptions:view");
        }
        try {
            return ResponseEntity.ok(ApiResponse.of(
                    paymentService.refresh(orderId, session.user(), authService.isPlatform(session.user()))));
        } catch (SecurityException exception) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", exception.getMessage()));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "PESAPAL_ORDER_NOT_FOUND", exception.getMessage()));
        } catch (PesapalGatewayException exception) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(ApiErrorResponse.of(502, "PESAPAL_UNAVAILABLE", exception.getMessage()));
        }
    }

    @RequestMapping(
            value = "/api/v1/integrations/pesapal/ipn",
            method = {RequestMethod.GET, RequestMethod.POST})
    ResponseEntity<?> ipn(
            @RequestParam(name = "OrderNotificationType", required = false) String queryNotificationType,
            @RequestParam(name = "OrderTrackingId", required = false) String queryTrackingId,
            @RequestParam(name = "OrderMerchantReference", required = false) String queryMerchantReference,
            @RequestBody(required = false) JsonNode body) {
        String notificationType = first(queryNotificationType, json(body, "OrderNotificationType"));
        String trackingId = first(queryTrackingId, json(body, "OrderTrackingId"));
        String merchantReference = first(queryMerchantReference, json(body, "OrderMerchantReference"));
        if (notificationType.isBlank() || trackingId.isBlank() || merchantReference.isBlank()) {
            return ResponseEntity.badRequest().body(new PesapalSubscriptionPaymentService.IpnResult(
                    notificationType, trackingId, merchantReference, 500));
        }
        try {
            if (merchantReference.startsWith("TPM-")) {
                memberPurchases.processIpn(trackingId, merchantReference);
                return ResponseEntity.ok(new PesapalSubscriptionPaymentService.IpnResult(
                        notificationType, trackingId, merchantReference, 200));
            }
            return ResponseEntity.ok(paymentService.processIpn(notificationType, trackingId, merchantReference));
        } catch (RuntimeException exception) {
            LOGGER.warn("Pesapal IPN processing failed for merchant reference {}", merchantReference, exception);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                    new PesapalSubscriptionPaymentService.IpnResult(
                            notificationType, trackingId, merchantReference, 500));
        }
    }

    private String json(JsonNode body, String key) {
        if (body == null || body.get(key) == null) return "";
        return body.get(key).asText("").trim();
    }

    private String first(String first, String second) {
        return first != null && !first.isBlank() ? first.trim() : second == null ? "" : second.trim();
    }
}
