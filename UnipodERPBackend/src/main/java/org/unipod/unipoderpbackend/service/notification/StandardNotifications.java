package org.unipod.unipoderpbackend.service.notification;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.unipod.unipoderpbackend.model.notification.NotificationEntityTypes;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

/**
 * The one set of workflow notifications for Multimedia: request quoted, scheduled, delivered,
 * completed and overdue, plus contract signed and milestone due. Services call these methods
 * instead of building {@link NotificationEvent}s themselves, so wording, recipients and entity
 * links stay identical wherever an event is raised.
 *
 * <p>Every method joins the caller's transaction ({@link NotificationService#publish} is mandatory-tx)
 * and silently skips recipients that are not email identities.
 */
@Component
public class StandardNotifications {
    static final String MEDIA_REQUEST = "media_request";
    static final String CONTRACT = "contract";
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final NotificationService notifications;

    public StandardNotifications(NotificationService notifications) {
        this.notifications = notifications;
    }

    public void mediaQuoted(MediaRequest request, long priceUgx) {
        String body = priceUgx == 0
                ? "No payment is needed for " + request.getTitle() + "."
                : "A quote of UGX " + String.format("%,d", priceUgx) + " was issued for "
                        + request.getTitle() + ". Pay it to start the work.";
        publish(NotificationType.MEDIA_QUOTED, recipients(request.getSubmitterId()),
                "Media request quoted: " + request.getCode(), body, MEDIA_REQUEST, request.getId());
    }

    public void mediaScheduled(MediaRequest request) {
        publish(NotificationType.MEDIA_SCHEDULED, recipients(request.getSubmitterId(), request.getAssignee()),
                "Media request scheduled: " + request.getCode(),
                "Work on " + request.getTitle() + " is scheduled"
                        + (request.getSlaDueAt() == null ? "." : "; the SLA deadline is " + request.getSlaDueAt() + "."),
                MEDIA_REQUEST, request.getId());
    }

    /** The "starting soon" reminder, sent once before a scheduled request begins. */
    public void mediaStartingSoon(MediaRequest request, Instant startsAt) {
        publish(NotificationType.MEDIA_SCHEDULE_REMINDER, recipients(request.getSubmitterId(), request.getAssignee()),
                "Media request starting soon: " + request.getCode(),
                "Scheduled media work starts at " + startsAt + ". Please be ready.",
                MEDIA_REQUEST, request.getId());
    }

    public void mediaDelivered(MediaRequest request, String note) {
        publish(NotificationType.MEDIA_DELIVERED, recipients(request.getSubmitterId()),
                "Media delivery: " + request.getCode(),
                note == null || note.isBlank() ? "Your media request has been delivered." : note.trim(),
                MEDIA_REQUEST, request.getId());
    }

    public void mediaCompleted(MediaRequest request) {
        publish(NotificationType.MEDIA_COMPLETED, recipients(request.getSubmitterId()),
                "Media request completed: " + request.getCode(),
                request.getTitle() + " is complete. Thank you for working with us.",
                MEDIA_REQUEST, request.getId());
    }

    /** Goes to the assignee and submitter, or to {@code fallback} when neither is an email identity. */
    public void mediaOverdue(MediaRequest request, String fallback) {
        Set<String> to = recipients(request.getSubmitterId(), request.getAssignee());
        if (to.isEmpty()) {
            to = recipients(fallback);
        }
        publish(NotificationType.MEDIA_SCHEDULE_OVERDUE, to,
                "Media request past its SLA: " + request.getCode(),
                "The SLA deadline of " + request.getSlaDueAt() + " has passed while work is still open.",
                MEDIA_REQUEST, request.getId());
    }

    public void contractSigned(UUID contractId, String code, String title, Collection<String> recipients) {
        publish(NotificationType.CONTRACT_SIGNED, recipients(recipients.toArray(String[]::new)),
                "Contract signed: " + code, title + " has been signed.", CONTRACT, contractId);
    }

    public void contractStarted(UUID contractId, String code, String title, Collection<String> recipients) {
        publish(NotificationType.CONTRACT_STARTED, recipients(recipients.toArray(String[]::new)),
                "Contract in progress: " + code, "Work under " + title + " has started.", CONTRACT, contractId);
    }

    public void contractCompleted(UUID contractId, String code, String title, Collection<String> recipients) {
        publish(NotificationType.CONTRACT_COMPLETED, recipients(recipients.toArray(String[]::new)),
                "Contract completed: " + code, title + " is complete.", CONTRACT, contractId);
    }

    /** Sent once to a requester shortly before their approved booking begins. */
    public void bookingReminder(UUID bookingId, String reference, String facility, Instant startsAt,
                                String requester) {
        publish(NotificationType.BOOKING_REMINDER, recipients(requester),
                "Booking starting soon: " + reference,
                "Your booking for " + facility + " starts at " + startsAt + ".",
                NotificationEntityTypes.BOOKING, bookingId);
    }

    public void milestoneDue(UUID contractId, String code, String milestone, LocalDate dueOn,
                             Collection<String> recipients) {
        publish(NotificationType.MILESTONE_DUE, recipients(recipients.toArray(String[]::new)),
                "Payment milestone due: " + code,
                milestone + " is due on " + dueOn + ".", CONTRACT, contractId);
    }

    /** The email identities among {@code identities}, in order and without duplicates. */
    static Set<String> recipients(String... identities) {
        Set<String> emails = new LinkedHashSet<>();
        for (String identity : identities) {
            if (identity != null && EMAIL.matcher(identity.strip()).matches()) {
                emails.add(identity.strip());
            }
        }
        return emails;
    }

    private void publish(NotificationType type, Set<String> to, String title, String body,
                         String entityType, UUID entityId) {
        if (!to.isEmpty()) {
            notifications.publish(new NotificationEvent(type, to, title, body, entityType, entityId));
        }
    }
}
