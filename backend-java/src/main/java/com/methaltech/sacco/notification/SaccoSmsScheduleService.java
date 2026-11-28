package com.methaltech.sacco.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class SaccoSmsScheduleService {

    private static final long MINIMUM_LEAD_SECONDS = 60;
    private static final long MAXIMUM_LEAD_SECONDS = 366L * 24L * 60L * 60L;

    private final SaccoSmsScheduleRepository scheduleRepository;
    private final SaccoSmsBroadcastService broadcastService;

    SaccoSmsSchedule schedule(String tenantId, String title, String body, String mode, List<String> memberIds,
            Instant scheduledAt, boolean emailEnabled, String createdBy) {
        Instant now = Instant.now();
        if (scheduledAt == null || scheduledAt.isBefore(now.plusSeconds(MINIMUM_LEAD_SECONDS))) {
            throw new InvalidScheduleTimeException("Choose a sending time at least one minute in the future.");
        }
        if (scheduledAt.isAfter(now.plusSeconds(MAXIMUM_LEAD_SECONDS))) {
            throw new InvalidScheduleTimeException("Scheduled SMS messages cannot be more than 366 days ahead.");
        }
        SaccoSmsBroadcastService.Preview preview = broadcastService.preview(tenantId, memberIds, mode, body);
        if (preview.recipients().isEmpty()) throw new IllegalArgumentException("No members with phone numbers were found.");
        if (preview.requiredCredits() > preview.availableCredits()) {
            throw new IllegalStateException("Insufficient SMS balance. Required: " + preview.requiredCredits()
                    + ", available: " + preview.availableCredits() + ".");
        }
        return scheduleRepository.save(new SaccoSmsSchedule(
                "sms_schedule_" + UUID.randomUUID(), tenantId, title, body, mode,
                memberIds == null ? List.of() : memberIds, scheduledAt, preview.requiredCredits(), emailEnabled, createdBy));
    }

    SaccoSmsSchedule schedule(String tenantId, String title, String body, String mode, List<String> memberIds,
            Instant scheduledAt, String createdBy) {
        return schedule(tenantId, title, body, mode, memberIds, scheduledAt, false, createdBy);
    }

    @Transactional
    List<SaccoSmsSchedule> scheduleMany(String tenantId, String title, String body, String mode,
            List<String> memberIds, List<Instant> scheduledTimes, boolean emailEnabled, String createdBy) {
        List<Instant> times = scheduledTimes == null ? List.of() : scheduledTimes.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
        if (times.isEmpty()) throw new InvalidScheduleTimeException("Add at least one sending date and time.");
        if (times.size() > 50) throw new InvalidScheduleTimeException("A message can have at most 50 scheduled delivery times.");
        return times.stream()
                .map(time -> schedule(tenantId, title, body, mode, memberIds, time, emailEnabled, createdBy))
                .toList();
    }

    List<SaccoSmsSchedule> list(String tenantId) {
        return scheduleRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    SaccoSmsSchedule cancel(String tenantId, String scheduleId) {
        SaccoSmsSchedule schedule = scheduleRepository.findById(scheduleId)
                .filter(item -> tenantId.equals(item.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Scheduled SMS was not found."));
        if (!"scheduled".equals(schedule.getStatus())) throw new IllegalStateException("Only pending scheduled SMS can be cancelled.");
        schedule.cancel();
        return scheduleRepository.save(schedule);
    }

    @Scheduled(fixedDelayString = "${sacco.sms.schedule-poll-ms:30000}")
    @Transactional
    void sendDue() {
        scheduleRepository.findTop100ByStatusAndScheduledAtLessThanEqualOrderByScheduledAtAsc("scheduled", Instant.now())
                .forEach(this::sendClaimed);
    }

    private void sendClaimed(SaccoSmsSchedule schedule) {
        if (scheduleRepository.claim(schedule.getId(), Instant.now()) == 0) return;
        try {
            SaccoSmsBroadcastService.SendResult result = broadcastService.send(
                    schedule.getTenantId(), schedule.selectedMemberIds(), schedule.getMessageMode(),
                    schedule.getTitle(), schedule.getBody(), schedule.isEmailEnabled());
            schedule.sent(result);
        } catch (RuntimeException exception) {
            schedule.failed(exception.getMessage());
        }
        scheduleRepository.save(schedule);
    }

    static final class InvalidScheduleTimeException extends IllegalArgumentException {
        InvalidScheduleTimeException(String message) {
            super(message);
        }
    }
}
