package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

/**
 * Idempotent automation for media requests (A-BE6).
 * Promotes due scheduled requests to IN_PRODUCTION and sends one persisted reminder before start.
 */
@Service
public class MediaAutomationService {
    private static final Logger log = LoggerFactory.getLogger(MediaAutomationService.class);
    private static final int BATCH_LIMIT = 100;
    private static final Duration REMINDER_WINDOW = Duration.ofMinutes(30);
    static final Actor SYSTEM_ACTOR = new Actor("system@unipod.local", ApiUserRole.ADMINISTRATOR, Set.of());

    private final MediaRequestRepository requests;
    private final AuditService audit;
    private final ServiceRequestProgress progress;
    private final NotificationService notifications;
    private final Clock clock;

    public MediaAutomationService(
            MediaRequestRepository requests,
            AuditService audit,
            ServiceRequestProgress progress,
            NotificationService notifications,
            Clock clock) {
        this.requests = requests;
        this.audit = audit;
        this.progress = progress;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Promotes due SCHEDULED requests to IN_PRODUCTION. Safe to run repeatedly. */
    public int promoteDueScheduled() {
        Instant now = clock.instant();
        List<UUID> dueIds = requests.findDueScheduledIds(now);
        if (dueIds.isEmpty()) {
            return 0;
        }

        int promoted = 0;
        int limit = Math.min(dueIds.size(), BATCH_LIMIT);
        for (int i = 0; i < limit; i++) {
            try {
                if (promoteOne(dueIds.get(i), now)) {
                    promoted++;
                }
            } catch (Exception ex) {
                log.warn("Media automation skipped request {}: {}", dueIds.get(i), ex.getMessage());
            }
        }
        return promoted;
    }

    /** Sends one persisted reminder for requests starting soon. Safe to run repeatedly. */
    public int remindUpcoming() {
        Instant now = clock.instant();
        List<UUID> ids = requests.findReminderDueIds(now, now.plus(REMINDER_WINDOW));
        if (ids.isEmpty()) {
            return 0;
        }

        int reminded = 0;
        int limit = Math.min(ids.size(), BATCH_LIMIT);
        for (int i = 0; i < limit; i++) {
            try {
                if (remindOne(ids.get(i), now)) {
                    reminded++;
                }
            } catch (Exception ex) {
                log.warn("Media reminder skipped request {}: {}", ids.get(i), ex.getMessage());
            }
        }
        return reminded;
    }

    @Transactional
    public boolean promoteOne(UUID id, Instant now) {
        MediaRequest request = requests.findByIdForUpdate(id).orElse(null);
        if (request == null) {
            return false;
        }
        if (!"SCHEDULED".equals(request.getStatus())) {
            return false;
        }
        if (request.getScheduledAt() == null || request.getScheduledAt().isAfter(now)) {
            return false;
        }

        String before = request.getStatus();
        request.moveTo(MediaBoardStatus.IN_PRODUCTION, SYSTEM_ACTOR.email(), now);
        requests.saveAndFlush(request);

        audit.log(AuditEvent.changed(SYSTEM_ACTOR, "media_request.status_changed", "media_request", id,
                Map.of("status", before, "source", "automation"),
                Map.of("status", request.getStatus())));
        if (request.getBriefId() != null) {
            progress.advance(request.getBriefId(), SubmissionStage.IN_PROGRESS, SYSTEM_ACTOR.email());
        }
        return true;
    }

    @Transactional
    public boolean remindOne(UUID id, Instant now) {
        MediaRequest request = requests.findByIdForUpdate(id).orElse(null);
        if (request == null || !"SCHEDULED".equals(request.getStatus())) {
            return false;
        }
        Instant scheduledAt = request.getScheduledAt();
        if (scheduledAt == null || request.getReminderSentAt() != null) {
            return false;
        }
        if (!scheduledAt.isAfter(now) || scheduledAt.isAfter(now.plus(REMINDER_WINDOW))) {
            return false;
        }

        Set<String> recipients = new LinkedHashSet<>();
        if (isEmailIdentity(request.getSubmitterId())) {
            recipients.add(request.getSubmitterId());
        }
        if (isEmailIdentity(request.getAssignee())) {
            recipients.add(request.getAssignee());
        }

        request.markReminderSent(now);
        requests.saveAndFlush(request);

        if (recipients.isEmpty()) {
            return false;
        }

        notifications.publish(new NotificationEvent(
                NotificationType.MEDIA_SCHEDULE_REMINDER,
                recipients,
                "Media request starting soon: " + request.getCode(),
                "Scheduled media work starts at " + scheduledAt + ". Please be ready.",
                "media_request",
                request.getId()));
        return true;
    }

    private static boolean isEmailIdentity(String value) {
        return value != null && value.contains("@") && !value.isBlank();
    }
}
