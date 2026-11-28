package com.methaltech.sacco.finance;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fixed Savings, Shares and Welfare fund sources. SACCO-specific offerings are managed through the
 * financial-product API beneath one of these sources.
 */
@RestController
@RequestMapping("/api/v1/fund-types")
class FundTypeController {

    private static final Pattern NON_CODE_CHARACTERS = Pattern.compile("[^a-z0-9]+");

    private final FundTypeRepository fundTypeRepository;
    private final AuthService authService;
    private final AuditService auditService;
    private final FundTypeCodeRenameService codeRenameService;

    FundTypeController(
            FundTypeRepository fundTypeRepository,
            AuthService authService,
            AuditService auditService,
            FundTypeCodeRenameService codeRenameService) {
        this.fundTypeRepository = fundTypeRepository;
        this.authService = authService;
        this.auditService = auditService;
        this.codeRenameService = codeRenameService;
    }

    @GetMapping
    ResponseEntity<?> listFundTypes(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "fund-types:view")) {
            return authService.permissionRequired("fund-types:view");
        }
        List<FundType> fundTypes;
        if (authService.isPlatform(currentSession.user()) && (requestedTenantId == null || requestedTenantId.isBlank())) {
            fundTypes = fundTypeRepository.findAllByOrderByTenantIdAscDisplayOrderAscNameAsc();
        } else {
            String tenantId = tenantScope(currentSession, requestedTenantId);
            if (tenantId == null) return tenantAccessDenied();
            fundTypes = fundTypeRepository.findByTenantIdOrderByDisplayOrderAscNameAsc(tenantId);
        }
        return ResponseEntity.ok(ApiResponse.of(fundTypes.stream().map(FundTypeResponse::from).toList()));
    }

    @PostMapping
    ResponseEntity<?> createFundType(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody FundTypeRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "fund-types:manage")) {
            return authService.permissionRequired("fund-types:manage");
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(
                        409,
                        "FUND_SOURCES_FIXED",
                        "Savings, Shares and Welfare are fixed fund sources. Add a financial product under one of those sources instead."));
    }

    @PatchMapping("/{fundTypeId}")
    @Transactional
    ResponseEntity<?> updateFundType(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String fundTypeId,
            @Valid @RequestBody FundTypeRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "fund-types:manage")) {
            return authService.permissionRequired("fund-types:manage");
        }
        String tenantId = tenantScope(currentSession, body.tenantId());
        if (tenantId == null) return tenantAccessDenied();

        FundType fundType = fundTypeRepository.findByIdAndTenantId(fundTypeId, tenantId).orElse(null);
        if (fundType == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "FUND_TYPE_NOT_FOUND", "Fund type not found for this SACCO."));
        }
        // System funds may not be deactivated (they underpin core Savings/Shares/Welfare behaviour).
        boolean active = body.active() == null || body.active();
        if (fundType.isSystem() && !active) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SYSTEM_FUND_TYPE_LOCKED", "Built-in Savings, Shares and Welfare funds cannot be deactivated."));
        }
        String code = normalizeCode(body.code(), fundType.getCode());
        if (code == null) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_FUND_CODE", "Fund code must contain at least one letter or number."));
        }
        if (fundType.isSystem() && !fundType.getCode().equalsIgnoreCase(code)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SYSTEM_FUND_CODE_LOCKED", "Built-in Savings, Shares and Welfare fund codes cannot be changed."));
        }
        if (fundTypeRepository.existsByTenantIdAndCodeIgnoreCaseAndIdNot(tenantId, code, fundType.getId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "FUND_TYPE_EXISTS", "Another fund with that code already exists for this SACCO."));
        }
        String basis = fundType.isSystem()
                ? fundType.getBasis()
                : (body.basis() == null ? fundType.getBasis() : body.basis().trim().toLowerCase());
        if (!FundType.BASES.contains(basis)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_FUND_BASIS", "Fund basis must be savings, shares or welfare."));
        }

        String previousCode = fundType.getCode();
        codeRenameService.renameReferences(tenantId, previousCode, code);
        fundType.update(
                code,
                body.name().trim(),
                basis,
                trimOrNull(body.description()),
                active,
                body.displayOrder() == null ? fundType.getDisplayOrder() : body.displayOrder());
        FundType saved = fundTypeRepository.save(fundType);
        auditService.record(tenantId, currentSession.user(),
                "Updated fund type " + saved.getName() + " (" + previousCode + " -> " + saved.getCode() + ")",
                "fund_type", saved.getId(), request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(FundTypeResponse.from(saved)));
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user())) {
            return requestedTenantId == null || requestedTenantId.isBlank() ? null : requestedTenantId.trim();
        }
        if (requestedTenantId == null || requestedTenantId.isBlank()) return currentSession.user().getTenantId();
        return requestedTenantId.trim().equals(currentSession.user().getTenantId()) ? requestedTenantId.trim() : null;
    }

    private static String trimOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeCode(String requestedCode, String fundName) {
        String source = requestedCode == null || requestedCode.isBlank() ? fundName : requestedCode;
        String code = NON_CODE_CHARACTERS.matcher(source.trim().toLowerCase(Locale.ROOT)).replaceAll("_");
        code = code.replaceAll("^_+|_+$", "");
        if (code.endsWith("_fund") && code.length() > 5) code = code.substring(0, code.length() - 5);
        if (code.isBlank()) return null;
        if (Character.isDigit(code.charAt(0))) code = "fund_" + code;
        if (code.length() > 40) code = code.substring(0, 40).replaceAll("_+$", "");
        return code.isBlank() ? null : code;
    }

    private ResponseEntity<ApiErrorResponse> tenantAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access fund types for another tenant."));
    }

    record FundTypeRequest(
            String tenantId,
            String code,
            @NotBlank String name,
            String basis,
            String description,
            Boolean active,
            Integer displayOrder) {
    }
}
