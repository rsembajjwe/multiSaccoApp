package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class DailyCashClosingControllerTest {
    private static final LocalDate DAY = LocalDate.now(java.time.ZoneId.of("Africa/Kampala")).minusDays(1);
    private static final DailyCashClosingService.Totals TOTALS = new DailyCashClosingService.Totals(
            new BigDecimal("500.00"), new BigDecimal("1000.00"), new BigDecimal("300.00"), 7);
    private final DailyCashClosingService service = mock(DailyCashClosingService.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final User user = mock(User.class);
    private final DailyCashClosingController controller = new DailyCashClosingController(service, auth, audit, branches);

    @BeforeEach
    void session() {
        when(user.getId()).thenReturn("officer");
        when(user.getTenantId()).thenReturn("tenant");
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant", "officer")).thenReturn(List.of());
        when(service.totals("tenant", DAY)).thenReturn(TOTALS);
    }

    @Test
    void computesExpectedCashAndRequiresAnExplanationForShortfall() {
        assertEquals(new BigDecimal("1200.00"), TOTALS.expected());
        when(auth.isTreasurer(user)).thenReturn(true);
        var request = new DailyCashClosingController.CountRequest(
                DAY, new BigDecimal("1190.00"), "", TOTALS.marker());
        assertEquals(400, controller.count("staff", request, new MockHttpServletRequest()).getStatusCode().value());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsStaleSnapshotAndSelfReview() {
        when(auth.isChairperson(user)).thenReturn(true);
        var closing = new DailyCashClosingService.Closing("closing", TOTALS.opening(), TOTALS.receipts(),
                TOTALS.payouts(), TOTALS.expected(), TOTALS.marker(), "", "officer", Instant.now(), null, null);
        when(service.latest("tenant", DAY)).thenReturn(closing);
        assertEquals(409, controller.review("staff", new DailyCashClosingController.ReviewRequest(DAY, "closing"),
                new MockHttpServletRequest()).getStatusCode().value());
        assertEquals(409, controller.review("staff", new DailyCashClosingController.ReviewRequest(DAY, "old"),
                new MockHttpServletRequest()).getStatusCode().value());
        verifyNoInteractions(audit);
    }
}
