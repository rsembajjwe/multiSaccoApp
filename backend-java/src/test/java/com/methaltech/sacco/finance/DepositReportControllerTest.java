package com.methaltech.sacco.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class DepositReportControllerTest {
    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 1, 31);

    private final DepositReportService reports = mock(DepositReportService.class);
    private final AuthService auth = mock(AuthService.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final DepositReportController controller = new DepositReportController(reports, auth, branches);
    private final User user = mock(User.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession("token")).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getId()).thenReturn("staff-1");
        when(user.getTenantId()).thenReturn("tenant-1");
        when(auth.hasPermission(user, "reports:view")).thenReturn(true);
        when(auth.permissionRequired(anyString())).thenReturn(ResponseEntity.status(403).build());
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
    }

    @Test
    void proprietorCanReadDepositChannelAndPlatformReports() {
        when(auth.isPlatform(user)).thenReturn(true);
        var channels = new DepositReportService.DepositChannelsReport(List.of(), List.of(), List.of(), 0, 0, 20);
        var revenue = new DepositReportService.PlatformRevenueReport(FROM, TO, BigDecimal.ZERO, List.of());
        when(reports.depositChannels(FROM, TO, "tenant-1", "shares:ordinary", 0)).thenReturn(channels);
        when(reports.platformFundDeposits(FROM, TO)).thenReturn(List.of());
        when(reports.platformRevenue(FROM, TO)).thenReturn(revenue);

        assertThat(controller.depositChannels("token", FROM, TO, "tenant-1", "shares:ordinary", 0)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.platformFundDeposits("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.platformRevenue("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.OK);

        verify(reports).depositChannels(FROM, TO, "tenant-1", "shares:ordinary", 0);
        verify(reports).platformFundDeposits(FROM, TO);
        verify(reports).platformRevenue(FROM, TO);
    }

    @Test
    void depositChannelFiltersRejectInvalidRangesAndNonPlatformAccounts() {
        when(auth.isPlatform(user)).thenReturn(true);
        assertThat(controller.depositChannels("token", TO, FROM, "", "", 0).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.depositChannels("token", FROM, FROM.plusDays(366), "", "", 0).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.depositChannels("token", FROM, TO, "", "", -1).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(auth.isPlatform(user)).thenReturn(false);
        assertThat(controller.depositChannels("token", FROM, TO, "", "", 0).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void saccoFundReportHonoursBranchScopeAndPeriodErrors() {
        when(auth.isPlatform(user)).thenReturn(false);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(false);
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant-1", "staff-1"))
                .thenReturn(List.of(branch));
        var result = new DepositReportService.FundDepositReport(
                "tenant-1", FROM, TO, BigDecimal.ZERO, List.of());
        when(reports.fundDeposits("tenant-1", List.of("branch-1"), FROM, TO)).thenReturn(result);

        assertThat(controller.fundDeposits("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(reports).fundDeposits("tenant-1", List.of("branch-1"), FROM, TO);

        when(reports.fundDeposits(anyString(), anyList(), any(), any()))
                .thenThrow(new IllegalArgumentException("Report start date cannot be after the end date."));
        assertThat(controller.fundDeposits("token", TO, FROM).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void reportGuardsRejectMissingPermissionAndWrongAccountType() {
        when(auth.currentSession(null)).thenReturn(null);
        assertThat(controller.fundDeposits(null, FROM, TO).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.platformRevenue(null, FROM, TO).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.hasPermission(user, "reports:view")).thenReturn(false);
        when(auth.hasPermission(user, "subscriptions:view")).thenReturn(false);
        assertThat(controller.fundDeposits("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.hasPermission(user, "reports:view")).thenReturn(true);
        when(auth.isPlatform(user)).thenReturn(true);
        assertThat(controller.fundDeposits("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.isPlatform(user)).thenReturn(false);
        assertThat(controller.platformFundDeposits("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.isPlatform(user)).thenReturn(true);
        when(auth.hasPermission(user, "reports:view")).thenReturn(false);
        assertThat(controller.platformRevenue("token", FROM, TO).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void platformReportPeriodErrorsBecomeBadRequests() {
        when(auth.isPlatform(user)).thenReturn(true);
        when(reports.platformFundDeposits(any(), any())).thenThrow(new IllegalArgumentException("Invalid period"));
        when(reports.platformRevenue(any(), any())).thenThrow(new IllegalArgumentException("Invalid period"));

        assertThat(controller.platformFundDeposits("token", TO, FROM).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.platformRevenue("token", TO, FROM).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
