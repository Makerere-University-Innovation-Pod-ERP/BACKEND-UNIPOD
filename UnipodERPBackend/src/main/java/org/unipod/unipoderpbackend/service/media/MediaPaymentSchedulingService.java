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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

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
    private final NotificationService notifications;
    private final Clock clock;
    private final String configuredAssignee;
    private final String notificationEmail;
    private final long slaDays;

    public MediaPaymentSchedulingService(
            MediaRequestRepository requests,
            MediaPaymentStatusResolver paymentStatus,
            AuditService audit,
            ServiceRequestProgress progress,
            NotificationService notifications,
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
        Instant now = clock.instant();
        if (!request.autoSchedule(defaultAssignee(), now, Duration.ofDays(slaDays))) {
            return false;
        }
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(
                MediaAutomationService.SYSTEM_ACTOR, "media_request.auto_scheduled", ENTITY, requestId,
                Map.of("status", "REQUESTED"),
                Map.of("status", request.getStatus(), "source", "payment_confirmed",
                        "invoiceId", invoiceId == null ? "" : invoiceId.toString())));
        if (request.getBriefId() != null) {
            progress.advance(request.getBriefId(), SubmissionStage.IN_PROGRESS,
                    MediaAutomationService.SYSTEM_ACTOR.email());
        }
        notify(request, NotificationType.MEDIA_SCHEDULE_OVERAGE,
                "Media request scheduled: " + request.getCode(),
                "Payment confirmed. Work on " + request.getTitle()
                        + " starts now; the SLA deadline is " + request.getSlaDueAt() + ".");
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
        notify(request, NotificationType.MEDIA_SCHEDULE_OVERDUE,
                "Media request past its SLA: " + request.getCode(),
                "The SLA deadline of " + request.getSlaDueAt() + " has passed while work is still open.");
        return true;
    }

    private String defaultAssignee() {
        return configuredAssignee == null || configuredAssignee.isBlank() ? notificationEmail : configuredAssignee;
    }

    private void notify(MediaRequest request, NotificationType type, String title, String body) {
        Set<String> recipients = new LinkedHashSet<>();
        if (isEmailIdentity(request.getSubmitterId())) {
            recipients.add(request.getSubmitterId());
        }
        if (isEmailIdentity(request.getAssignee())) {
            recipients.add(request.getAssignee());
        }
        if (recipients.isEmpty() && isEmailIdentity(notificationEmail)) {
            recipients.add(notificationEmail);
        }
        if (recipients.isEmpty()) {
            log.warn("No recipient for {} on media request {}", type, request.getCode());
            return;
        }
        notifications.publish(new NotificationEvent(type, recipients, title, body, ENTITY, request.getId()));
    }

    private static boolean isEmailIdentity(String value) {
        return value != null && !value.isBlank() && value.contains("@");
    }
}
