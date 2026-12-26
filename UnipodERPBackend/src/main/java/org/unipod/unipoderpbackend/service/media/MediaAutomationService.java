package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;

/**
 * Idempotent automation for media requests (A-BE6).
 * Promotes due scheduled requests to IN_PRODUCTION and sends one persisted reminder before start.
 */
@Service
public class MediaAutomationService {
    private static final Logger log = LoggerFactory.getLogger(MediaAutomationService.class);
    private static final Limit BATCH = Limit.of(100);
    private static final Duration REMINDER_WINDOW = Duration.ofMinutes(30);
    static final Actor SYSTEM_ACTOR = new Actor("system@unipod.local", ApiUserRole.ADMINISTRATOR, Set.of());

    private final MediaRequestRepository requests;
    private final AuditService audit;
    private final ServiceRequestProgress progress;
    private final StandardNotifications notifications;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public MediaAutomationService(
            MediaRequestRepository requests,
            AuditService audit,
            ServiceRequestProgress progress,
            StandardNotifications notifications,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.requests = requests;
        this.audit = audit;
        this.progress = progress;
        this.notifications = notifications;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Promotes due SCHEDULED requests to IN_PRODUCTION. Safe to run repeatedly. */
    public int promoteDueScheduled() {
        Instant now = clock.instant();
        int promoted = 0;
        for (UUID id : requests.findDueScheduledIds(now, BATCH)) {
            try {
                if (Boolean.TRUE.equals(transaction.execute(status -> promoteOne(id, now)))) {
                    promoted++;
                }
            } catch (Exception ex) {
                log.warn("Media automation skipped request {}: {}", id, ex.getMessage());
            }
        }
        return promoted;
    }

    /** Sends one persisted reminder for requests starting soon. Safe to run repeatedly. */
    public int remindUpcoming() {
        Instant now = clock.instant();
        int reminded = 0;
        for (UUID id : requests.findReminderDueIds(now, now.plus(REMINDER_WINDOW), BATCH)) {
            try {
                if (Boolean.TRUE.equals(transaction.execute(status -> remindOne(id, now)))) {
                    reminded++;
                }
            } catch (Exception ex) {
                log.warn("Media reminder skipped request {}: {}", id, ex.getMessage());
            }
        }
        return reminded;
    }

    /** Runs inside the transaction the sweep opens for each request (a self-call would bypass @Transactional). */
    boolean promoteOne(UUID id, Instant now) {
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

    boolean remindOne(UUID id, Instant now) {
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

        request.markReminderSent(now);
        requests.saveAndFlush(request);
        notifications.mediaStartingSoon(request, scheduledAt);
        return true;
    }
}
