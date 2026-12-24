package org.unipod.unipoderpbackend.service.media;

import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

class MediaPaymentSchedulingServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-17T09:00:00Z");
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final UUID BRIEF_ID = UUID.randomUUID();
    private static final UUID INVOICE_ID = UUID.randomUUID();
    private static final String DEPARTMENT_EMAIL = "multimedia@unipod.test";

    private final MediaRequestRepository requests = mock(MediaRequestRepository.class);
    private final MediaPaymentStatusResolver paymentStatus = mock(MediaPaymentStatusResolver.class);
    private final AuditService audit = mock(AuditService.class);
    private final ServiceRequestProgress progress = mock(ServiceRequestProgress.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private MediaPaymentSchedulingService service(String assignee, long slaDays) {
        return new MediaPaymentSchedulingService(
                requests, paymentStatus, audit, progress, new StandardNotifications(notifications), clock,
                assignee, DEPARTMENT_EMAIL, slaDays);
    }

    @Test
    void autoSchedulesConfirmedRequestWithSlaAndOneOverageNotification() {
        MediaRequest request = requested();
        when(paymentStatus.isConfirmed(request)).thenReturn(true);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        MediaPaymentSchedulingService service = service("", 3);

        boolean scheduled = service.scheduleConfirmedRequest(REQUEST_ID, INVOICE_ID);

        assertTrue(scheduled);
        assertEquals("SCHEDULED", request.getStatus());
        assertEquals(DEPARTMENT_EMAIL, request.getAssignee());
        assertEquals(NOW, request.getScheduledAt());
        assertEquals(NOW.plus(Duration.ofDays(3)), request.getSlaDueAt());
        verify(requests).saveAndFlush(request);
        verify(audit).log(any());
        verify(progress).advance(BRIEF_ID, SubmissionStage.IN_PROGRESS, "system@unipod.local");
        NotificationEvent event = onlyNotification();
        assertEquals(NotificationType.MEDIA_SCHEDULED, event.type());
        assertTrue(event.recipients().contains("owner@example.test"));
        assertTrue(event.recipients().contains(DEPARTMENT_EMAIL));
    }

    @Test
    void usesTheConfiguredAssigneeWhenOneIsPresent() {
        MediaRequest request = requested();
        when(paymentStatus.isConfirmed(request)).thenReturn(true);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        service("producer@example.test", 3).scheduleConfirmedRequest(REQUEST_ID, INVOICE_ID);

        assertEquals("producer@example.test", request.getAssignee());
    }

    @Test
    void isIdempotentWhenAnOperatorAlreadyScheduledTheRequest() {
        MediaRequest request = requested();
        request.moveTo(MediaBoardStatus.SCHEDULED, "coord@test.local", NOW.minusSeconds(30));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        boolean scheduled = service("", 3).scheduleConfirmedRequest(REQUEST_ID, INVOICE_ID);

        assertFalse(scheduled);
        verify(requests, never()).saveAndFlush(any());
        verify(notifications, never()).publish(any());
        verify(paymentStatus, never()).isConfirmed(any());
    }

    @Test
    void skipsARequestWhosePaymentIsNotConfirmed() {
        MediaRequest request = requested();
        when(paymentStatus.isConfirmed(request)).thenReturn(false);
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        boolean scheduled = service("", 3).scheduleConfirmedRequest(REQUEST_ID, INVOICE_ID);

        assertFalse(scheduled);
        assertEquals("REQUESTED", request.getStatus());
        verify(requests, never()).saveAndFlush(any());
        verify(notifications, never()).publish(any());
    }

    @Test
    void marksOverdueOnceAndPersistsTheMarker() {
        MediaRequest request = requested();
        request.autoSchedule(DEPARTMENT_EMAIL, NOW.minus(Duration.ofDays(4)), Duration.ofDays(3));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        MediaPaymentSchedulingService service = service("", 3);

        assertTrue(service.markOverdueOne(REQUEST_ID, NOW));
        assertNotNull(request.getOverdueReminderSentAt());
        NotificationEvent event = onlyNotification();
        assertEquals(NotificationType.MEDIA_SCHEDULE_OVERDUE, event.type());
        verify(requests).saveAndFlush(request);

        assertFalse(service.markOverdueOne(REQUEST_ID, NOW));
        verify(notifications, times(1)).publish(any());
    }

    @Test
    void doesNotReportOverdueBeforeTheDeadlineOrOnAClosedRequest() {
        MediaRequest upcoming = requested();
        upcoming.autoSchedule(DEPARTMENT_EMAIL, NOW, Duration.ofDays(3));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(upcoming));

        assertFalse(service("", 3).markOverdueOne(REQUEST_ID, NOW));
        verify(notifications, never()).publish(any());
    }

    @Test
    void sweepsAllAndOnlyOverdueRequests() {
        MediaRequest request = requested();
        request.autoSchedule(DEPARTMENT_EMAIL, NOW.minus(Duration.ofDays(2)), Duration.ofDays(1));
        when(requests.findOverdueSlaIds(eq(NOW), any())).thenReturn(List.of(REQUEST_ID));
        when(requests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));

        assertEquals(1, service("", 1).sendOverdueReminders());

        assertEquals(NotificationType.MEDIA_SCHEDULE_OVERDUE, onlyNotification().type());
        verify(audit).log(any());
    }

    private NotificationEvent onlyNotification() {
        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notifications).publish(captor.capture());
        return captor.getValue();
    }

    private static MediaRequest requested() {
        return new MediaRequest(
                REQUEST_ID, "MRQ-2026-000010", BRIEF_ID, null, "owner@example.test",
                "Photography", NOW.minusSeconds(3600));
    }

    @Test
    void aFreeQuoteIsScheduledAtOnceWithTheDefaultOwnerAndSla() {
        MediaRequest request = requested();
        MediaPaymentSchedulingService service = service("studio@unipod.test", 3);

        boolean scheduled = service.applyQuotePolicy(request, true);

        assertTrue(scheduled);
        assertEquals("SCHEDULED", request.getStatus());
        assertEquals("studio@unipod.test", request.getAssignee());
        assertEquals(NOW.plusSeconds(3 * 24 * 3600L), request.getSlaDueAt());
        verify(progress).advance(BRIEF_ID, SubmissionStage.IN_PROGRESS, "system@unipod.local");
        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notifications, times(1)).publish(event.capture());
        assertEquals(NotificationType.MEDIA_SCHEDULED, event.getValue().type());
    }

    @Test
    void aPaidQuoteOnlyGetsAnOwnerAndKeepsItsSlaClockForPaymentConfirmation() {
        MediaRequest request = requested();

        boolean scheduled = service("studio@unipod.test", 3).applyQuotePolicy(request, false);

        assertFalse(scheduled);
        assertEquals("REQUESTED", request.getStatus());
        assertEquals("studio@unipod.test", request.getAssignee());
        assertNull(request.getSlaDueAt());
        verify(notifications, never()).publish(any());
    }

    @Test
    void theQuotePolicyNeverReplacesAnExistingAssignee() {
        MediaRequest request = requested();
        request.assign(null, "producer@unipod.test", null, null, NOW.minusSeconds(60));

        service("studio@unipod.test", 3).applyQuotePolicy(request, true);

        assertEquals("producer@unipod.test", request.getAssignee());
        assertEquals("SCHEDULED", request.getStatus());
    }
}
