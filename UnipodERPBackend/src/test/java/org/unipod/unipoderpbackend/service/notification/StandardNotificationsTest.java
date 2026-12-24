package org.unipod.unipoderpbackend.service.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

class StandardNotificationsTest {
    private static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");

    private final NotificationService notificationService = mock(NotificationService.class);
    private final StandardNotifications notifications = new StandardNotifications(notificationService);

    private static MediaRequest request(String submitter) {
        return new MediaRequest(UUID.randomUUID(), "MRQ-2026-000009", null, null, submitter, "Podcast", NOW);
    }

    private NotificationEvent published() {
        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationService).publish(event.capture());
        return event.getValue();
    }

    @Test
    void quotedGoesToTheSubmitterAndStatesThePrice() {
        MediaRequest request = request("owner@example.test");

        notifications.mediaQuoted(request, 250_000);

        NotificationEvent event = published();
        assertEquals(NotificationType.MEDIA_QUOTED, event.type());
        assertEquals(Set.of("owner@example.test"), event.recipients());
        assertEquals("media_request", event.entityType());
        assertEquals(request.getId(), event.entityId());
        assertEquals(true, event.body().contains("250,000"));
    }

    @Test
    void aFreeQuoteSaysNoPaymentIsNeeded() {
        notifications.mediaQuoted(request("owner@example.test"), 0);

        assertEquals(true, published().body().contains("No payment is needed"));
    }

    @Test
    void scheduledReachesTheSubmitterAndTheAssigneeOnce() {
        MediaRequest request = request("owner@example.test");
        request.assignIfUnowned("owner@example.test", NOW);

        notifications.mediaScheduled(request);

        assertEquals(Set.of("owner@example.test"), published().recipients());
    }

    @Test
    void deliveredUsesTheNoteOrADefaultMessage() {
        notifications.mediaDelivered(request("owner@example.test"), "  Episode is ready  ");

        assertEquals("Episode is ready", published().body());
    }

    @Test
    void startingSoonReachesSubmitterAndAssigneeWithTheStartTime() {
        MediaRequest request = request("owner@example.test");
        request.assignIfUnowned("producer@example.test", NOW);

        notifications.mediaStartingSoon(request, NOW.plusSeconds(900));

        NotificationEvent event = published();
        assertEquals(NotificationType.MEDIA_SCHEDULE_REMINDER, event.type());
        assertEquals(Set.of("owner@example.test", "producer@example.test"), event.recipients());
        assertEquals(true, event.body().contains(NOW.plusSeconds(900).toString()));
    }

    @Test
    void completedGoesToTheSubmitter() {
        notifications.mediaCompleted(request("owner@example.test"));

        assertEquals(NotificationType.MEDIA_COMPLETED, published().type());
    }

    @Test
    void overdueFallsBackWhenNoRecipientIsAnEmailIdentity() {
        notifications.mediaOverdue(request("walk-in"), "multimedia@unipod.test");

        assertEquals(Set.of("multimedia@unipod.test"), published().recipients());
    }

    @Test
    void nothingIsPublishedWithoutARecipient() {
        notifications.mediaCompleted(request("not-an-email"));

        verify(notificationService, never()).publish(any());
    }

    @Test
    void contractEventsKeepOnlyValidDistinctRecipients() {
        UUID contractId = UUID.randomUUID();

        notifications.contractSigned(contractId, "CTR-1", "Studio hire",
                List.of("a@example.test", "a@example.test", "bad", " b@example.test "));

        NotificationEvent event = published();
        assertEquals(NotificationType.CONTRACT_SIGNED, event.type());
        assertEquals(Set.of("a@example.test", "b@example.test"), event.recipients());
        assertEquals("contract", event.entityType());
        assertEquals(contractId, event.entityId());
    }

    @Test
    void contractStartedAndCompletedUseTheirOwnTypes() {
        UUID contractId = UUID.randomUUID();

        notifications.contractStarted(contractId, "CTR-1", "Studio hire", List.of("a@example.test"));
        notifications.contractCompleted(contractId, "CTR-1", "Studio hire", List.of("a@example.test"));

        ArgumentCaptor<NotificationEvent> events = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationService, org.mockito.Mockito.times(2)).publish(events.capture());
        assertEquals(NotificationType.CONTRACT_STARTED, events.getAllValues().get(0).type());
        assertEquals(NotificationType.CONTRACT_COMPLETED, events.getAllValues().get(1).type());
    }

    @Test
    void bookingReminderLinksToTheBooking() {
        UUID bookingId = UUID.randomUUID();

        notifications.bookingReminder(bookingId, "BKG-1", "Podcast studio", NOW, "owner@example.test");

        NotificationEvent event = published();
        assertEquals(NotificationType.BOOKING_REMINDER, event.type());
        assertEquals("booking", event.entityType());
        assertEquals(bookingId, event.entityId());
        assertEquals(Set.of("owner@example.test"), event.recipients());
    }

    @Test
    void milestoneDueStatesTheDate() {
        notifications.milestoneDue(UUID.randomUUID(), "CTR-1", "Deposit", LocalDate.parse("2026-12-30"),
                List.of("a@example.test"));

        NotificationEvent event = published();
        assertEquals(NotificationType.MILESTONE_DUE, event.type());
        assertEquals(true, event.body().contains("2026-12-30"));
    }
}
