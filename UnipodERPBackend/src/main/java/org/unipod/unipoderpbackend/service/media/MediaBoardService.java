package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.media.MediaBoardRequest;
import org.unipod.unipoderpbackend.dto.media.MediaStudio;
import org.unipod.unipoderpbackend.dto.media.UpdateMediaDetailsRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.exception.media.MediaConflictException;
import org.unipod.unipoderpbackend.exception.media.MediaNotFoundException;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.operations.MediaRequestService;
import tools.jackson.databind.ObjectMapper;

/**
 * Changes made from the media board. Each change locks the request row first, so two people moving the
 * same card are served one after the other and the second one sees it already moved.
 * Audit entries hold ids, statuses and flags only; the assignee and the description are free text about
 * people and stay out of the log (D-021).
 */
@Service
public class MediaBoardService {
    private static final String ENTITY = "media_request";
    private static final Pattern EMAIL_IDENTITY = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final MediaRequestRepository requests;
    private final DepartmentAccess access;
    private final AuditService audit;
    private final NotificationService notifications;
    private final Clock clock;
    private final MediaPaymentStatusResolver paymentStatus;
    private final ServiceRequestProgress progress;
    private final DepartmentLookup departments;
    private final ObjectMapper mapper;

    public MediaBoardService(
            MediaRequestRepository requests,
            DepartmentAccess access,
            AuditService audit,
            NotificationService notifications,
            Clock clock,
            MediaPaymentStatusResolver paymentStatus,
            ServiceRequestProgress progress,
            DepartmentLookup departments,
            ObjectMapper mapper) {
        this.requests = requests;
        this.access = access;
        this.audit = audit;
        this.notifications = notifications;
        this.clock = clock;
        this.paymentStatus = paymentStatus;
        this.progress = progress;
        this.departments = departments;
        this.mapper = mapper;
    }

    /** The Multimedia facilities a request can be assigned to. */
    @Transactional(readOnly = true)
    public List<MediaStudio> studios(Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        List<UUID> ids = departments.facilityIds(DepartmentCode.MULTIMEDIA);
        if (ids.isEmpty()) {
            return List.of();
        }
        return requests.findStudios(ids).stream()
                .map(studio -> new MediaStudio(studio.getId(), studio.getName()))
                .toList();
    }

    @Transactional
    public MediaBoardRequest changeStatus(UUID id, MediaBoardStatus target, Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        MediaRequest request = lock(id);
        if (target == MediaBoardStatus.DELIVERED) {
            throw new MediaConflictException(
                    "Use the deliver action to deliver a request with its delivery details.");
        }
        if (target == MediaBoardStatus.COMPLETED) {
            throw new MediaConflictException(
                    "Use the complete action to close a delivered request.");
        }
        if (target == MediaBoardStatus.CANCELLED) {
            throw new MediaConflictException("Use the cancel action to cancel a request.");
        }
        request.validateMoveTo(target);
        if (target == MediaBoardStatus.SCHEDULED && !paymentStatus.isConfirmed(request)) {
            throw new MediaConflictException(
                    "A request can only be scheduled once Finance confirms payment.");
        }
        String before = request.getStatus();
        request.moveTo(target, actor.email(), clock.instant());
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(actor, "media_request.status_changed", ENTITY, id,
                Map.of("status", before), Map.of("status", request.getStatus())));
        syncSubmission(request, actor);
        return view(request);
    }

    @Transactional
    public MediaBoardRequest deliver(UUID id, MediaDeliverRequest delivery, Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        MediaRequest request = lock(id);
        request.validateMoveTo(MediaBoardStatus.DELIVERED);

        String payloadJson = MediaRequestService.serializeDeliveryPayload(delivery, mapper);
        String before = request.getStatus();
        request.deliver(payloadJson, actor.email(), clock.instant());
        requests.saveAndFlush(request);

        audit.log(AuditEvent.changed(actor, "media_request.delivered", ENTITY, id,
                Map.of("status", before),
                Map.of(
                        "status", request.getStatus(),
                        "hasLinks", delivery.delivery_links() != null && !delivery.delivery_links().isEmpty(),
                        "hasFiles", delivery.file_ids() != null && !delivery.file_ids().isEmpty())));
        syncSubmission(request, actor);
        notifySubmitter(request, delivery.note_to_submitter());
        return view(request);
    }

    @Transactional
    public MediaBoardRequest complete(UUID id, Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        MediaRequest request = lock(id);
        String before = request.getStatus();
        request.complete(clock.instant());
        requests.saveAndFlush(request);

        audit.log(AuditEvent.changed(actor, "media_request.completed", ENTITY, id,
                Map.of("status", before), Map.of("status", request.getStatus())));
        // COMPLETED is the single submission-completing moment, and only once every request on the
        // brief is finished. A delivered request that still has siblings open leaves the brief in progress.
        if (request.getBriefId() != null
                && !requests.existsByBriefIdAndIdNotAndStatusNotIn(
                        request.getBriefId(), request.getId(), List.of("COMPLETED", "CANCELLED"))) {
            progress.advance(request.getBriefId(), SubmissionStage.COMPLETED, actor.email());
        }
        return view(request);
    }

    @Transactional
    public void cancel(UUID id, Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        MediaRequest request = lock(id);
        if (request.getInvoiceId() != null) {
            throw new MediaConflictException(
                    "A quoted request cannot be cancelled. Cancel or credit its invoice first.");
        }
        String before = request.getStatus();
        if (!request.cancel(clock.instant())) {
            return;
        }
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(actor, "media_request.cancelled", ENTITY, id,
                Map.of("status", before), Map.of("status", request.getStatus())));
    }

    @Transactional
    public MediaBoardRequest updateDetails(UUID id, UpdateMediaDetailsRequest change, Actor actor) {
        access.requireManage(actor, DepartmentCode.MULTIMEDIA);
        MediaRequest request = lock(id);
        request.requireEditable();
        if (change.studioId() != null && !requests.studioExists(change.studioId())) {
            throw new InvalidOperationsRequestException("Choose an existing studio.");
        }
        UUID studio = change.studioId() == null ? request.getStudioId() : change.studioId();
        String assignee = change.assignee() == null ? request.getAssignee() : blankToNull(change.assignee());
        Instant date = change.date() == null ? request.getScheduledAt() : change.date().toInstant().truncatedTo(ChronoUnit.MICROS);
        String description = change.description() == null ? request.getDescription() : blankToNull(change.description());

        boolean studioChanged = !Objects.equals(studio, request.getStudioId());
        boolean assigneeChanged = !Objects.equals(assignee, request.getAssignee());
        boolean dateChanged = !Objects.equals(date, request.getScheduledAt());
        boolean descriptionChanged = !Objects.equals(description, request.getDescription());
        if (!(studioChanged || assigneeChanged || dateChanged || descriptionChanged)) {
            return view(request);
        }
        UUID previousStudio = request.getStudioId();
        request.assign(studio, assignee, date, description, clock.instant());
        requests.saveAndFlush(request);
        audit.log(AuditEvent.changed(actor, "media_request.details_changed", ENTITY, id,
                previousStudio == null ? Map.of() : Map.of("studioId", previousStudio.toString()),
                Map.of("studioChanged", studioChanged,
                        "assigneeChanged", assigneeChanged,
                        "dateChanged", dateChanged,
                        "descriptionChanged", descriptionChanged)));
        return view(request);
    }

    /**
     * Delivery only syncs the submission's delivery stage (in progress). COMPLETED is reserved for the
     * explicit complete action, which is the single submission-completing moment.
     */
    private void syncSubmission(MediaRequest request, Actor actor) {
        UUID briefId = request.getBriefId();
        if (briefId == null) {
            return;
        }
        progress.advance(briefId, SubmissionStage.IN_PROGRESS, actor.email());
    }

    private MediaRequest lock(UUID id) {
        return requests.findByIdForUpdate(id).orElseThrow(MediaNotFoundException::request);
    }

    private MediaBoardRequest view(MediaRequest request) {
        String studio = request.getStudioId() == null
                ? null
                : requests.findStudioName(request.getStudioId()).orElse(null);
        return MediaBoardRequest.from(request, studio, paymentStatus.status(request), clock.getZone());
    }

    // Same message pattern as the submitter-facing deliver endpoint.
    private void notifySubmitter(MediaRequest request, String note) {
        String submitter = request.getSubmitterId();
        if (submitter == null || !EMAIL_IDENTITY.matcher(submitter).matches()) {
            return;
        }
        String body = (note == null || note.isBlank()) ? "Your media request has been delivered." : note.trim();
        notifications.publish(new NotificationEvent(NotificationType.MEDIA_DELIVERED, Set.of(submitter),
                "Media delivery: " + request.getCode(), body,
                ENTITY, request.getId()));
    }

    private static String blankToNull(String value) {
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
