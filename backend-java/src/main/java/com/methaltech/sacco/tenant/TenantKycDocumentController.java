package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.DocumentStorageException;
import com.methaltech.sacco.member.DocumentStorageObject;
import com.methaltech.sacco.member.DocumentStorageService;
import com.methaltech.sacco.notification.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/tenant-kyc-documents")
class TenantKycDocumentController {

    private static final long MAX_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> CONTENT_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png", "image/webp");

    private final TenantKycDocumentRepository documentRepository;
    private final TenantRepository tenantRepository;
    private final DocumentStorageService storageService;
    private final AuthService authService;
    private final AuditService auditService;
    private final SaccoKycReadinessService readinessService;
    private final NotificationService notificationService;

    TenantKycDocumentController(
            TenantKycDocumentRepository documentRepository,
            TenantRepository tenantRepository,
            DocumentStorageService storageService,
            AuthService authService,
            AuditService auditService,
            SaccoKycReadinessService readinessService,
            NotificationService notificationService) {
        this.documentRepository = documentRepository;
        this.tenantRepository = tenantRepository;
        this.storageService = storageService;
        this.authService = authService;
        this.auditService = auditService;
        this.readinessService = readinessService;
        this.notificationService = notificationService;
    }

    @GetMapping("/readiness")
    ResponseEntity<?> readiness(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!canRead(session)) return authService.permissionRequired("tenants:view or sacco-profile:manage");
        String tenantId = resolveTenant(session, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null || "tenant_platform".equals(tenantId)) {
            return notFound("TENANT_NOT_FOUND", "SACCO not found.");
        }
        SaccoKycReadinessService.Readiness readiness = readinessService.assess(tenant);
        return ResponseEntity.ok(ApiResponse.of(new ReadinessResponse(
                readiness.ready(), readiness.missingRequirements())));
    }

    @GetMapping
    ResponseEntity<?> list(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!canRead(session)) {
            return authService.permissionRequired("tenants:view or sacco-profile:manage");
        }
        String tenantId = resolveTenant(session, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        return ResponseEntity.ok(ApiResponse.of(documentRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)
                .stream().map(TenantKycDocumentResponse::from).toList()));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    ResponseEntity<?> upload(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam String documentType,
            @RequestParam(name = "certificateNumber", required = false) String certificateNumber,
            @RequestParam(name = "issuingAuthority", required = false) String issuingAuthority,
            @RequestParam(name = "issueDate", required = false) String issueDate,
            @RequestParam(name = "expiryDate", required = false) String expiryDate,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.hasPermission(session.user(), "tenants:manage")
                && !authService.hasPermission(session.user(), "sacco-profile:manage")) {
            return authService.permissionRequired("tenants:manage or sacco-profile:manage");
        }
        String tenantId = resolveTenant(session, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        if (!tenantRepository.existsById(tenantId) || "tenant_platform".equals(tenantId)) {
            return notFound("TENANT_NOT_FOUND", "SACCO not found.");
        }
        String normalizedType = documentType == null ? "" : documentType.trim().toLowerCase(Locale.ROOT);
        if (!SaccoKycReadinessService.ORGANIZATION_EVIDENCE_TYPES.contains(normalizedType)) {
            return badRequest("INVALID_KYC_DOCUMENT_TYPE", "Use registration_certificate, bylaws, or local_authority_letter.");
        }
        ResponseEntity<?> invalid = validate(file);
        if (invalid != null) return invalid;
        Metadata metadata;
        try {
            metadata = metadata(normalizedType, certificateNumber, issuingAuthority, issueDate, expiryDate);
        } catch (IllegalArgumentException exception) {
            return badRequest("INVALID_KYC_DOCUMENT_METADATA", exception.getMessage());
        }
        try {
            byte[] content = file.getBytes();
            if (!signatureMatches(file.getContentType(), content)) {
                return badRequest("KYC_DOCUMENT_SIGNATURE_INVALID", "The document content does not match its declared file type.");
            }
            String contentSha256 = sha256(content);
            if (documentRepository.existsByTenantIdAndDocumentTypeAndContentSha256(
                    tenantId, normalizedType, contentSha256)) {
                return conflict("DUPLICATE_KYC_DOCUMENT", "This document has already been submitted.");
            }
            String documentId = "tenant_kyc_document_" + UUID.randomUUID();
            String storageKey = storageService.storeTenantEvidence(
                    tenantId, "organization", documentId, file.getOriginalFilename(), file.getContentType(), content);
            TenantKycDocument document = new TenantKycDocument(
                    documentId, tenantId, normalizedType, storageKey, safeFilename(file.getOriginalFilename()),
                    file.getContentType(), session.user().getId(), metadata.certificateNumber(),
                    metadata.issuingAuthority(), metadata.issueDate(), metadata.expiryDate(), contentSha256);
            List<TenantKycDocument> previous = documentRepository
                    .findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(tenantId, normalizedType).stream()
                    .filter(candidate -> !"superseded".equals(candidate.getVerificationStatus()))
                    .toList();
            documentRepository.save(document);
            previous.forEach(candidate -> candidate.supersede(documentId));
            documentRepository.saveAll(previous);
            auditService.record(tenantId, session.user(), "Submitted " + normalizedType + " for platform KYC review",
                    "tenant_kyc_document", documentId, request.getRemoteAddr());
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(TenantKycDocumentResponse.from(document)));
        } catch (IOException | DocumentStorageException exception) {
            return badRequest("KYC_DOCUMENT_UPLOAD_FAILED", "The organization document could not be stored.");
        }
    }

    @GetMapping("/{documentId}/content")
    ResponseEntity<?> content(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @PathVariable String documentId) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!canRead(session)) {
            return authService.permissionRequired("tenants:view or sacco-profile:manage");
        }
        String tenantId = resolveTenant(session, requestedTenantId);
        if (tenantId == null) return tenantRequired();
        TenantKycDocument document = documentRepository.findByIdAndTenantId(documentId, tenantId).orElse(null);
        if (document == null) return notFound("KYC_DOCUMENT_NOT_FOUND", "Organization KYC document not found.");
        try {
            DocumentStorageObject stored = storageService.read(document.getStorageKey());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(stored.contentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + safeFilename(document.getOriginalName()) + "\"")
                    .body(stored.content());
        } catch (DocumentStorageException exception) {
            return notFound("KYC_DOCUMENT_FILE_MISSING", "The organization KYC file is missing from storage.");
        }
    }

    @PatchMapping("/{documentId}/verification")
    ResponseEntity<?> review(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam String tenantId,
            @PathVariable String documentId,
            @RequestBody ReviewRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession session = authService.currentSession(authorization);
        if (session == null) return authService.authRequired();
        if (!authService.isPlatform(session.user()) || !authService.hasPermission(session.user(), "tenants:manage")) {
            return authService.permissionRequired("tenants:manage");
        }
        TenantKycDocument document = documentRepository.findByIdAndTenantId(documentId, tenantId).orElse(null);
        if (document == null) return notFound("KYC_DOCUMENT_NOT_FOUND", "Organization KYC document not found.");
        if (!"pending_review".equals(document.getVerificationStatus())) {
            return conflict("KYC_DOCUMENT_ALREADY_DECIDED", "Only pending organization evidence can be reviewed.");
        }
        if (document.wasSubmittedBy(session.user().getId())) {
            return conflict("MAKER_CHECKER_REQUIRED", "The user who submitted organization evidence cannot review it.");
        }
        String status = body.status() == null ? "" : body.status().trim().toLowerCase(Locale.ROOT);
        if (!Set.of("verified", "rejected").contains(status)) {
            return badRequest("INVALID_KYC_DECISION", "Status must be verified or rejected.");
        }
        String reason = body.reason() == null ? "" : body.reason().trim();
        if ("rejected".equals(status) && reason.isBlank()) {
            return badRequest("KYC_REJECTION_REASON_REQUIRED", "A rejection reason is required.");
        }
        if ("verified".equals(status) && document.isExpired(LocalDate.now())) {
            return conflict("KYC_DOCUMENT_EXPIRED", "An expired organization document cannot be verified.");
        }
        try {
            storageService.read(document.getStorageKey());
        } catch (DocumentStorageException exception) {
            return conflict("KYC_DOCUMENT_FILE_MISSING", "The organization KYC file is missing from managed storage.");
        }
        document.review(status, truncate(reason, 500), session.user().getId());
        TenantKycDocument saved = documentRepository.save(document);
        auditService.record(tenantId, session.user(), "Reviewed organization evidence as " + status,
                "tenant_kyc_document", documentId, request.getRemoteAddr());
        authService.findUser(document.getSubmittedByUserId()).ifPresent(submitter ->
                notificationService.notifyStaffWorkflowAlert(
                        tenantId,
                        submitter.getId(),
                        submitter.getEmail(),
                        "organization_kyc_" + status,
                        "Organization KYC " + status,
                        "Your " + normalizedLabel(document.getDocumentType()) + " was " + status
                                + (reason.isBlank() ? "." : ": " + reason),
                        "tenant_kyc_document",
                        documentId));
        return ResponseEntity.ok(ApiResponse.of(TenantKycDocumentResponse.from(saved)));
    }

    private Metadata metadata(
            String documentType,
            String certificateNumber,
            String issuingAuthority,
            String issueDate,
            String expiryDate) {
        String number = trimToNull(certificateNumber);
        String authority = trimToNull(issuingAuthority);
        LocalDate issued = parseDate(issueDate, "Issue date");
        LocalDate expires = parseDate(expiryDate, "Expiry date");
        if (SaccoKycReadinessService.REGISTRATION_CERTIFICATE.equals(documentType)) {
            if (number == null) throw new IllegalArgumentException("Certificate number is required.");
            if (authority == null) throw new IllegalArgumentException("Issuing authority is required.");
            if (issued == null) throw new IllegalArgumentException("Issue date is required.");
        }
        if (issued != null && issued.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Issue date cannot be in the future.");
        }
        if (issued != null && expires != null && expires.isBefore(issued)) {
            throw new IllegalArgumentException("Expiry date cannot be before the issue date.");
        }
        if (expires != null && expires.isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Expired documents cannot be submitted.");
        }
        return new Metadata(number, authority, issued, expires);
    }

    private LocalDate parseDate(String value, String label) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(label + " must use YYYY-MM-DD.");
        }
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return truncate(value.trim(), 180);
    }

    private static String normalizedLabel(String value) {
        return value == null ? "organization document" : value.replace('_', ' ');
    }

    private String resolveTenant(AuthService.CurrentSession session, String requestedTenantId) {
        if (authService.isPlatform(session.user())) {
            return requestedTenantId == null || requestedTenantId.isBlank() ? null : requestedTenantId.trim();
        }
        return session.user().getTenantId();
    }

    private boolean canRead(AuthService.CurrentSession session) {
        return authService.hasPermission(session.user(), "tenants:view")
                || (!authService.isPlatform(session.user())
                && authService.hasPermission(session.user(), "sacco-profile:manage"));
    }

    private ResponseEntity<?> validate(MultipartFile file) {
        if (file == null || file.isEmpty()) return badRequest("KYC_DOCUMENT_REQUIRED", "Select an organization document.");
        if (file.getSize() > MAX_BYTES) return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ApiErrorResponse.of(413, "KYC_DOCUMENT_TOO_LARGE", "Organization documents must not exceed 10 MB."));
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        return CONTENT_TYPES.contains(type) ? null : badRequest("INVALID_KYC_DOCUMENT", "Upload a PDF, JPEG, PNG, or WebP document.");
    }

    private boolean signatureMatches(String contentType, byte[] content) {
        if (content == null) return false;
        if ("application/pdf".equals(contentType)) return content.length >= 5 && content[0] == '%' && content[1] == 'P' && content[2] == 'D' && content[3] == 'F' && content[4] == '-';
        if ("image/jpeg".equals(contentType)) return content.length >= 3 && (content[0] & 255) == 255 && (content[1] & 255) == 216 && (content[2] & 255) == 255;
        if ("image/png".equals(contentType)) return content.length >= 8 && (content[0] & 255) == 137 && content[1] == 'P' && content[2] == 'N' && content[3] == 'G';
        return "image/webp".equals(contentType) && content.length >= 12 && content[0] == 'R' && content[1] == 'I' && content[2] == 'F' && content[3] == 'F' && content[8] == 'W' && content[9] == 'E' && content[10] == 'B' && content[11] == 'P';
    }

    private static String safeFilename(String value) {
        String filename = value == null ? "organization-document" : value.replaceAll("[\\r\\n\\\"]", "").trim();
        return filename.isBlank() ? "organization-document" : filename;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private ResponseEntity<ApiErrorResponse> tenantRequired() { return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(403, "TENANT_REQUIRED", "Select a SACCO.")); }
    private ResponseEntity<ApiErrorResponse> notFound(String code, String message) { return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiErrorResponse.of(404, code, message)); }
    private ResponseEntity<ApiErrorResponse> badRequest(String code, String message) { return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, code, message)); }
    private ResponseEntity<ApiErrorResponse> conflict(String code, String message) { return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrorResponse.of(409, code, message)); }

    record ReviewRequest(String status, String reason) {
    }

    record Metadata(
            String certificateNumber,
            String issuingAuthority,
            LocalDate issueDate,
            LocalDate expiryDate) {
    }

    record ReadinessResponse(boolean ready, List<String> missingRequirements) {
    }
}
