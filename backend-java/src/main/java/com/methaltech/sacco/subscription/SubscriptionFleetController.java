package com.methaltech.sacco.subscription;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.identity.AuthService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class SubscriptionFleetController {
    private static final String VIEW_PERMISSION = "subscriptions:view";
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_SEARCH_LENGTH = 120;

    private final SubscriptionRepository subscriptions;
    private final SubscriptionPaymentRepository payments;
    private final PesapalPaymentOrderRepository orders;
    private final AuthService auth;

    @GetMapping("/api/v1/subscriptions/fleet")
    ResponseEntity<?> fleet(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "") String renewal,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!canViewFleet(session)) return auth.permissionRequired(VIEW_PERMISSION);
        if (!Set.of("", "expired", "expiring").contains(renewal)) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_FLEET_FILTER", "Choose a renewal filter."));
        }
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        var pageable = PageParams.toPageable(page, pageSize, Sort.unsorted());
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_FLEET_PAGE", "Choose a smaller subscription page number."));
        }
        var today = LocalDate.now();
        var result = subscriptions.findFleetPage(searchTerm(search), renewal, today, today.plusDays(30), pageable);
        var rows = result.map(entry -> new FleetRow(entry.getSaccoName(), entry.getSaccoCode(),
                SubscriptionResponse.from(entry.getSubscription())));
        return ResponseEntity.ok(PagedResponse.of(
                rows.getContent(), rows.getNumber(), rows.getSize(), rows.getTotalElements(), rows.getTotalPages()));
    }

    @GetMapping("/api/v1/subscriptions/fleet/summary")
    ResponseEntity<?> summary(@RequestHeader(name = "Authorization", required = false) String authorization) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!canViewFleet(session)) return auth.permissionRequired(VIEW_PERMISSION);
        var totals = subscriptions.fleetTotals(LocalDate.now());
        return ResponseEntity.ok(ApiResponse.of(new FleetSummary(
                totals.getAccounts(), totals.getOperating(), totals.getBalanceDue(), totals.getBillableMembers())));
    }

    @GetMapping("/api/v1/subscriptions/fleet/{tenantId}/payments")
    ResponseEntity<?> payments(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String tenantId, @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int page) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!canViewFleet(session)) return auth.permissionRequired(VIEW_PERMISSION);
        if (page < 0 || page > Integer.MAX_VALUE / DEFAULT_PAGE_SIZE) return invalidPage();
        var pageable = PageParams.toPageable(page, DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "receivedAt", "id"));
        var term = searchTerm(search);
        var result = term.isEmpty() ? payments.findByTenantId(tenantId, pageable)
                : payments.findByTenantIdAndExternalReferenceContainingIgnoreCase(tenantId, term, pageable);
        return ResponseEntity.ok(PagedResponse.of(result.map(SubscriptionPaymentResponse::from).getContent(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/api/v1/subscriptions/fleet/{tenantId}/orders")
    ResponseEntity<?> orders(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String tenantId, @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int page) {
        var session = auth.currentSession(authorization);
        if (session == null) return auth.authRequired();
        if (!canViewFleet(session)) return auth.permissionRequired(VIEW_PERMISSION);
        if (page < 0 || page > Integer.MAX_VALUE / DEFAULT_PAGE_SIZE) return invalidPage();
        var pageable = PageParams.toPageable(page, DEFAULT_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var term = searchTerm(search);
        var result = term.isEmpty() ? orders.findByTenantId(tenantId, pageable)
                : orders.findByTenantAndReference(tenantId, term, pageable);
        return ResponseEntity.ok(PagedResponse.of(result.map(FleetOrder::from).getContent(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()));
    }

    private String searchTerm(String search) {
        String term = search.strip().toLowerCase(Locale.ROOT);
        return term.substring(0, Math.min(term.length(), MAX_SEARCH_LENGTH));
    }

    private ResponseEntity<?> invalidPage() {
        return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                400, "INVALID_FLEET_PAGE", "Choose a valid page number."));
    }

    private boolean canViewFleet(AuthService.CurrentSession session) {
        return auth.isPlatform(session.user()) && auth.hasPermission(session.user(), VIEW_PERMISSION);
    }

    record FleetRow(String saccoName, String saccoCode, SubscriptionResponse subscription) {}

    record FleetSummary(long accounts, long operating, BigDecimal balanceDue, long billableMembers) {}

    record FleetOrder(String id, String merchantReference, String trackingId, String confirmationCode,
                      String status, BigDecimal amount, Instant createdAt, Instant completedAt) {
        static FleetOrder from(PesapalPaymentOrder order) {
            return new FleetOrder(order.getId(), order.getMerchantReference(), order.getOrderTrackingId(),
                    order.getConfirmationCode(), order.getStatus(), order.getAmount(), order.getCreatedAt(),
                    order.getCompletedAt());
        }
    }
}
