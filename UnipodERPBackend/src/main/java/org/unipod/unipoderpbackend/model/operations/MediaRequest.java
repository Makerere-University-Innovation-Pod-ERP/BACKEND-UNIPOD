package org.unipod.unipoderpbackend.model.operations;

import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.unipod.unipoderpbackend.exception.media.MediaConflictException;
import org.unipod.unipoderpbackend.exception.operations.OperationsConflictException;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;

@Entity
@Table(name = "media_requests")
public class MediaRequest {
    @Id private UUID id;
    @Column(nullable = false, unique = true, length = 40)
    private String code;
    @Column(name = "brief_id")
    private UUID briefId;
    @Column(name = "department_order_id")
    private UUID departmentOrderId;
    @Column(name = "submitter_id", nullable = false, length = 254)
    private String submitterId;
    @Column(nullable = false, length = 255)
    private String title;
    @Column(nullable = false, length = 32)
    private String status = "REQUESTED";
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "delivery_payload", columnDefinition = "jsonb")
    private String deliveryPayload;
    @Column(name = "delivered_at")
    private Instant deliveredAt;
    @Column(name = "delivered_by", length = 254)
    private String deliveredBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Column(name = "studio_id")
    private UUID studioId;
    @Column(length = 200)
    private String assignee;
    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;
    @Column(name = "sla_due_at")
    private Instant slaDueAt;
    @Column(name = "overdue_reminder_sent_at")
    private Instant overdueReminderSentAt;
    @Column(length = 2000)
    private String description;
    @Column(name = "price_list_item_id")
    private UUID priceListItemId;
    @Column(name = "quoted_price_ugx")
    private Long quotedPriceUgx;
    @Column(name = "invoice_id")
    private UUID invoiceId;
    @Column(name = "payment_exempt", nullable = false)
    private boolean paymentExempt;

    protected MediaRequest() {}
    public MediaRequest(UUID id, String code, UUID briefId, UUID departmentOrderId, String submitterId, String title, Instant now) {
        this.id = id; this.code = code; this.briefId = briefId; this.departmentOrderId = departmentOrderId;
        this.submitterId = submitterId; this.title = title; this.createdAt = now; this.updatedAt = now;
    }
    public void deliver(String payload, String actor, Instant now) {
        MediaBoardStatus current = MediaBoardStatus.shown(status)
                .orElseThrow(() -> new MediaConflictException("A request in an unknown state cannot be delivered."));
        if (current == MediaBoardStatus.DELIVERED) {
            throw new MediaConflictException("This request has already been delivered.");
        }
        if (current == MediaBoardStatus.COMPLETED) {
            throw new MediaConflictException("This request has already been completed.");
        }
        if (current == MediaBoardStatus.CANCELLED) {
            throw new MediaConflictException("A cancelled request cannot be delivered.");
        }
        if (current != MediaBoardStatus.IN_PRODUCTION) {
            throw new MediaConflictException(
                    "A " + label(current) + " request can only move to in production before it can be delivered.");
        }
        this.deliveryPayload = payload;
        this.deliveredAt = now;
        this.deliveredBy = actor;
        this.status = "DELIVERED";
        this.updatedAt = now;
    }
    public void complete(Instant now) {
        if (!"DELIVERED".equals(status)) {
            throw new OperationsConflictException("INVALID_MEDIA_REQUEST_TRANSITION",
                    "Only a delivered media request can be completed.");
        }
        this.status = "COMPLETED";
        this.updatedAt = now;
    }
    /**
     * One step forward on the media board (D-039): REQUESTED, SCHEDULED, IN_PRODUCTION.
     * DELIVERED is handled by {@link #deliver(String, String, Instant)} so delivery payload is captured.
     * Skipping a step, repeating one or going back is a conflict, and so is moving a cancelled request.
     */
    public void moveTo(MediaBoardStatus target, String actor, Instant now) {
        validateMoveTo(target);
        if (target == MediaBoardStatus.DELIVERED) {
            throw new MediaConflictException("Use the deliver action to deliver a request with its delivery details.");
        }
        this.status = target.name();
        this.updatedAt = now;
    }

    public void validateMoveTo(MediaBoardStatus target) {
        MediaBoardStatus current = MediaBoardStatus.shown(status)
                .orElseThrow(() -> new MediaConflictException("A request in an unknown state cannot be moved."));
        MediaBoardStatus expected = switch (current) {
            case REQUESTED -> MediaBoardStatus.SCHEDULED;
            case SCHEDULED -> MediaBoardStatus.IN_PRODUCTION;
            case IN_PRODUCTION -> MediaBoardStatus.DELIVERED;
            case DELIVERED, COMPLETED, CANCELLED -> throw new MediaConflictException(
                    "A delivered, completed or cancelled request cannot be moved.");
        };
        if (target != expected) {
            throw new MediaConflictException(
                    "A " + label(current) + " request can only move to " + label(expected) + ".");
        }
    }

    /** Refuses a request that is finished or cancelled; callers check it before validating a change. */
    public void requireEditable() {
        if (MediaBoardStatus.shown(status).filter(MediaBoardStatus::isOpen).isEmpty()) {
            throw new MediaConflictException("A request that is finished or cancelled cannot be changed.");
        }
    }

    /**
     * Cancels a request that is still on the board. A delivered or completed request is a record of work
     * that happened and cannot be cancelled; an already cancelled request is left as it is.
     *
     * @return true when the status changed
     */
    public boolean cancel(Instant now) {
        var shown = MediaBoardStatus.shown(status);
        if (shown.isEmpty() || shown.get() == MediaBoardStatus.CANCELLED) {
            return false;
        }
        if (shown.get().isClosed()) {
            throw new MediaConflictException("A delivered or completed request cannot be cancelled.");
        }
        this.status = "CANCELLED";
        this.updatedAt = now;
        return true;
    }

    /** Sets the four board fields as given; a delivered, completed or cancelled request is closed to edits. */
    public void assign(UUID studioId, String assignee, Instant scheduledAt, String description, Instant now) {
        requireEditable();
        this.studioId = studioId;
        this.assignee = assignee;
        this.scheduledAt = scheduledAt;
        this.description = description;
        this.updatedAt = now;
    }

    public void quote(UUID priceListItemId, long priceUgx, UUID invoiceId, Instant now) {
        requireEditable();
        if (quotedPriceUgx != null) {
            throw new OperationsConflictException(
                    "MEDIA_REQUEST_ALREADY_QUOTED", "A quote has already been issued for this request.");
        }
        if (priceUgx < 0 || (priceUgx == 0) != (invoiceId == null)) {
            throw new IllegalArgumentException("A zero-price quote has no invoice; a paid quote requires one.");
        }
        this.priceListItemId = priceListItemId;
        this.quotedPriceUgx = priceUgx;
        this.invoiceId = invoiceId;
        this.paymentExempt = priceUgx == 0;
        this.updatedAt = now;
    }

    private static String label(MediaBoardStatus status) {
        return status.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    public UUID getStudioId() { return studioId; }
    public String getAssignee() { return assignee; }
    public Instant getScheduledAt() { return scheduledAt; }
    public Instant getReminderSentAt() { return reminderSentAt; }

    public void markReminderSent(Instant now) {
        this.reminderSentAt = now;
        this.updatedAt = now;
    }

    /**
     * Schedules a request whose payment Finance just confirmed (A-BE6). Only a request still in
     * REQUESTED is moved, so an operator who scheduled it first is never overwritten and replaying
     * the confirmation event has no further effect.
     *
     * @return true when this call performed the transition
     */
    /** Gives an unowned request its default owner; an existing assignee is never replaced. */
    public void assignIfUnowned(String assignee, Instant now) {
        if ((this.assignee == null || this.assignee.isBlank()) && assignee != null && !assignee.isBlank()) {
            this.assignee = assignee;
            this.updatedAt = now;
        }
    }

    public boolean autoSchedule(String assignee, Instant now, Duration slaWindow) {
        if (!"REQUESTED".equals(status)) {
            return false;
        }
        if (this.assignee == null || this.assignee.isBlank()) {
            this.assignee = assignee;
        }
        this.scheduledAt = now;
        this.slaDueAt = now.plus(slaWindow);
        this.status = "SCHEDULED";
        this.updatedAt = now;
        return true;
    }

    /** True when the SLA deadline has elapsed and the request is still on the board. */
    public boolean isSlaOverdue(Instant now) {
        return slaDueAt != null && slaDueAt.isBefore(now)
                && MediaBoardStatus.shown(status).filter(MediaBoardStatus::isOpen).isPresent();
    }

    public boolean isOverdueReminderSent() {
        return overdueReminderSentAt != null;
    }

    public void markOverdueReminderSent(Instant now) {
        this.overdueReminderSentAt = now;
        this.updatedAt = now;
    }

    public Instant getSlaDueAt() { return slaDueAt; }
    public Instant getOverdueReminderSentAt() { return overdueReminderSentAt; }

    public String getDescription() { return description; }
    public UUID getPriceListItemId() { return priceListItemId; }
    public Long getQuotedPriceUgx() { return quotedPriceUgx; }
    public UUID getInvoiceId() { return invoiceId; }
    public boolean isPaymentExempt() { return paymentExempt; }
    public UUID getId() { return id; }
    public String getCode() { return code; }
    public UUID getBriefId() { return briefId; }
    public UUID getDepartmentOrderId() { return departmentOrderId; }
    public String getSubmitterId() { return submitterId; }
    public String getTitle() { return title; }
    public String getStatus() { return status; }
    public String getDeliveryPayload() { return deliveryPayload; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public String getDeliveredBy() { return deliveredBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}

