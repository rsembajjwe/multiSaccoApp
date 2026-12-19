package com.methaltech.sacco.subscription;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class PlatformPaymentMethodsControllerTest {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 9);
    private final AuthService auth = mock(AuthService.class);
    private final User user = mock(User.class);

    @Test
    void reportsPostedReceiptsOnceAndKeepsUncollectedAttemptsOutOfTotals() {
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var jdbc = new NamedParameterJdbcTemplate(database);
            var sql = jdbc.getJdbcTemplate();
            sql.execute("CREATE TABLE tenants (id varchar, name varchar, abbreviation varchar)");
            sql.execute("""
                    CREATE TABLE subscription_payments (id varchar, tenant_id varchar, amount decimal,
                    external_reference varchar, channel varchar, received_at timestamp with time zone)
                    """);
            sql.execute("""
                    CREATE TABLE pesapal_payment_orders (id varchar, tenant_id varchar, amount decimal,
                    merchant_reference varchar, payment_method varchar, created_at timestamp with time zone,
                    status varchar, currency varchar, confirmation_code varchar, order_tracking_id varchar)
                    """);
            sql.execute("""
                    CREATE TABLE pesapal_member_purchase_orders (id varchar, tenant_id varchar, amount decimal,
                    merchant_reference varchar, payment_method varchar, created_at timestamp with time zone,
                    updated_at timestamp with time zone, completed_at timestamp with time zone, status varchar,
                    currency varchar, confirmation_code varchar, order_tracking_id varchar, purchase_type varchar)
                    """);
            sql.execute("""
                    CREATE TABLE sms_wallet_ledger (id varchar, tenant_id varchar, amount decimal,
                    reference varchar, direction varchar, description varchar, created_at timestamp with time zone)
                    """);
            sql.execute("""
                    CREATE TABLE member_sms_wallet_ledger (id varchar, tenant_id varchar, amount decimal,
                    reference varchar, direction varchar, description varchar, created_at timestamp)
                    """);
            sql.execute("""
                    CREATE TABLE mobile_money_callbacks (id varchar, tenant_id varchar, amount decimal,
                    external_reference varchar, purpose varchar, status varchar, provider varchar,
                    received_at timestamp with time zone)
                    """);
            sql.execute("""
                    CREATE TABLE mobile_money_payment_requests (id varchar, tenant_id varchar, amount decimal,
                    external_reference varchar, purpose varchar, status varchar, provider varchar,
                    provider_reference varchar, currency_code varchar, requested_at timestamp with time zone)
                    """);
            sql.update("INSERT INTO tenants VALUES ('hoim', 'Test SACCO', 'HOIM'), ('other', 'Other SACCO', 'OTH')");
            sql.update("""
                    INSERT INTO subscription_payments VALUES
                    ('1', 'hoim', 5000, 'CASH-1', 'cash', '2026-12-08 21:00:00+00'),
                    ('2', 'hoim', 15000, 'PS-1', 'pesapal:mtn mobile money', '2026-12-09 10:00:00+00'),
                    ('3', 'other', 8000, 'CASH-2', 'cash', '2026-12-09 10:00:00+00'),
                    ('4', 'hoim', 9000, 'CASH-3', 'cash', '2026-12-09 21:00:00+00')
                    """);
            sql.update("""
                    INSERT INTO pesapal_payment_orders VALUES
                    ('5', 'hoim', 15000, 'PS-1', 'MTN Mobile Money', '2026-12-09 09:00:00+00', 'completed', 'UGX', 'MTN-1', 'TRACK-1'),
                    ('6', 'hoim', 4000, 'PS-2', null, '2026-12-09 10:00:00+00', 'pending', 'UGX', null, 'TRACK-2')
                    """);
            sql.update("""
                    INSERT INTO mobile_money_callbacks VALUES
                    ('7', 'hoim', 6000, 'D-1', 'savings_deposit', 'posted', 'relworx', '2026-12-09 11:00:00+00')
                    """);

            when(auth.currentSession("Bearer admin")).thenReturn(new AuthService.CurrentSession(null, user));
            when(auth.isPlatform(user)).thenReturn(true);
            when(auth.hasPermission(user, "subscriptions:view")).thenReturn(true);
            var controller = new PlatformPaymentMethodsController(auth, jdbc);
            var report = payload(controller.report("Bearer admin", DATE, DATE, "hoim", false, 0));
            assertEquals(2, report.totalRows());
            assertEquals("CASH-1", report.rows().get(1).reference());
            assertEquals("mobile_money", report.rows().get(0).method());
            assertEquals("MTN-1", report.rows().get(0).providerReference());
            assertEquals(0, new BigDecimal("20000").compareTo(report.totals().stream()
                    .filter(PlatformPaymentMethodsController.Total::collected)
                    .map(PlatformPaymentMethodsController.Total::amount).reduce(BigDecimal.ZERO, BigDecimal::add)));
            var attempts = payload(controller.report("Bearer admin", DATE, DATE, "hoim", true, 0));
            assertEquals(1, attempts.totalRows());
            assertEquals("PS-2", attempts.rows().get(0).reference());
            assertEquals("other", attempts.rows().get(0).method());
        } finally {
            database.shutdown();
        }
    }

    @Test
    void rejectsNonPlatformSessionsAndInvalidDateRangesWithoutQueryingTheDatabase() {
        var controller = new PlatformPaymentMethodsController(auth, null);
        when(auth.currentSession("Bearer user")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.permissionRequired("subscriptions:view")).thenReturn(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
        assertEquals(HttpStatus.FORBIDDEN, controller.report("Bearer user", DATE, DATE, "", false, 0).getStatusCode());

        when(auth.isPlatform(user)).thenReturn(true);
        when(auth.hasPermission(user, "subscriptions:view")).thenReturn(true);
        assertEquals(HttpStatus.BAD_REQUEST,
                controller.report("Bearer user", DATE, DATE.minusDays(1), "", false, 0).getStatusCode());
    }

    private PlatformPaymentMethodsController.Report payload(ResponseEntity<?> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return (PlatformPaymentMethodsController.Report) ((ApiResponse<?>) response.getBody()).data();
    }
}
