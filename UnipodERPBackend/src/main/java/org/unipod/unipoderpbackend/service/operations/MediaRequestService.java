package org.unipod.unipoderpbackend.service.operations;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaRequestCreateRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaRequestQuoteRequest;
import org.unipod.unipoderpbackend.dto.finance.PriceListItemResponse;
import org.unipod.unipoderpbackend.dto.submission.CaseTransitionRequest;
import org.unipod.unipoderpbackend.exception.operations.OperationsNotFoundException;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.exception.operations.OperationsConflictException;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.operations.DepartmentOrder;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.finance.PriceItemStatus;
import org.unipod.unipoderpbackend.model.finance.PriceListItem;
import org.unipod.unipoderpbackend.model.submission.CaseStage;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionForwardedEvent;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.repository.finance.PriceListItemRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submission.CaseFileService;
import org.unipod.unipoderpbackend.service.finance.PriceListService;
import org.unipod.unipoderpbackend.service.media.ServiceRequestProgress;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class MediaRequestService {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private static final Pattern EMAIL_IDENTITY = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final MediaRequestRepository mediaRequests;
    private final SubmissionRepository submissions;
    private final CaseFileService caseFiles;
    private final DepartmentOrderRepository orders;
    private final NotificationService notifications;
    private final AuditTrail auditTrail;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final PriceListItemRepository priceListItems;
    private final PriceListService priceList;
    private final DepartmentLookup departments;
    private final ServiceRequestProgress progress;

    public MediaRequestService(MediaRequestRepository mediaRequests, SubmissionRepository submissions,
                               CaseFileService caseFiles, DepartmentOrderRepository orders,
                               NotificationService notifications, AuditTrail auditTrail, ObjectMapper mapper, Clock clock,
                               PriceListItemRepository priceListItems, PriceListService priceList,
                               DepartmentLookup departments,
                               ServiceRequestProgress progress) {
        this.mediaRequests = mediaRequests; this.submissions = submissions; this.caseFiles = caseFiles;
        this.orders = orders; this.notifications = notifications;
        this.auditTrail = auditTrail; this.mapper = mapper; this.clock = clock;
        this.priceListItems = priceListItems;
        this.priceList = priceList;
        this.departments = departments;
        this.progress = progress;
    }

    @Transactional
    public Map<String, Object> create(MediaRequestCreateRequest request, String actor) {
        if (request.briefId() == null && request.departmentOrderId() == null) {
            throw new InvalidOperationsRequestException("A briefId or departmentOrderId is required.");
        }

        String ownerIdentity = null;
        if (request.briefId() != null) {
            var submission = submissions.findById(request.briefId())
                    .orElseThrow(() -> new OperationsNotFoundException("Submission not found."));
            if (!sameIdentity(submission.getSubmitterId(), request.submitterId())) {
                throw new InvalidOperationsRequestException("submitterId must match the brief owner.");
            }
            ownerIdentity = submission.getSubmitterId();
        }
        if (request.departmentOrderId() != null) {
            DepartmentOrder order = orders.findById(request.departmentOrderId())
                    .orElseThrow(() -> new OperationsNotFoundException("Department order not found."));
            if (!sameIdentity(order.getCustomerId(), request.submitterId())) {
                throw new InvalidOperationsRequestException("submitterId must match the department order customer.");
            }
            if (ownerIdentity == null) {
                ownerIdentity = order.getCustomerId();
            }
        }
        Instant now = clock.instant();
        int year = LocalDate.ofInstant(now, KAMPALA).getYear();
        long seq = mediaRequests.nextCodeSeq();
        String code = "MRQ-" + year + "-" + String.format("%06d", seq);
        MediaRequest mr = new MediaRequest(UUID.randomUUID(), code, request.briefId(), request.departmentOrderId(),
                normalizeIdentity(ownerIdentity), request.title().trim(), now);
        mediaRequests.saveAndFlush(mr);
        auditTrail.record(actor, "media_request.created", "media_request", mr.getId(), null,
                AuditTrail.details("code", code, "status", mr.getStatus()));
        return toResponse(mr);
    }

    @EventListener
    @Transactional
    public void createFromForwardedMultimediaBrief(SubmissionForwardedEvent event) {
        Submission submission = event.submission();
        // Every pathway reception can forward (service request, student project, general innovation)
        // lands on the media board once it reaches Multimedia.
        if (!departments.isSectorName(DepartmentCode.MULTIMEDIA, event.sector().getName())
                || mediaRequests.existsByBriefId(submission.getId())) {
            return;
        }

        Instant now = event.forwardedAt();
        int year = LocalDate.ofInstant(now, KAMPALA).getYear();
        long sequence = mediaRequests.nextCodeSeq();
        String code = "MRQ-" + year + "-" + String.format("%06d", sequence);
        MediaRequest request = new MediaRequest(
                UUID.randomUUID(),
                code,
                submission.getId(),
                null,
                normalizeIdentity(submission.getSubmitterId()),
                submission.getTitle(),
                now);
        request.assign(null, null, null, forwardedBriefDescription(submission), now);
        mediaRequests.saveAndFlush(request);
        auditTrail.record(event.actor(), "media_request.created_from_brief", "media_request", request.getId(), null,
                AuditTrail.details(
                        "code", code,
                        "briefId", submission.getId().toString(),
                        "status", request.getStatus()));
    }

    private static String forwardedBriefDescription(Submission submission) {
        String requested = submission.getServiceRequested();
        if (requested != null && !requested.isBlank()) {
            return requested;
        }
        SubmissionCategory category = submission.getCategory();
        if (category == SubmissionCategory.STUDENT) {
            return "Student project";
        }
        if (category == SubmissionCategory.GENERAL) {
            return "General innovation";
        }
        return null;
    }

    @Transactional(readOnly = true)
    public List<PriceListItemResponse> quoteOptions() {
        List<UUID> multimediaIds = departments.sectorIds(DepartmentCode.MULTIMEDIA);
        if (multimediaIds.isEmpty()) {
            throw new OperationsNotFoundException("The Multimedia department is not configured.");
        }
        return priceListItems.searchByDepartmentIds(multimediaIds, PriceItemStatus.ACTIVE).stream()
                .map(PriceListItemResponse::from)
                .toList();
    }

    @Transactional
    public Map<String, Object> quote(UUID id, MediaRequestQuoteRequest request, String actor) {
        MediaRequest mediaRequest = mediaRequests.findByIdForUpdate(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media request not found."));
        if (mediaRequest.getQuotedPriceUgx() != null) {
            throw new OperationsConflictException(
                    "MEDIA_REQUEST_ALREADY_QUOTED", "A quote has already been issued for this request.");
        }
        PriceListItem item = priceList.requireActive(request.priceListItemId());
        List<UUID> multimediaIds = departments.sectorIds(DepartmentCode.MULTIMEDIA);
        if (multimediaIds.isEmpty()) {
            throw new OperationsNotFoundException("The Multimedia department is not configured.");
        }
        if (!multimediaIds.contains(item.getDepartmentId())) {
            throw new InvalidOperationsRequestException("The selected rate must belong to Multimedia.");
        }
        if (item.getPriceUgx() > 0 && !EMAIL_IDENTITY.matcher(mediaRequest.getSubmitterId()).matches()) {
            throw new InvalidOperationsRequestException(
                    "A valid submitter email is required before issuing a paid quote.");
        }
        mediaRequest.requireEditable();

        var invoice = item.getPriceUgx() == 0
                ? null
                : priceList.invoiceFor(item.getId(), mediaRequest.getSubmitterId(), null, 1,
                        InvoiceSourceType.REQUEST, mediaRequest.getId().toString(), actor);
        Instant now = clock.instant();
        mediaRequest.quote(item.getId(), item.getPriceUgx(), invoice == null ? null : invoice.id(), now);
        mediaRequests.saveAndFlush(mediaRequest);
        auditTrail.record(actor, "media_request.quoted", "media_request", mediaRequest.getId(), null,
                AuditTrail.details(
                        "priceListItemId", item.getId().toString(),
                        "amountUgx", item.getPriceUgx(),
                        "paymentExempt", item.getPriceUgx() == 0));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("request", toResponse(mediaRequest));
        response.put("invoice", invoice);
        response.put("paymentStatus", item.getPriceUgx() == 0 ? "FREE" : "AWAITING_PROOF");
        return response;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String status, UUID briefId, String submitterId, boolean staff) {
        List<MediaRequest> items;
        String normalizedStatus = status == null || status.isBlank()
                ? null
                : status.trim().toUpperCase(Locale.ROOT);
        String normalizedSubmitterId = normalizeIdentity(submitterId);
        if (staff) {
            if (briefId != null && normalizedStatus != null) {
                items = mediaRequests.findAllByBriefIdAndStatusOrderByUpdatedAtDesc(briefId, normalizedStatus);
            } else if (briefId != null) items = mediaRequests.findAllByBriefIdOrderByUpdatedAtDesc(briefId);
            else if (normalizedStatus != null) items = mediaRequests.findAllByStatusOrderByUpdatedAtDesc(normalizedStatus);
            else items = mediaRequests.findAllByOrderByUpdatedAtDesc();
        } else if (briefId != null && normalizedStatus != null) {
            items = mediaRequests.findAllBySubmitterIdAndBriefIdAndStatusOrderByUpdatedAtDesc(
                    normalizedSubmitterId, briefId, normalizedStatus);
        } else if (briefId != null) {
            items = mediaRequests.findAllBySubmitterIdAndBriefIdOrderByUpdatedAtDesc(normalizedSubmitterId, briefId);
        } else if (normalizedStatus != null) {
            items = mediaRequests.findAllBySubmitterIdAndStatusOrderByUpdatedAtDesc(
                    normalizedSubmitterId, normalizedStatus);
        } else {
            items = mediaRequests.findAllBySubmitterIdOrderByUpdatedAtDesc(normalizedSubmitterId);
        }
        return items.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(UUID id, String submitterId, boolean staff) {
        MediaRequest request = mediaRequests.findById(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media request not found."));
        if (!staff && !sameIdentity(request.getSubmitterId(), submitterId)) {
            throw new OperationsNotFoundException("Media request not found.");
        }
        return toResponse(request);
    }

    @Transactional
    public Map<String, Object> deliver(UUID id, MediaDeliverRequest request, String actor) {
        MediaRequest mr = mediaRequests.findByIdForUpdate(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media request not found."));
        Instant now = clock.instant();
        String payloadJson = serializeDeliveryPayload(request);
        mr.deliver(payloadJson, actor, now);
        mediaRequests.saveAndFlush(mr);

        String briefStatus = null;
        UUID boardCardSubmissionId = mr.getBriefId();
        if (mr.getBriefId() != null) {
            // Delivering only moves the brief into progress; COMPLETED belongs to the complete action.
            progress.advance(mr.getBriefId(), SubmissionStage.IN_PROGRESS, actor);
            var s = submissions.findById(mr.getBriefId())
                    .orElseThrow(() -> new OperationsNotFoundException("Submission not found."));
            briefStatus = s.getStage().name();
            boardCardSubmissionId = s.getId();
        }
        notifySubmitter(mr.getSubmitterId(), mr, request.note_to_submitter());
        auditTrail.record(actor, "media_request.delivered", "media_request", mr.getId(), null,
                AuditTrail.details("status", mr.getStatus(), "deliveredAt", now.toString()));
        Map<String, Object> out = toResponse(mr);
        out.put("briefStatus", briefStatus);
        out.put("boardCard", boardCardSubmissionId == null ? null
                : Map.of("submissionId", boardCardSubmissionId, "status", briefStatus));
        return out;
    }

    public static String serializeDeliveryPayload(MediaDeliverRequest request, ObjectMapper mapper) {
        List<MediaDeliverRequest.DeliveryLink> links = request.delivery_links() == null ? List.of() : request.delivery_links();
        List<UUID> fileIds = request.file_ids() == null ? List.of() : request.file_ids();
        String note = clean(request.note_to_submitter());

        for (MediaDeliverRequest.DeliveryLink link : links) {
            validateDeliveryUrl(link.url());
        }

        boolean hasDeliverable = !links.isEmpty() || !fileIds.isEmpty() || note != null;
        if (!hasDeliverable) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_EMPTY",
                    "Add at least one delivery link, one file, or a note explaining why no files are attached.");
        }

        List<Map<String, Object>> structuredLinks = new ArrayList<>();
        for (MediaDeliverRequest.DeliveryLink link : links) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", clean(link.name()));
            entry.put("url", link.url().trim());
            entry.put("type", clean(link.type()));
            entry.put("size", link.size());
            structuredLinks.add(entry);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("delivery_links", structuredLinks);
        payload.put("file_ids", fileIds);
        payload.put("note_to_submitter", note);
        try {
            return mapper.writeValueAsString(payload);
        } catch (JacksonException exception) {
            throw new InvalidOperationsRequestException(
                    "OPERATIONS_INVALID", "Could not serialize media delivery data.", exception);
        }
    }

    private String serializeDeliveryPayload(MediaDeliverRequest request) {
        return serializeDeliveryPayload(request, mapper);
    }

    static void validateDeliveryUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "A delivery link URL is required.");
        }
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "Delivery link URL is not valid.");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_INVALID_URL", "Delivery link URL must start with http:// or https://.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "Delivery link URL must include a host.");
        }
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Transactional
    public Map<String, Object> complete(UUID id, Authentication authentication) {
        MediaRequest mr = mediaRequests.findByIdForUpdate(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media request not found."));
        Instant now = clock.instant();
        Submission submission = null;
        if (mr.getBriefId() != null) {
            submission = submissions.findByIdForUpdate(mr.getBriefId())
                    .orElseThrow(() -> new OperationsNotFoundException("Submission not found."));
            if (submission.getStage() != SubmissionStage.IN_PROGRESS
                    && submission.getStage() != SubmissionStage.COMPLETED) {
                throw new OperationsConflictException("INVALID_SUBMISSION_TRANSITION",
                        "The linked submission must be in progress before media delivery can complete it.");
            }
        }
        mr.complete(now);
        mediaRequests.saveAndFlush(mr);
        // Completing is the single submission-completing moment: close the brief only when this was
        // the last media request still open.
        if (submission != null
                && submission.getStage() != SubmissionStage.COMPLETED
                && !mediaRequests.existsByBriefIdAndIdNotAndStatusNotIn(
                        submission.getId(), mr.getId(), List.of("COMPLETED", "CANCELLED"))) {
            caseFiles.transition(
                    submission.getId(),
                    new CaseTransitionRequest(CaseStage.COMPLETED, null, null, null, submission.getVersion()),
                    authentication
            );
        }
        String actor = authentication.getName();
        auditTrail.record(actor, "media_request.completed", "media_request", mr.getId(),
                AuditTrail.details("status", "DELIVERED"),
                AuditTrail.details("status", mr.getStatus()));
        return toResponse(mr);
    }

    private Map<String, Object> toResponse(MediaRequest mr) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", mr.getId()); out.put("code", mr.getCode());
        out.put("briefId", mr.getBriefId()); out.put("departmentOrderId", mr.getDepartmentOrderId());
        out.put("submitterId", mr.getSubmitterId()); out.put("title", mr.getTitle());
        out.put("status", mr.getStatus()); out.put("deliveredAt", mr.getDeliveredAt());
        out.put("priceListItemId", mr.getPriceListItemId());
        out.put("quotedPriceUgx", mr.getQuotedPriceUgx());
        out.put("invoiceId", mr.getInvoiceId());
        out.put("paymentExempt", mr.isPaymentExempt());
        out.put("deliveredBy", mr.getDeliveredBy()); out.put("createdAt", mr.getCreatedAt()); out.put("updatedAt", mr.getUpdatedAt());
        if (mr.getBriefId() != null) {
            out.put("boardCard", Map.of("submissionId", mr.getBriefId()));
        }
        Object payload = null;
        if (mr.getDeliveryPayload() != null && !mr.getDeliveryPayload().isBlank()) {
            try {
                payload = mapper.readTree(mr.getDeliveryPayload());
            } catch (JacksonException exception) {
                throw new InvalidOperationsRequestException(
                        "OPERATIONS_INVALID", "Could not read media delivery data.", exception);
            }
        }
        out.put("deliveryPayload", payload);
        return out;
    }

    private void notifySubmitter(String submitterId, MediaRequest mr, String note) {
        if (submitterId == null || !EMAIL_IDENTITY.matcher(submitterId).matches()) return;
        notifications.publish(new NotificationEvent(NotificationType.MEDIA_DELIVERED,
                Set.of(submitterId), "Media delivery: " + mr.getCode(),
                note == null || note.isBlank() ? "Your media request has been delivered." : note,
                "media_request", mr.getId()));
    }

    private static boolean sameIdentity(String first, String second) {
        return first != null && second != null && normalizeIdentity(first).equals(normalizeIdentity(second));
    }

    private static String normalizeIdentity(String identity) {
        return identity == null ? null : identity.trim().toLowerCase(Locale.ROOT);
    }
}
