package com.methaltech.sacco.subscription;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;

class SubscriptionFleetControllerTest {
    private final SubscriptionRepository repository = mock(SubscriptionRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final User user = mock(User.class);
    private final SubscriptionPaymentRepository payments = mock(SubscriptionPaymentRepository.class);
    private final PesapalPaymentOrderRepository orders = mock(PesapalPaymentOrderRepository.class);
    private final SubscriptionFleetController controller = new SubscriptionFleetController(repository, payments, orders, auth);

    @Test
    void fleetAndSummaryRequirePlatformPermission() {
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.hasPermission(user, "subscriptions:view")).thenReturn(true);
        when(auth.permissionRequired("subscriptions:view")).thenReturn(ResponseEntity.status(403).build());

        assertEquals(403, controller.fleet("staff", "", "", 0, 20).getStatusCode().value());
        assertEquals(403, controller.summary("staff").getStatusCode().value());
        assertEquals(403, controller.payments("staff", "other-sacco", "", 0).getStatusCode().value());
        assertEquals(403, controller.orders("staff", "other-sacco", "", 0).getStatusCode().value());
        verifyNoInteractions(repository, payments, orders);
    }

    @Test
    void capsPageSizeAndNormalizesTheSearchTerm() {
        when(auth.currentSession("platform")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.isPlatform(user)).thenReturn(true);
        when(auth.hasPermission(user, "subscriptions:view")).thenReturn(true);
        var boundedPage = PageRequest.of(1, 50);
        var today = LocalDate.now();
        when(repository.findFleetPage("inv-123", "", today, today.plusDays(30), boundedPage))
                .thenReturn(Page.empty(boundedPage));

        assertEquals(200, controller.fleet("platform", " INV-123 ", "", 1, 500).getStatusCode().value());
        assertEquals(400, controller.fleet("platform", "", "", Integer.MAX_VALUE, 50).getStatusCode().value());
        assertEquals(400, controller.fleet("platform", "", "unsupported", 0, 20).getStatusCode().value());
    }
}
