package com.methaltech.sacco.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.finance.TreasuryCashPostingService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class SaccoMemberDuesServiceTest {
    private static final String TENANT = "tenant-one";
    private static final int YEAR = LocalDate.now(ZoneId.of("Africa/Kampala")).getYear();

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SaccoSettingsService settings = mock(SaccoSettingsService.class);
    private final TenantService tenants = mock(TenantService.class);
    private final TreasuryCashPostingService treasury = mock(TreasuryCashPostingService.class);
    private final SaccoMemberDuesService service = new SaccoMemberDuesService(jdbc, settings, tenants, treasury);
    private final AtomicReference<List<SaccoMemberDuesService.Dues>> existing =
            new AtomicReference<>(List.of());
    private final Member member = new Member(
            "member-1", TENANT, "branch-main", "ONE-0001", "Member One", "individual",
            "+256700000001", "member@example.com", "", "CM123", "hash", "salt",
            "active", "verified", LocalDate.of(YEAR, 1, 1));
    private final User actor = mock(User.class);

    @BeforeEach
    @SuppressWarnings({"rawtypes", "unchecked"})
    void setUp() {
        when(actor.getId()).thenReturn("secretary-1");
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("UPDATE sacco_member_dues SET status = 'paid'")) return List.of("dues-1");
            return existing.get();
        });
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.contains("mobile_reference") ? "MM-001" : TENANT;
        });
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            Object[] arguments = invocation.getArguments();
            String id = String.valueOf(arguments[2]);
            BigDecimal amount = (BigDecimal) arguments[7];
            String method = String.valueOf(arguments[8]);
            String status = String.valueOf(arguments[9]);
            return new SaccoMemberDuesService.Dues(id, YEAR, "annual", amount, method, status,
                    "cash".equals(method) ? "RCT-ONE-DUES-001" : null,
                    "paid".equals(status) ? Instant.now() : null);
        });
        when(settings.memberDuesRates(TENANT)).thenReturn(List.of(new SaccoSettingsService.MemberDuesRate(
                YEAR, "annual", new BigDecimal("15000"), new BigDecimal("10000"))));
        TenantResponse tenant = mock(TenantResponse.class);
        when(tenant.abbreviation()).thenReturn("ONE");
        when(tenants.findById(TENANT)).thenReturn(Optional.of(tenant));
    }

    @Test
    void recordsCashDuesWithGeneratedReceiptAndTreasuryCollection() {
        SaccoMemberDuesService.Dues recorded = service.record(
                member, "cash", new BigDecimal("15000"), actor, "127.0.0.1");

        assertThat(recorded.status()).isEqualTo("paid");
        assertThat(recorded.receipt()).startsWith("RCT-");
        verify(treasury).recordCollection(eq(TENANT), eq("member-1"), eq(new BigDecimal("15000")),
                anyString(), eq("SACCO member dues " + YEAR), eq(actor), eq("127.0.0.1"));
    }

    @Test
    void recordsPendingMobileDuesAndSupportsProviderReconciliation() {
        SaccoMemberDuesService.Dues pending = service.record(member, "mobile_money", null, actor, "127.0.0.1");
        existing.set(List.of(pending));

        assertThat(pending.status()).isEqualTo("pending");
        assertThat(service.pendingMobileDues(member, pending.id())).isEqualTo(pending);
        assertThat(service.pendingMobileDues(member, "missing")).isNull();
        assertThat(service.mobileReference(pending.id())).isEqualTo("MM-001");
        service.setMobileReference(pending.id(), "MM-002");
        verify(jdbc).update("UPDATE sacco_member_dues SET mobile_reference = ? WHERE id = ?", "MM-002", pending.id());
        assertThat(service.postMobilePayment(member, "MM-002", pending.amount())).isEqualTo("dues-1");
    }

    @Test
    void rejectsDuplicateMissingZeroAndIncorrectCashDues() {
        existing.set(List.of(new SaccoMemberDuesService.Dues(
                "paid", YEAR, "annual", new BigDecimal("15000"), "cash", "paid", "RCT-1", Instant.now())));
        assertThatThrownBy(() -> service.record(member, "cash", new BigDecimal("15000"), actor, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already paid");

        existing.set(List.of());
        when(settings.memberDuesRates(TENANT)).thenReturn(List.of());
        assertThatThrownBy(() -> service.record(member, "cash", new BigDecimal("15000"), actor, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("set the dues rates");

        when(settings.memberDuesRates(TENANT)).thenReturn(List.of(new SaccoSettingsService.MemberDuesRate(
                YEAR, "annual", BigDecimal.ZERO, BigDecimal.ZERO)));
        assertThatThrownBy(() -> service.record(member, "cash", BigDecimal.ZERO, actor, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zero");

        when(settings.memberDuesRates(TENANT)).thenReturn(List.of(new SaccoSettingsService.MemberDuesRate(
                YEAR, "annual", new BigDecimal("15000"), new BigDecimal("10000"))));
        assertThatThrownBy(() -> service.record(member, "cash", new BigDecimal("10000"), actor, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must match");
    }

    @Test
    void blocksASecondPendingOneTimeDuesRequest() {
        existing.set(List.of(new SaccoMemberDuesService.Dues(
                "pending-once", YEAR - 1, "once", new BigDecimal("15000"),
                "mobile_money", "pending", null, null)));

        assertThatThrownBy(() -> service.record(member, "mobile_money", null, actor, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("one-time dues request");
    }
}
