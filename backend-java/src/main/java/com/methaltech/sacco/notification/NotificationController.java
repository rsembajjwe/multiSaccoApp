package com.methaltech.sacco.notification;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.api.PageParams;
import com.methaltech.sacco.api.PagedResponse;
import com.methaltech.sacco.accounting.IntegrationJobRunHistoryService;
import com.methaltech.sacco.accounting.MobileMoneyProviderEvidence;
import com.methaltech.sacco.accounting.MobileMoneyProviderEvidenceService;
import com.methaltech.sacco.accounting.MobileMoneyReconciliationJob;
import com.methaltech.sacco.branch.BranchRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
class NotificationController {

    private final NotificationDeliveryRepository deliveryRepository;
    private final NotificationRepository notificationRepository;
    private final MemberRepository memberRepository;
    private final NotificationService notificationService;
    private final NotificationBroadcastDispatcher broadcastDispatcher;
    private final List<NotificationProvider> notificationProviders;
    private final MobileMoneyProviderEvidenceService mobileMoneyEvidenceService;
    private final IntegrationJobRunHistoryService integrationJobRunHistoryService;
    private final MobileMoneyReconciliationJob mobileMoneyReconciliationJob;
    private final AuthService authService;
    private final AuditService auditService;
    private final AfroSmsCreditService afroSmsCreditService;
    private final SmsWalletService smsWalletService;
    private final PlatformSmsBroadcastService platformSmsBroadcastService;
    private final SaccoSmsBroadcastService saccoSmsBroadcastService;
    private final SaccoSmsScheduleService saccoSmsScheduleService;
    private final BranchRepository branchRepository;

    @GetMapping("/deliveries")
    ResponseEntity<?> listDeliveries(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "sort", required = false) String sortBy,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access notification deliveries for another tenant."));
        }

        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;

        if (PageParams.requested(page, size)) {
            Sort sort = sortBy(platformAll, sortBy, direction, Map.of(
                    "tenantId", "tenantId",
                    "channel", "channel",
                    "provider", "provider",
                    "recipient", "recipient",
                    "status", "status",
                    "sentAt", "sentAt",
                    "createdAt", "createdAt"), "createdAt", Sort.Direction.DESC);
            Pageable pageable = PageParams.toPageable(page, size, sort);
            Page<NotificationDelivery> pageResult = platformAll
                    ? deliveryRepository.findAll(pageable)
                    : deliveryRepository.findByTenantId(tenantId, pageable);
            return ResponseEntity.ok(PagedResponse.of(
                    toDeliveryResponses(pageResult.getContent()),
                    pageResult.getNumber(), pageResult.getSize(), pageResult.getTotalElements(), pageResult.getTotalPages()));
        }

        var deliveries = platformAll
                ? deliveryRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : deliveryRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        return ResponseEntity.ok(ApiResponse.of(toDeliveryResponses(deliveries)));
    }

    private List<NotificationDeliveryResponse> toDeliveryResponses(List<NotificationDelivery> deliveries) {
        Map<String, Notification> notificationsById = notificationRepository.findAllById(deliveries.stream()
                        .map(NotificationDelivery::getNotificationId)
                        .toList()).stream()
                .collect(Collectors.toMap(Notification::getId, Function.identity()));
        return deliveries.stream()
                .map(delivery -> NotificationDeliveryResponse.from(delivery, notificationsById.get(delivery.getNotificationId())))
                .toList();
    }

    private Sort sortBy(boolean platformAll, String requestedSort, String requestedDirection, Map<String, String> allowed, String fallback, Sort.Direction fallbackDirection) {
        String property = allowed.getOrDefault(requestedSort == null ? "" : requestedSort.trim(), fallback);
        Sort.Direction resolvedDirection = requestedDirection == null || requestedDirection.isBlank()
                ? fallbackDirection
                : ("desc".equalsIgnoreCase(requestedDirection) ? Sort.Direction.DESC : Sort.Direction.ASC);
        Sort sort = Sort.by(resolvedDirection, property);
        return platformAll && !"tenantId".equals(property) ? Sort.by(Sort.Direction.ASC, "tenantId").and(sort) : sort;
    }

    @GetMapping("/provider-status")
    ResponseEntity<?> providerStatus(@RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }
        return ResponseEntity.ok(ApiResponse.of(notificationProviderStatuses()));
    }

    @GetMapping("/provider-evidence")
    ResponseEntity<?> providerEvidence(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access provider evidence for another SACCO."));
        }
        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        List<NotificationDelivery> deliveries = platformAll
                ? deliveryRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : deliveryRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        List<NotificationProviderStatusResponse> providerStatuses = notificationProviderStatuses();
        int failedDeliveries = countDeliveriesByStatus(deliveries, "failed");
        int sentDeliveries = countDeliveriesByStatus(deliveries, "sent");
        int readyProviders = countProviderStatuses(providerStatuses, "ready");
        int unavailableProviders = providerStatuses.size() - readyProviders;
        MobileMoneyProviderEvidence mobileMoney = mobileMoneyEvidenceService.build(tenantId, platformAll);
        String evidenceStatus = failedDeliveries == 0
                && unavailableProviders == 0
                && "ready".equalsIgnoreCase(mobileMoney.evidenceStatus())
                ? "ready"
                : "review";
        return ResponseEntity.ok(ApiResponse.of(new ProviderOperationalEvidence(
                deliveries.size(),
                failedDeliveries,
                sentDeliveries,
                readyProviders,
                unavailableProviders,
                providerStatuses,
                mobileMoney,
                evidenceStatus,
                Instant.now())));
    }

    private List<NotificationProviderStatusResponse> notificationProviderStatuses() {
        List<NotificationProviderStatusResponse> statuses = new ArrayList<>(notificationProviders.stream()
                .map(NotificationProvider::status)
                .toList());
        boolean hasAfroSmsCredit = statuses.stream()
                .anyMatch(status -> "sms".equalsIgnoreCase(status.channel())
                        && "afrosms".equalsIgnoreCase(status.provider())
                        && status.balance() != null);
        if (!hasAfroSmsCredit) {
            statuses.add(afroSmsCreditService.platformCreditStatus());
        }
        return statuses;
    }

    @GetMapping("/provider-job-runs")
    ResponseEntity<?> providerJobRuns(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "jobName", required = false) String jobName) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }
        return ResponseEntity.ok(ApiResponse.of(integrationJobRunHistoryService.latest(jobName)));
    }

    @PostMapping("/provider-job-runs/mobile-money-reconciliation")
    ResponseEntity<?> runMobileMoneyReconciliation(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:manage")) {
            return authService.permissionRequired("notifications:manage");
        }
        var summary = mobileMoneyReconciliationJob.reconcilePendingRequests();
        auditService.record(
                currentSession.user().getTenantId(),
                currentSession.user(),
                "Ran mobile-money reconciliation manually",
                "integration_job",
                "mobile_money_reconciliation",
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(summary));
    }

    @PatchMapping("/{notificationId}/acknowledge")
    ResponseEntity<?> acknowledge(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String notificationId,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }

        Notification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "NOTIFICATION_NOT_FOUND", "Notification was not found."));
        }
        if (!authService.isPlatform(currentSession.user()) && !notification.getTenantId().equals(currentSession.user().getTenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot acknowledge notifications for another SACCO."));
        }
        notification.markRead();
        Notification saved = notificationRepository.save(notification);
        auditService.record(
                saved.getTenantId(),
                currentSession.user(),
                "Acknowledged notification " + saved.getTitle(),
                "notification",
                saved.getId(),
                request.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.of(NotificationResponse.from(saved)));
    }

    @PatchMapping("/deliveries/{deliveryId}/retry")
    ResponseEntity<?> retryDelivery(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String deliveryId,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:manage")) {
            return authService.permissionRequired("notifications:manage");
        }

        NotificationDelivery delivery = deliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "NOTIFICATION_DELIVERY_NOT_FOUND", "Notification delivery was not found."));
        }
        if (!authService.isPlatform(currentSession.user()) && !delivery.getTenantId().equals(currentSession.user().getTenantId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot retry notification deliveries for another SACCO."));
        }
        if (!"failed".equalsIgnoreCase(delivery.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "DELIVERY_NOT_FAILED", "Only failed notification deliveries can be retried."));
        }

        Notification notification = notificationRepository.findById(delivery.getNotificationId()).orElse(null);
        NotificationDelivery retry = notificationService.retryDelivery(delivery, notification);
        auditService.record(
                retry.getTenantId(),
                currentSession.user(),
                "Retried notification delivery " + delivery.getId(),
                "notification_delivery",
                retry.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(NotificationDeliveryResponse.from(retry, notification)));
    }

    @PatchMapping("/acknowledge")
    ResponseEntity<?> acknowledgeBulk(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody BulkAcknowledgeRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }

        List<String> notificationIds = body == null || body.notificationIds() == null
                ? List.of()
                : body.notificationIds().stream()
                        .filter(id -> id != null && !id.isBlank())
                        .map(String::trim)
                        .distinct()
                        .toList();
        if (notificationIds.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "NOTIFICATION_IDS_REQUIRED", "Select at least one notification to acknowledge."));
        }

        List<Notification> notifications = notificationRepository.findAllById(notificationIds);
        List<Notification> allowed = notifications.stream()
                .filter(notification -> authService.isPlatform(currentSession.user()) || notification.getTenantId().equals(currentSession.user().getTenantId()))
                .toList();
        if (allowed.size() != notifications.size()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot acknowledge notifications for another SACCO."));
        }
        allowed.forEach(Notification::markRead);
        notificationRepository.saveAll(allowed);
        auditBulkAcknowledgement(currentSession, allowed, request);
        return ResponseEntity.ok(ApiResponse.of(new BulkAcknowledgeResponse(allowed.size())));
    }

    /**
     * The current staff member's personal notification inbox (notifications addressed to their user
     * id). Available to any authenticated staff member without the notifications:view permission,
     * since it only ever exposes their own notifications.
     */
    @GetMapping("/inbox")
    ResponseEntity<?> inbox(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        List<NotificationResponse> items = notificationRepository
                .findByUserIdOrderByCreatedAtDesc(currentSession.user().getId())
                .stream()
                .map(NotificationResponse::from)
                .toList();
        return ResponseEntity.ok(ApiResponse.of(items));
    }

    @PatchMapping("/inbox/{notificationId}/read")
    ResponseEntity<?> markInboxRead(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String notificationId) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        Notification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification == null || !currentSession.user().getId().equals(notification.getUserId())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "NOTIFICATION_NOT_FOUND", "Notification was not found."));
        }
        notification.markRead();
        Notification saved = notificationRepository.save(notification);
        return ResponseEntity.ok(ApiResponse.of(NotificationResponse.from(saved)));
    }

    @PostMapping("/inbox/read-all")
    ResponseEntity<?> markInboxAllRead(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        List<Notification> unread = notificationRepository
                .findByUserIdOrderByCreatedAtDesc(currentSession.user().getId())
                .stream()
                .filter(notification -> notification.getReadAt() == null)
                .toList();
        unread.forEach(Notification::markRead);
        notificationRepository.saveAll(unread);
        return ResponseEntity.ok(ApiResponse.of(new BulkAcknowledgeResponse(unread.size())));
    }

    private void auditBulkAcknowledgement(
            AuthService.CurrentSession currentSession,
            List<Notification> notifications,
            HttpServletRequest request) {
        if (notifications.isEmpty()) return;
        notifications.stream()
                .collect(Collectors.groupingBy(Notification::getTenantId))
                .forEach((tenantId, tenantNotifications) -> auditService.record(
                        tenantId,
                        currentSession.user(),
                        "Acknowledged " + tenantNotifications.size() + " notification alert(s)",
                        "notification",
                        tenantNotifications.size() == 1 ? tenantNotifications.get(0).getId() : "bulk_" + tenantNotifications.size(),
                        request.getRemoteAddr()));
    }

    @GetMapping("/messages")
    ResponseEntity<?> listMessages(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(name = "tenantId", required = false) String requestedTenantId,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:view")) {
            return authService.permissionRequired("notifications:view");
        }

        String tenantId = tenantScope(currentSession, requestedTenantId);
        if (tenantId == null && !authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_ACCESS_DENIED", "Cannot access messages for another SACCO."));
        }
        boolean platformAll = authService.isPlatform(currentSession.user()) && requestedTenantId == null;
        String categoryFilter = category == null || category.isBlank() || "all".equalsIgnoreCase(category) ? null : category.trim();
        String searchTerm = search == null || search.isBlank() ? null : search.trim().toLowerCase();

        // Opt-in pagination bounds the query so an established SACCO's message history is never loaded whole.
        if (PageParams.requested(page, size)) {
            Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");
            Pageable pageable = PageParams.toPageable(page, size, sort);
            Page<Notification> pageResult = platformAll
                    ? notificationRepository.findAll(pageable)
                    : notificationRepository.findByTenantId(tenantId, pageable);
            List<NotificationResponse> pageResponses = filterMessages(pageResult.getContent(), categoryFilter, searchTerm);
            return ResponseEntity.ok(PagedResponse.of(
                    pageResponses, pageResult.getNumber(), pageResult.getSize(), pageResult.getTotalElements(), pageResult.getTotalPages()));
        }

        List<Notification> messages = platformAll
                ? notificationRepository.findAllByOrderByTenantIdAscCreatedAtDesc()
                : notificationRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        return ResponseEntity.ok(ApiResponse.of(filterMessages(messages, categoryFilter, searchTerm)));
    }

    private List<NotificationResponse> filterMessages(List<Notification> messages, String categoryFilter, String searchTerm) {
        return messages.stream()
                .filter(notification -> categoryFilter == null || categoryFilter.equals(NotificationResponse.categoryFor(notification.getEventType())))
                .filter(notification -> searchTerm == null
                        || (notification.getTitle() != null && notification.getTitle().toLowerCase().contains(searchTerm))
                        || (notification.getBody() != null && notification.getBody().toLowerCase().contains(searchTerm)))
                .map(NotificationResponse::from)
                .toList();
    }

    @PostMapping("/messages/broadcast")
    ResponseEntity<?> broadcastMessage(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody BroadcastMessageRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.hasPermission(currentSession.user(), "notifications:manage")) {
            return authService.permissionRequired("notifications:manage");
        }

        String tenantId = tenantScope(currentSession, body == null ? null : body.tenantId());
        if (tenantId == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_REQUIRED", "Select a SACCO to send the message to."));
        }
        String title = body == null || body.title() == null ? "" : body.title().trim();
        String message = body == null || body.body() == null ? "" : body.body().trim();
        if (title.isBlank() || message.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "MESSAGE_CONTENT_REQUIRED", "A subject and message body are required."));
        }

        List<String> memberIds = body.memberIds() == null
                ? List.of()
                : body.memberIds().stream().filter(id -> id != null && !id.isBlank()).map(String::trim).distinct().toList();
        List<Member> recipients = memberIds.isEmpty()
                ? memberRepository.findByTenantIdOrderByMembershipNoAsc(tenantId)
                : memberRepository.findAllById(memberIds).stream()
                        .filter(member -> tenantId.equals(member.getTenantId()))
                        .toList();
        if (recipients.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "NO_RECIPIENTS", "No members were found to receive this message."));
        }

        int recipientCount = recipients.size();
        auditService.record(
                tenantId,
                currentSession.user(),
                "Queued SACCO message \"" + title + "\" to " + recipientCount + " member(s)",
                "notification",
                "broadcast_" + recipientCount,
                request.getRemoteAddr());
        // Fan-out runs off the request thread so a large SACCO cannot block or time out the call.
        broadcastDispatcher.dispatch(tenantId, recipients, title, message);
        return ResponseEntity.accepted()
                .body(ApiResponse.of(new BroadcastMessageResponse(recipientCount, title)));
    }

    @PostMapping("/messages/sms")
    ResponseEntity<?> sendSmsMessage(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody BroadcastMessageRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> smsAuthorization = smsAuthorization(currentSession);
        if (smsAuthorization != null) return smsAuthorization;

        String tenantId = tenantScope(currentSession, body == null ? null : body.tenantId());
        if (tenantId == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "TENANT_REQUIRED", "Select a SACCO to send the SMS to."));
        }
        String title = body == null || body.title() == null || body.title().isBlank()
                ? "SACCO message"
                : body.title().trim();
        String message = body == null || body.body() == null ? "" : body.body().trim();
        String mode = body == null || body.mode() == null || body.mode().isBlank()
                ? "custom"
                : body.mode().trim().toLowerCase();
        if (message.isBlank() && !"account_status".equals(mode)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "SMS_MESSAGE_REQUIRED", "Enter the SMS message to send."));
        }

        List<String> memberIds = body.memberIds() == null
                ? List.of()
                : body.memberIds().stream().filter(id -> id != null && !id.isBlank()).map(String::trim).distinct().toList();
        if (!Set.of("custom", "account_status").contains(mode)) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_SMS_MODE", "SMS mode must be custom or account_status."));
        }
        try {
            List<Instant> scheduledTimes = body.scheduledAtList() == null ? List.of() : body.scheduledAtList();
            if (!scheduledTimes.isEmpty()) {
                List<SaccoSmsSchedule> schedules = saccoSmsScheduleService.scheduleMany(
                        tenantId, title, message, mode, memberIds, scheduledTimes,
                        body.sendEmail(), currentSession.user().getId());
                auditService.record(
                        tenantId,
                        currentSession.user(),
                        "Scheduled message \"" + title + "\" for " + schedules.size() + " delivery time(s)",
                        "sacco_sms_schedule",
                        schedules.get(0).getId(),
                        request.getRemoteAddr());
                return ResponseEntity.accepted().body(ApiResponse.of(new SmsScheduleBatchResponse(
                        schedules.size(), schedules.stream().map(SaccoSmsScheduleResponse::from).toList())));
            }
            if (body.scheduledAt() != null) {
                SaccoSmsSchedule scheduled = saccoSmsScheduleService.schedule(
                        tenantId, title, message, mode, memberIds, body.scheduledAt(),
                        body.sendEmail(), currentSession.user().getId());
                auditService.record(
                        tenantId,
                        currentSession.user(),
                        "Scheduled SMS message \"" + title + "\" for " + scheduled.getScheduledAt(),
                        "sacco_sms_schedule",
                        scheduled.getId(),
                        request.getRemoteAddr());
                return ResponseEntity.accepted().body(ApiResponse.of(SaccoSmsScheduleResponse.from(scheduled)));
            }
            SaccoSmsBroadcastService.SendResult result = saccoSmsBroadcastService.send(
                    tenantId, memberIds, mode, title, message, body.sendEmail());
            auditService.record(
                    tenantId,
                    currentSession.user(),
                    "Sent SMS message \"" + title + "\" to " + result.recipients() + " member(s)",
                    "sms_wallet",
                    "broadcast_" + result.recipients(),
                    request.getRemoteAddr());
            return ResponseEntity.accepted()
                    .body(ApiResponse.of(new SmsBroadcastResponse(
                            result.recipients(), result.emailRecipients(), 0, result.creditsUsed(), result.smsBalance())));
        } catch (SaccoSmsScheduleService.InvalidScheduleTimeException ex) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_SMS_SCHEDULE_TIME", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "NO_SMS_RECIPIENTS", ex.getMessage()));
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "INSUFFICIENT_SMS_BALANCE", ex.getMessage()));
        }
    }

    @GetMapping("/sms-schedules")
    ResponseEntity<?> smsSchedules(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> smsAuthorization = smsAuthorization(currentSession);
        if (smsAuthorization != null) return smsAuthorization;
        String tenantId = currentSession.user().getTenantId();
        return ResponseEntity.ok(ApiResponse.of(saccoSmsScheduleService.list(tenantId).stream()
                .map(SaccoSmsScheduleResponse::from)
                .toList()));
    }

    @PatchMapping("/sms-schedules/{scheduleId}/cancel")
    ResponseEntity<?> cancelSmsSchedule(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable String scheduleId,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        ResponseEntity<?> smsAuthorization = smsAuthorization(currentSession);
        if (smsAuthorization != null) return smsAuthorization;
        try {
            SaccoSmsSchedule schedule = saccoSmsScheduleService.cancel(currentSession.user().getTenantId(), scheduleId);
            auditService.record(schedule.getTenantId(), currentSession.user(), "Cancelled scheduled SMS " + schedule.getTitle(),
                    "sacco_sms_schedule", schedule.getId(), request.getRemoteAddr());
            return ResponseEntity.ok(ApiResponse.of(SaccoSmsScheduleResponse.from(schedule)));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of(404, "SMS_SCHEDULE_NOT_FOUND", exception.getMessage()));
        } catch (IllegalStateException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiErrorResponse.of(409, "SMS_SCHEDULE_NOT_PENDING", exception.getMessage()));
        }
    }

    @PostMapping("/platform/sms-broadcast")
    ResponseEntity<?> sendPlatformSmsBroadcast(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody PlatformSmsBroadcastRequest body,
            HttpServletRequest request) {
        AuthService.CurrentSession currentSession = authService.currentSession(authorization);
        if (currentSession == null) return authService.authRequired();
        if (!authService.isPlatform(currentSession.user())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(403, "PLATFORM_ACCESS_REQUIRED", "Only platform staff can message SACCO leadership."));
        }
        if (!authService.hasPermission(currentSession.user(), "notifications:manage")) {
            return authService.permissionRequired("notifications:manage");
        }
        String title = body == null || body.title() == null || body.title().isBlank()
                ? "Tereka platform update"
                : body.title().trim();
        String message = body == null || body.body() == null ? "" : body.body().trim();
        if (message.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "SMS_MESSAGE_REQUIRED", "Enter the SMS message to send."));
        }
        try {
            PlatformSmsBroadcastService.PlatformSmsBroadcastResult result = platformSmsBroadcastService.send(
                    body.allSaccos(), body.tenantIds(), title, message);
            auditService.record(
                    "tenant_platform",
                    currentSession.user(),
                    "Sent platform SMS broadcast to " + result.saccosSelected() + " SACCO(s) and " + result.recipients() + " verified leader(s)",
                    "platform_sms_broadcast",
                    "broadcast_" + java.util.UUID.randomUUID(),
                    request.getRemoteAddr());
            return ResponseEntity.accepted().body(ApiResponse.of(result));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest()
                    .body(ApiErrorResponse.of(400, "INVALID_SACCO_SELECTION", exception.getMessage()));
        }
    }

    private String tenantScope(AuthService.CurrentSession currentSession, String requestedTenantId) {
        if (authService.isPlatform(currentSession.user()) && (requestedTenantId == null || requestedTenantId.isBlank())) {
            return null;
        }
        String tenantId = requestedTenantId == null || requestedTenantId.isBlank()
                ? currentSession.user().getTenantId()
                : requestedTenantId.trim();
        if (!authService.isPlatform(currentSession.user()) && !tenantId.equals(currentSession.user().getTenantId())) return null;
        return tenantId;
    }

    private ResponseEntity<?> smsAuthorization(AuthService.CurrentSession currentSession) {
        var user = currentSession.user();
        if (!authService.isSecretary(user)) {
            return authService.secretaryRequired();
        }
        if (!authService.hasPermission(user, "notifications:sms-manage")) {
            return authService.permissionRequired("notifications:sms-manage");
        }
        if (!authService.hasPermission(user, "tenants:manage")
                && !branchRepository.findByTenantIdAndManagerUserIdOrderByCodeAsc(user.getTenantId(), user.getId()).isEmpty()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiErrorResponse.of(
                    403, "BRANCH_ACCESS_DENIED", "SACCO-wide messages require a SACCO-wide Secretary account."));
        }
        return null;
    }

    private static int countDeliveriesByStatus(List<NotificationDelivery> deliveries, String status) {
        return (int) deliveries.stream()
                .filter(delivery -> delivery.getStatus() != null && delivery.getStatus().equalsIgnoreCase(status))
                .count();
    }

    private static int countProviderStatuses(List<NotificationProviderStatusResponse> statuses, String status) {
        return (int) statuses.stream()
                .filter(row -> row.status() != null && row.status().equalsIgnoreCase(status))
                .count();
    }

    record BulkAcknowledgeRequest(List<String> notificationIds) {
    }

    record BulkAcknowledgeResponse(int acknowledged) {
    }

    record BroadcastMessageRequest(
            String tenantId,
            String title,
            String body,
            List<String> memberIds,
            String mode,
            Instant scheduledAt,
            List<Instant> scheduledAtList,
            Boolean sendEmail) {
        BroadcastMessageRequest {
            sendEmail = Boolean.TRUE.equals(sendEmail);
        }

        BroadcastMessageRequest(String tenantId, String title, String body, List<String> memberIds,
                String mode, Instant scheduledAt) {
            this(tenantId, title, body, memberIds, mode, scheduledAt, List.of(), false);
        }

        BroadcastMessageRequest(String tenantId, String title, String body, List<String> memberIds) {
            this(tenantId, title, body, memberIds, "custom", null, List.of(), false);
        }
    }

    record BroadcastMessageResponse(int recipients, String title) {
    }

    record SmsBroadcastResponse(int recipients, int emailRecipients, int smsSegments, int smsCreditsUsed, int smsBalance) {
    }

    record SmsScheduleBatchResponse(int scheduleCount, List<SaccoSmsScheduleResponse> schedules) {
    }

    record SaccoSmsScheduleResponse(
            String id,
            String title,
            String body,
            String mode,
            Instant scheduledAt,
            String status,
            int estimatedCredits,
            int recipients,
            int creditsUsed,
            boolean emailEnabled,
            int emailRecipients,
            String failureReason,
            Instant createdAt,
            Instant sentAt) {
        static SaccoSmsScheduleResponse from(SaccoSmsSchedule schedule) {
            return new SaccoSmsScheduleResponse(
                    schedule.getId(), schedule.getTitle(), schedule.getBody(), schedule.getMessageMode(),
                    schedule.getScheduledAt(), schedule.getStatus(), schedule.getEstimatedCredits(),
                    schedule.getRecipients(), schedule.getCreditsUsed(), schedule.isEmailEnabled(),
                    schedule.getEmailRecipients(), schedule.getFailureReason(),
                    schedule.getCreatedAt(), schedule.getSentAt());
        }
    }

    record PlatformSmsBroadcastRequest(boolean allSaccos, List<String> tenantIds, String title, String body) {
    }
}
