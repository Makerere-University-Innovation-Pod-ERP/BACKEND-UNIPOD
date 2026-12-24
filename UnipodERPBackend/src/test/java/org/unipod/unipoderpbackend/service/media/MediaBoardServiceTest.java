package org.unipod.unipoderpbackend.service.media;

import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.dto.media.MediaBoardRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.exception.media.MediaConflictException;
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
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import tools.jackson.databind.ObjectMapper;

class MediaBoardServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");
    private static final UUID REQUEST_ID = UUID.randomUUID();

    private final MediaRequestRepository requests = mock(MediaRequestRepository.class);
    private final MediaPaymentStatusResolver paymentStatus = mock(MediaPaymentStatusResolver.class);
    private final DepartmentAccess access = mock(DepartmentAccess.class);
    private final AuditService audit = mock(AuditService.class);
    private final ServiceRequestProgress progress = mock(ServiceRequestProgress.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final MediaDeliveryPayload deliveryPayload = new MediaDeliveryPayload(
            mock(org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository.class), mapper);
    private final MediaBoardService service = new MediaBoardService(
            requests, access, audit, new StandardNotifications(notifications), java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC),
            paymentStatus, progress, mock(org.unipod.unipoderpbackend.repository.operations.DepartmentLookup.class),
            deliveryPayload);
    private final Actor actor = new Actor("media@example.org", ApiUserRole.MULTIMEDIA_OFFICER, Set.of());

    @Test
    void rejectsInvalidTransitionBeforeReportingMissingPayment() {
        MediaRequest request = request();
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        MediaConflictException exception = assertThrows(
                MediaConflictException.class,
                () -> service.changeStatus(REQUEST_ID, MediaBoardStatus.IN_PRODUCTION, actor));

        assertEquals("A requested request can only move to scheduled.", exception.getReason());
        verify(paymentStatus, never()).isConfirmed(request);
        assertEquals("REQUESTED", request.getStatus());
    }

    @Test
    void keepsThePaymentGateForAnOtherwiseValidScheduleTransition() {
        MediaRequest request = request();
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(paymentStatus.isConfirmed(request)).thenReturn(false);

        MediaConflictException exception = assertThrows(
                MediaConflictException.class,
                () -> service.changeStatus(REQUEST_ID, MediaBoardStatus.SCHEDULED, actor));

        assertEquals("A request can only be scheduled once Finance confirms payment.", exception.getReason());
        assertEquals("REQUESTED", request.getStatus());
        verify(requests, never()).saveAndFlush(request);
    }

    @Test
    void cancelsAnOpenRequestAndRecordsIt() {
        MediaRequest request = request();
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        service.cancel(REQUEST_ID, actor);

        assertEquals("CANCELLED", request.getStatus());
        verify(requests).saveAndFlush(request);
        verify(audit).log(any());
    }

    @Test
    void refusesToCancelADeliveredOrCompletedRequest() {
        MediaRequest delivered = request();
        moveToInProduction(delivered);
        delivered.deliver("{\"delivery_links\":[],\"file_ids\":[],\"note_to_submitter\":\"Done\"}",
                "media@example.org", NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(delivered));

        MediaConflictException deliveredFailure = assertThrows(
                MediaConflictException.class, () -> service.cancel(REQUEST_ID, actor));
        assertEquals("A delivered or completed request cannot be cancelled.", deliveredFailure.getReason());

        MediaRequest completed = request();
        moveToInProduction(completed);
        completed.deliver("{\"delivery_links\":[],\"file_ids\":[],\"note_to_submitter\":\"Done\"}",
                "media@example.org", NOW);
        completed.complete(NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(completed));

        assertThrows(MediaConflictException.class, () -> service.cancel(REQUEST_ID, actor));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void refusesToCancelARequestWithAnInvoice() {
        MediaRequest request = request();
        request.quote(UUID.randomUUID(), 100_000, UUID.randomUUID(), NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        MediaConflictException exception = assertThrows(
                MediaConflictException.class, () -> service.cancel(REQUEST_ID, actor));

        assertEquals("A quoted request cannot be cancelled. Cancel or credit its invoice first.",
                exception.getReason());
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void leavesAnAlreadyCancelledRequestAlone() {
        MediaRequest request = request();
        request.cancel(NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        service.cancel(REQUEST_ID, actor);

        assertEquals("CANCELLED", request.getStatus());
        verify(requests, never()).saveAndFlush(any());
        verify(audit, never()).log(any());
    }

    @Test
    void movesTheSubmissionAlongWithTheBoard() {
        UUID briefId = UUID.randomUUID();
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000002", briefId, null, "owner@example.test", "Videography", NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(paymentStatus.isConfirmed(request)).thenReturn(true);
        when(paymentStatus.status(request)).thenReturn("FREE");

        service.changeStatus(REQUEST_ID, MediaBoardStatus.SCHEDULED, actor);
        service.changeStatus(REQUEST_ID, MediaBoardStatus.IN_PRODUCTION, actor);
        service.deliver(REQUEST_ID, new MediaDeliverRequest(
                List.of(new MediaDeliverRequest.DeliveryLink("Final cut", "https://example.com/final.mp4", "video", 1024L)),
                List.of(),
                "Ready for download"), actor);

        // Delivery only syncs the delivery stage; it never completes the submission by itself.
        verify(progress, times(3)).advance(briefId, SubmissionStage.IN_PROGRESS, actor.email());
        verify(progress, never()).advance(eq(briefId), eq(SubmissionStage.COMPLETED), any());
    }

    @Test
    void deliveringCarriesThePayloadAndSendsOneNotification() {
        UUID briefId = UUID.randomUUID();
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000004", briefId, null, "owner@example.test", "Podcast", NOW);
        moveToInProduction(request);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(paymentStatus.status(request)).thenReturn("FREE");

        service.deliver(REQUEST_ID, new MediaDeliverRequest(
                List.of(new MediaDeliverRequest.DeliveryLink("Episode", "https://example.com/ep.mp3", "audio", 2048L)),
                List.of(),
                "Episode is ready"), actor);

        assertEquals("DELIVERED", request.getStatus());
        verify(requests).saveAndFlush(request);
        verify(progress).advance(briefId, SubmissionStage.IN_PROGRESS, actor.email());

        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notifications, times(1)).publish(event.capture());
        assertEquals(NotificationType.MEDIA_DELIVERED, event.getValue().type());
        assertEquals(Set.of("owner@example.test"), event.getValue().recipients());
    }

    @Test
    void rejectsClosedStatusChangesThroughTheStatusEndpoint() {
        MediaRequest request = request();
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        MediaConflictException completed = assertThrows(
                MediaConflictException.class,
                () -> service.changeStatus(REQUEST_ID, MediaBoardStatus.COMPLETED, actor));
        assertEquals("Use the complete action to close a delivered request.", completed.getReason());

        MediaConflictException cancelled = assertThrows(
                MediaConflictException.class,
                () -> service.changeStatus(REQUEST_ID, MediaBoardStatus.CANCELLED, actor));
        assertEquals("Use the cancel action to cancel a request.", cancelled.getReason());

        assertEquals("REQUESTED", request.getStatus());
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void completesADeliveredRequestAndClosesTheSubmission() {
        UUID briefId = UUID.randomUUID();
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000003", briefId, null, "owner@example.test", "Photography", NOW);
        moveToInProduction(request);
        request.deliver("{\"delivery_links\":[],\"file_ids\":[],\"note_to_submitter\":\"Done\"}", "media@example.org", NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(paymentStatus.status(request)).thenReturn("FREE");
        when(requests.existsByBriefIdAndIdNotAndStatusNotIn(
                briefId, REQUEST_ID, List.of("COMPLETED", "CANCELLED"))).thenReturn(false);

        MediaBoardRequest view = service.complete(REQUEST_ID, actor);

        assertEquals("COMPLETED", request.getStatus());
        assertEquals("COMPLETED", view.status().name());
        verify(progress).advance(briefId, SubmissionStage.COMPLETED, actor.email());
        verify(requests).saveAndFlush(request);
        verify(audit).log(any());
    }

    @Test
    void completingADeliveredRequestLeavesTheSubmissionOpenWhileASiblingIsUnfinished() {
        UUID briefId = UUID.randomUUID();
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000005", briefId, null, "owner@example.test", "Photography", NOW);
        moveToInProduction(request);
        request.deliver("{\"delivery_links\":[],\"file_ids\":[],\"note_to_submitter\":\"Done\"}", "media@example.org", NOW);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(paymentStatus.status(request)).thenReturn("FREE");
        when(requests.existsByBriefIdAndIdNotAndStatusNotIn(
                briefId, REQUEST_ID, List.of("COMPLETED", "CANCELLED"))).thenReturn(true);

        MediaBoardRequest view = service.complete(REQUEST_ID, actor);

        assertEquals("COMPLETED", request.getStatus());
        assertEquals("COMPLETED", view.status().name());
        verify(progress, never()).advance(eq(briefId), eq(SubmissionStage.COMPLETED), any());
    }

    private static MediaRequest request() {
        return new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", null, null, "owner@example.test", "Photography", NOW);
    }

    private static void moveToInProduction(MediaRequest request) {
        request.moveTo(MediaBoardStatus.SCHEDULED, "media@example.org", NOW);
        request.moveTo(MediaBoardStatus.IN_PRODUCTION, "media@example.org", NOW);
    }
}
