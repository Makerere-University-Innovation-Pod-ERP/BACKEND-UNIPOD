package org.unipod.unipoderpbackend.service.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.BookingStatus;
import org.unipod.unipoderpbackend.model.booking.Facility;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;

class BookingReminderServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");
    private static final UUID BOOKING_ID = UUID.randomUUID();

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final StandardNotifications notifications = mock(StandardNotifications.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final BookingReminderService service =
            new BookingReminderService(bookings, notifications, Clock.fixed(NOW, ZoneOffset.UTC), 60, transactions);

    private Booking booking(BookingStatus status, Instant startsAt, Instant reminderSentAt) {
        Booking booking = mock(Booking.class);
        Facility facility = mock(Facility.class);
        when(facility.getName()).thenReturn("Podcast studio");
        when(booking.getId()).thenReturn(BOOKING_ID);
        when(booking.getReference()).thenReturn("BKG-2026-000010");
        when(booking.getFacility()).thenReturn(facility);
        when(booking.getRequesterId()).thenReturn("owner@example.test");
        when(booking.getStatus()).thenReturn(status);
        when(booking.getStartsAt()).thenReturn(startsAt);
        when(booking.getReminderSentAt()).thenReturn(reminderSentAt);
        when(bookings.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));
        return booking;
    }

    @Test
    void remindsTheRequesterOnceBeforeAnApprovedSlot() {
        Booking booking = booking(BookingStatus.APPROVED, NOW.plusSeconds(1800), null);

        assertTrue(service.remindOne(BOOKING_ID, NOW));

        verify(booking).markReminderSent(NOW);
        verify(notifications).bookingReminder(BOOKING_ID, "BKG-2026-000010", "Podcast studio",
                NOW.plusSeconds(1800), "owner@example.test");
    }

    @Test
    void doesNotRemindTwiceOrOutsideTheWindowOrForOtherStatuses() {
        booking(BookingStatus.APPROVED, NOW.plusSeconds(1800), NOW.minusSeconds(60));
        assertFalse(service.remindOne(BOOKING_ID, NOW));

        booking(BookingStatus.APPROVED, NOW.plusSeconds(7200), null);
        assertFalse(service.remindOne(BOOKING_ID, NOW));

        booking(BookingStatus.APPROVED, NOW.minusSeconds(60), null);
        assertFalse(service.remindOne(BOOKING_ID, NOW));

        booking(BookingStatus.CANCELLED, NOW.plusSeconds(1800), null);
        assertFalse(service.remindOne(BOOKING_ID, NOW));

        verify(notifications, never()).bookingReminder(any(), any(), any(), any(), any());
    }

    @Test
    void theSweepCountsSentRemindersAndSurvivesAFailure() {
        UUID broken = UUID.randomUUID();
        when(bookings.findReminderDueIds(eq(NOW), eq(NOW.plusSeconds(3600)), any())).thenReturn(List.of(broken, BOOKING_ID));
        when(bookings.findByIdForUpdate(broken)).thenThrow(new IllegalStateException("boom"));
        booking(BookingStatus.APPROVED, NOW.plusSeconds(1800), null);

        assertEquals(1, service.sendDueReminders());
    }

    @Test
    void everyReminderRunsInsideItsOwnTransaction() {
        // remindOne locks the booking row and publishes a notification, both of which need a transaction. Calling it
        // straight from the sweep bypasses @Transactional, so the sweep must open the transaction itself.
        Booking due = booking(BookingStatus.APPROVED, NOW.plusSeconds(1800), null);
        when(bookings.findReminderDueIds(any(), any(), any())).thenReturn(List.of(BOOKING_ID));
        when(bookings.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(due));

        assertEquals(1, service.sendDueReminders());

        verify(transactions).getTransaction(any());
        verify(transactions).commit(any());
    }
}
