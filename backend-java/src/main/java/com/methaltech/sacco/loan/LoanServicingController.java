package com.methaltech.sacco.loan;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.BranchRepository;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/loans/{loanId}/servicing")
@RequiredArgsConstructor
class LoanServicingController {
    private final LoanRepository loanRepository;
    private final LoanServicingService servicingService;
    private final MemberRepository memberRepository;
    private final BranchRepository branchRepository;
    private final AuthService authService;
    private final AuditService auditService;

    @GetMapping("/penalties")
    ResponseEntity<?> penalties(@RequestHeader(name = "Authorization", required = false) String authorization,
                                @PathVariable String loanId) {
        Context context = context(authorization, loanId, "loans:view");
        if (context.error() != null) return context.error();
        return ResponseEntity.ok(ApiResponse.of(servicingService.penalties(loanId).stream()
                .map(PenaltyResponse::from).toList()));
    }

    @PostMapping("/penalties")
    ResponseEntity<?> assessPenalty(@RequestHeader(name = "Authorization", required = false) String authorization,
                                    @PathVariable String loanId,
                                    @Valid @RequestBody PenaltyRequest body,
                                    HttpServletRequest request) {
        Context context = context(authorization, loanId, "accounting:post");
        if (context.error() != null) return context.error();
        try {
            LoanPenaltyAssessment assessment = servicingService.assessPenalty(
                    context.loan(), body.reference(), body.reason(), context.session().user().getId());
            auditService.record(context.loan().getTenantId(), context.session().user(),
                    "Assessed loan penalty " + assessment.getReference(), "loan_penalty", assessment.getId(), request.getRemoteAddr());
            return ResponseEntity.status(201).body(ApiResponse.of(PenaltyResponse.from(assessment)));
        } catch (LoanServicingException exception) {
            return error(exception);
        }
    }

    @GetMapping("/write-offs")
    ResponseEntity<?> writeOffs(@RequestHeader(name = "Authorization", required = false) String authorization,
                                @PathVariable String loanId) {
        Context context = context(authorization, loanId, "loans:view");
        if (context.error() != null) return context.error();
        return ResponseEntity.ok(ApiResponse.of(servicingService.writeOffs(loanId).stream()
                .map(WriteOffResponse::from).toList()));
    }

    @PostMapping("/write-offs")
    ResponseEntity<?> writeOff(@RequestHeader(name = "Authorization", required = false) String authorization,
                               @PathVariable String loanId,
                               @Valid @RequestBody WriteOffRequest body,
                               HttpServletRequest request) {
        Context context = context(authorization, loanId, "accounting:post");
        if (context.error() != null) return context.error();
        try {
            LoanWriteOff writeOff = servicingService.writeOff(
                    context.loan(), body.resolutionReference(), body.reason(), context.session().user().getId());
            auditService.record(context.loan().getTenantId(), context.session().user(),
                    "Posted loan write-off " + writeOff.getResolutionReference(), "loan_write_off", writeOff.getId(), request.getRemoteAddr());
            return ResponseEntity.status(201).body(ApiResponse.of(WriteOffResponse.from(writeOff)));
        } catch (LoanServicingException exception) {
            return error(exception);
        }
    }

    private Context context(String authorization, String loanId, String permission) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return new Context(null, null, authService.authRequired());
        if (!authService.hasPermission(session.user(), permission)) {
            return new Context(session, null, authService.permissionRequired(permission));
        }
        Loan loan = loanRepository.findById(loanId).orElse(null);
        if (loan == null) return new Context(session, null, notFound("LOAN_NOT_FOUND", "Loan not found."));
        if (!authService.isPlatform(session.user()) && !loan.getTenantId().equals(session.user().getTenantId())) {
            return new Context(session, loan, ResponseEntity.status(403)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot service another SACCO's loan.")));
        }
        Member borrower = memberRepository.findById(loan.getMemberId()).orElse(null);
        if (borrower == null) return new Context(session, loan, notFound("BORROWER_NOT_FOUND", "Borrower not found."));
        if (!authService.isPlatform(session.user()) && !authService.hasPermission(session.user(), "tenants:manage")) {
            List<String> branches = branchRepository
                    .findByTenantIdAndManagerUserIdOrderByCodeAsc(loan.getTenantId(), session.user().getId())
                    .stream().map(Branch::getId).toList();
            if (!branches.isEmpty() && !branches.contains(borrower.getBranchId())) {
                return new Context(session, loan, ResponseEntity.status(403)
                        .body(ApiErrorResponse.of(403, "BRANCH_ACCESS_DENIED", "Cannot service a loan outside assigned branches.")));
            }
        }
        return new Context(session, loan, null);
    }

    private ResponseEntity<?> error(LoanServicingException exception) {
        return ResponseEntity.status(exception.status())
                .body(ApiErrorResponse.of(exception.status(), exception.code(), exception.getMessage()));
    }

    private ResponseEntity<?> notFound(String code, String message) {
        return ResponseEntity.status(404).body(ApiErrorResponse.of(404, code, message));
    }

    record PenaltyRequest(@NotBlank @Size(max = 120) String reference,
                          @NotBlank @Size(max = 500) String reason) {}
    record WriteOffRequest(@NotBlank @Size(max = 160) String resolutionReference,
                           @NotBlank @Size(max = 500) String reason) {}
    record PenaltyResponse(String id, BigDecimal amount, BigDecimal rate, String reference, String reason,
                           String assessedByUserId, Instant assessedAt) {
        static PenaltyResponse from(LoanPenaltyAssessment item) {
            return new PenaltyResponse(item.getId(), item.getAmount(), item.getRate(), item.getReference(), item.getReason(),
                    item.getAssessedByUserId(), item.getAssessedAt());
        }
    }
    record WriteOffResponse(String id, BigDecimal amount, String resolutionReference, String reason,
                            String writtenOffByUserId, Instant writtenOffAt) {
        static WriteOffResponse from(LoanWriteOff item) {
            return new WriteOffResponse(item.getId(), item.getAmount(), item.getResolutionReference(), item.getReason(),
                    item.getWrittenOffByUserId(), item.getWrittenOffAt());
        }
    }
    private record Context(AuthService.CurrentSession session, Loan loan, ResponseEntity<?> error) {}
}
