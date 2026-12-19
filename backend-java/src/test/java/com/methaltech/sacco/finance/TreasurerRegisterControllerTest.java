package com.methaltech.sacco.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class TreasurerRegisterControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final User user = mock(User.class);
    private final TreasurerRegisterController controller = new TreasurerRegisterController(jdbc, auth, branches);

    @BeforeEach
    void session() {
        when(user.getTenantId()).thenReturn("tenant-hoim");
        when(user.getId()).thenReturn("staff-1");
        when(auth.currentSession("Bearer staff")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.isTreasurer(user)).thenReturn(true);
    }

    @Test
    void closingCashIncludesOpeningBalanceAndPeriodMovements() {
        var totals = new TreasurerRegisterController.CashTotals(
                new BigDecimal("10000.00"), new BigDecimal("5000.00"), new BigDecimal("3000.00"));
        assertThat(totals.getClosing()).isEqualByComparingTo("12000.00");
    }

    @Test
    void branchTreasurerCannotReadSaccoWideCashRegister() {
        when(auth.hasPermission(user, "accounting:view")).thenReturn(true);
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant-hoim", "staff-1")).thenReturn(List.of(branch));
        assertThat(controller.cashRegister("Bearer staff", query()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(jdbc);
    }

    @Test
    void transactionQueryKeepsBranchScopeAndUsesDatabasePagination() {
        when(auth.hasPermission(user, "transactions:view")).thenReturn(true);
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant-hoim", "staff-1")).thenReturn(List.of(branch));
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(21L);
        when(jdbc.query(anyString(), any(SqlParameterSource.class), org.mockito.ArgumentMatchers.<RowMapper<Object>>any()))
                .thenReturn(List.of());
        assertThat(controller.transactionRegister("Bearer staff", query()).getStatusCode()).isEqualTo(HttpStatus.OK);
        var sql = ArgumentCaptor.forClass(String.class);
        var arguments = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(sql.capture(), arguments.capture(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any());
        assertThat(sql.getValue()).contains("t.tenant_id = :tenant", "e.branch_id IN (:branches)",
                "e.channel = :channel", "e.type = :type", "LIMIT :limit OFFSET :offset");
        assertThat(arguments.getValue().getValue("tenant")).isEqualTo("tenant-hoim");
        assertThat(arguments.getValue().getValue("branches")).isEqualTo(List.of("branch-1"));
        assertThat(arguments.getValue().getValue("offset")).isEqualTo(20L);
        assertThat(arguments.getValue().getValue("reference")).isEqualTo("%hoim!_!%%");
    }

    private static TreasurerRegisterController.RegisterQuery query() {
        return new TreasurerRegisterController.RegisterQuery(LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31), "", "HOIM-0001", "HOIM_%", "development_contribution", "cash", 1, 20);
    }
}
