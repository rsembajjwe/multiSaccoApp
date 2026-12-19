package com.methaltech.sacco.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class LoanServicingControllerTest {
    private static final String TOKEN = "Bearer treasurer";
    private static final String LOAN_ID = "loan-1";

    private final LoanRepository loans = mock(LoanRepository.class);
    private final LoanServicingService servicing = mock(LoanServicingService.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final LoanServicingController controller =
            new LoanServicingController(loans, servicing, members, branches, auth, audit);
    private final User user = mock(User.class);
    private final Loan loan = mock(Loan.class);
    private final Member borrower = mock(Member.class);

    @BeforeEach
    void setUp() {
        when(auth.currentSession(TOKEN)).thenReturn(new AuthService.CurrentSession(null, user));
        when(user.getId()).thenReturn("user-1");
        when(user.getTenantId()).thenReturn("tenant-1");
        when(auth.hasPermission(user, "loans:view")).thenReturn(true);
        when(auth.hasPermission(user, "accounting:post")).thenReturn(true);
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(true);
        when(loans.findById(LOAN_ID)).thenReturn(Optional.of(loan));
        when(loan.getId()).thenReturn(LOAN_ID);
        when(loan.getTenantId()).thenReturn("tenant-1");
        when(loan.getMemberId()).thenReturn("member-1");
        when(members.findById("member-1")).thenReturn(Optional.of(borrower));
    }

    @Test
    void listsAndPostsPenaltyAndWriteOffRecords() {
        LoanPenaltyAssessment penalty = mock(LoanPenaltyAssessment.class);
        when(penalty.getId()).thenReturn("penalty-1");
        when(penalty.getAmount()).thenReturn(new BigDecimal("2500"));
        when(penalty.getRate()).thenReturn(new BigDecimal("5"));
        when(penalty.getReference()).thenReturn("PEN-001");
        when(penalty.getReason()).thenReturn("Late instalment");
        when(penalty.getAssessedByUserId()).thenReturn("user-1");
        when(penalty.getAssessedAt()).thenReturn(Instant.EPOCH);
        when(servicing.penalties(LOAN_ID)).thenReturn(List.of(penalty));
        when(servicing.assessPenalty(loan, "PEN-001", "Late instalment", "user-1")).thenReturn(penalty);

        LoanWriteOff writeOff = mock(LoanWriteOff.class);
        when(writeOff.getId()).thenReturn("writeoff-1");
        when(writeOff.getAmount()).thenReturn(new BigDecimal("10000"));
        when(writeOff.getResolutionReference()).thenReturn("RES-001");
        when(writeOff.getReason()).thenReturn("Approved loss");
        when(writeOff.getWrittenOffByUserId()).thenReturn("user-1");
        when(writeOff.getWrittenOffAt()).thenReturn(Instant.EPOCH);
        when(servicing.writeOffs(LOAN_ID)).thenReturn(List.of(writeOff));
        when(servicing.writeOff(loan, "RES-001", "Approved loss", "user-1")).thenReturn(writeOff);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.assessPenalty(TOKEN, LOAN_ID,
                new LoanServicingController.PenaltyRequest("PEN-001", "Late instalment"), request).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(controller.writeOffs(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.writeOff(TOKEN, LOAN_ID,
                new LoanServicingController.WriteOffRequest("RES-001", "Approved loss"), request).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        verify(audit).record("tenant-1", user, "Assessed loan penalty PEN-001",
                "loan_penalty", "penalty-1", "127.0.0.1");
        verify(audit).record("tenant-1", user, "Posted loan write-off RES-001",
                "loan_write_off", "writeoff-1", "127.0.0.1");
    }

    @Test
    void translatesServicingBusinessErrors() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(servicing.assessPenalty(eq(loan), any(), any(), eq("user-1")))
                .thenThrow(new LoanServicingException(409, "NO_OVERDUE_AMOUNT", "No overdue amount."));
        when(servicing.writeOff(eq(loan), any(), any(), eq("user-1")))
                .thenThrow(new LoanServicingException(409, "LOAN_ALREADY_CLOSED", "Loan is already closed."));

        ResponseEntity<?> penalty = controller.assessPenalty(TOKEN, LOAN_ID,
                new LoanServicingController.PenaltyRequest("PEN-002", "Late"), request);
        ResponseEntity<?> writeOff = controller.writeOff(TOKEN, LOAN_ID,
                new LoanServicingController.WriteOffRequest("RES-002", "Closed"), request);

        assertThat(penalty.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(writeOff.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        verifyNoInteractions(audit);
    }

    @Test
    void enforcesAuthenticationPermissionAndTenantIsolation() {
        when(auth.currentSession(null)).thenReturn(null);
        when(auth.authRequired()).thenReturn(ResponseEntity.status(401).build());
        assertThat(controller.penalties(null, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(auth.hasPermission(user, "loans:view")).thenReturn(false);
        when(auth.permissionRequired("loans:view")).thenReturn(ResponseEntity.status(403).build());
        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        when(auth.hasPermission(user, "loans:view")).thenReturn(true);
        when(loans.findById(LOAN_ID)).thenReturn(Optional.empty());
        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(loans.findById(LOAN_ID)).thenReturn(Optional.of(loan));
        when(loan.getTenantId()).thenReturn("tenant-2");
        when(auth.isPlatform(user)).thenReturn(false);
        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void rejectsMissingBorrowerAndOutOfBranchLoans() {
        when(members.findById("member-1")).thenReturn(Optional.empty());
        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(members.findById("member-1")).thenReturn(Optional.of(borrower));
        when(auth.hasPermission(user, "tenants:manage")).thenReturn(false);
        when(borrower.getBranchId()).thenReturn("branch-2");
        Branch assigned = mock(Branch.class);
        when(assigned.getId()).thenReturn("branch-1");
        when(branches.findByTenantIdAndManagerUserIdOrderByCodeAsc("tenant-1", "user-1"))
                .thenReturn(List.of(assigned));

        assertThat(controller.penalties(TOKEN, LOAN_ID).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
