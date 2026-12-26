package org.unipod.unipoderpbackend.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;

class MediaAutomationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final UUID BRIEF_ID = UUID.randomUUID();

    private final MediaRequestRepository requests = mock(MediaRequestRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final ServiceRequestProgress progress = mock(ServiceRequestProgress.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final MediaAutomationService service = new MediaAutomationService(
            requests, audit, progress, new StandardNotifications(notifications), Clock.fixed(NOW, ZoneOffset.UTC), transactions);

    @Test
    void promotesDueScheduledRequestToInProduction() {
        MediaRequest request = scheduledRequest();
        when(requests.findDueScheduledIds(eq(NOW), any())).thenReturn(List.of(REQUEST_ID));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        int promoted = service.promoteDueScheduled();

        assertEquals(1, promoted);
        assertEquals("IN_PRODUCTION", request.getStatus());
        verify(progress).advance(BRIEF_ID, SubmissionStage.IN_PROGRESS, "system@unipod.local");
        verify(audit).log(any());
        verify(requests).saveAndFlush(request);
    }

    @Test
    void skipsRequestThatIsNotDueOrNotScheduled() {
        MediaRequest request = scheduledRequest();
        request.assign(null, null, NOW.plusSeconds(3600), null, NOW.minusSeconds(60)); // future
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        boolean promoted = service.promoteOne(REQUEST_ID, NOW);

        assertFalse(promoted);
        assertEquals("SCHEDULED", request.getStatus());
        verify(requests, never()).saveAndFlush(any());
        verify(progress, never()).advance(any(), any(), any());
    }

    @Test
    void promoteOneIsIdempotentWhenAlreadyInProduction() {
        MediaRequest request = scheduledRequest();
        request.moveTo(MediaBoardStatus.IN_PRODUCTION, "coord@test.local", NOW.minusSeconds(10));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        boolean promoted = service.promoteOne(REQUEST_ID, NOW);

        assertFalse(promoted);
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void sendsUpcomingReminderOnceAndPersistsMarker() {
        MediaRequest request = scheduledRequest();
        request.assign(null, "grace@example.test", NOW.plusSeconds(600), "Shoot", NOW.minusSeconds(100));
        when(requests.findReminderDueIds(eq(NOW), any(), any())).thenReturn(List.of(REQUEST_ID));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        int reminded = service.remindUpcoming();

        assertEquals(1, reminded);
        assertNotNull(request.getReminderSentAt());
        verify(notifications).publish(any());
        verify(requests).saveAndFlush(request);
    }

    private static MediaRequest scheduledRequest() {
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000010", BRIEF_ID, null, "owner@example.test", "Photography", NOW.minusSeconds(3600));
        request.moveTo(MediaBoardStatus.SCHEDULED, "coord@test.local", NOW.minusSeconds(1800));
        request.assign(null, "Grace", NOW.minusSeconds(60), "Shoot", NOW.minusSeconds(1800));
        return request;
    }
}
