package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;

/**
 * Turns a Finance payment confirmation into a scheduled media request with an SLA, and reports one
 * overdue notification when that SLA elapses while the work is still open (A-BE6). Both operations
 * are idempotent: replaying a confirmation or a sweep never sends a second notification.
 */
@Service
public class MediaPaymentSchedulingService {
    private static final Logger log = LoggerFactory.getLogger(MediaPaymentSchedulingService.class);
    private static final int BATCH_LIMIT = 100;
    private static final String ENTITY = "media_request";

    private final MediaRequestRepository requests;
    private final MediaPaymentStatusResolver paymentStatus;
    private final AuditService audit;
    private final ServiceRequestProgress progress;
    private final StandardNotifications notifications;
    private final Clock clock;
    private final String configuredAssignee;
    private final String notificationEmail;
    private final long slaDays;

    public MediaPaymentSchedulingService(
            MediaRequestRepository requests,
            MediaPaymentStatusResolver paymentStatus,
            AuditService audit,
            ServiceRequestProgress progress,
            StandardNotifications notifications,
            Clock clock,
            @Value("${media.scheduling.default-assignee:}") String configuredAssignee,
            @Value("${app.departments.multimedia.notification-email:}") String notificationEmail,
            @Value("${media.scheduling.sla-days:3}") long slaDays) {
        this.requests = requests;
        this.paymentStatus = paymentStatus;
        this.audit = audit;
        this.progress = progress;
        this.notifications = notifications;
        this.clock = clock;
        this.configuredAssignee = configuredAssignee;
        this.notificationEmail = notificationEmail;
        this.slaDays = slaDays;
    }

    /** Schedules a REQUESTED media request once, when its invoice payment is confirmed. */
    @Transactional
    public boolean scheduleConfirmedRequest(UUID requestId, UUID invoiceId) {
        MediaRequest request = requests.findByIdForUpdate(requestId).orElse(null);
        if (request == null || !"REQUESTED".equals(request.getStatus())) {
            return false;
        }
        if (!paymentStatus.isConfirmed(request)) {
            return false;
        }
        return schedule(request, "payment_confirmed", invoiceId);
    }

    /**
     * Quote-time policy, applied inside the quote transaction: every quoted request gets an owner, and
     * a free quote (no payment to wait for) is scheduled at once with its SLA. A paid quote keeps
     * its SLA clock until payment is confirmed, so time spent waiting on the submitter never counts
     * against the team.
     *
     * @return true when the request was scheduled
     */
    public boolean applyQuotePolicy(MediaRequest request, boolean free) {
        request.assignIfUnowned(defaultAssignee(), clock.instant());
        return free && "REQUESTED".equals(request.getStatus()) && schedule(request, "free_quote", null);
    }

    private boolean schedule(MediaRequest request, String source, UUID invoiceId) {
        Instant now = clock.instant();
        if (!request.autoSchedule(defaultAssignee(), now, Duration.ofDays(slaDays))) {
            return false;
        }
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(
                MediaAutomationService.SYSTEM_ACTOR, "media_request.auto_scheduled", ENTITY, request.getId(),
                Map.of("status", "REQUESTED"),
                Map.of("status", request.getStatus(), "source", source,
                        "invoiceId", invoiceId == null ? "" : invoiceId.toString())));
        if (request.getBriefId() != null) {
            progress.advance(request.getBriefId(), SubmissionStage.IN_PROGRESS,
                    MediaAutomationService.SYSTEM_ACTOR.email());
        }
        notifications.mediaScheduled(request);
        return true;
    }

    /** Scans for open requests whose SLA elapsed, publishing one overdue notification each. */
    public int sendOverdueReminders() {
        Instant now = clock.instant();
        List<UUID> ids = requests.findOverdueSlaIds(now);
        if (ids.isEmpty()) {
            return 0;
        }
        int sent = 0;
        int limit = Math.min(ids.size(), BATCH_LIMIT);
        for (int i = 0; i < limit; i++) {
            try {
                if (markOverdueOne(ids.get(i), now)) {
                    sent++;
                }
            } catch (Exception ex) {
                log.warn("Media overdue reminder skipped request {}: {}", ids.get(i), ex.getMessage());
            }
        }
        return sent;
    }

    /** Marks one request overdue and persists the marker before notifying, so a retry is a no-op. */
    @Transactional
    public boolean markOverdueOne(UUID id, Instant now) {
        MediaRequest request = requests.findByIdForUpdate(id).orElse(null);
        if (request == null || request.isOverdueReminderSent() || !request.isSlaOverdue(now)) {
            return false;
        }
        request.markOverdueReminderSent(now);
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(
                MediaAutomationService.SYSTEM_ACTOR, "media_request.sla_overdue", ENTITY, id,
                Map.of("status", request.getStatus()),
                Map.of("slaDueAt", String.valueOf(request.getSlaDueAt()))));
        notifications.mediaOverdue(request, notificationEmail);
        return true;
    }

    private String defaultAssignee() {
        return configuredAssignee == null || configuredAssignee.isBlank() ? notificationEmail : configuredAssignee;
    }
}
