package org.unipod.unipoderpbackend.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.exception.media.MediaConflictException;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;

class MediaBoardServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");
    private static final UUID REQUEST_ID = UUID.randomUUID();

    private final MediaRequestRepository requests = mock(MediaRequestRepository.class);
    private final MediaPaymentStatusResolver paymentStatus = mock(MediaPaymentStatusResolver.class);
    private final MediaBoardService service = new MediaBoardService(
            requests, mock(DepartmentAccess.class), mock(AuditService.class),
            mock(NotificationService.class), java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), paymentStatus);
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

    private static MediaRequest request() {
        return new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", null, null, "owner@example.test", "Photography", NOW);
    }
}
