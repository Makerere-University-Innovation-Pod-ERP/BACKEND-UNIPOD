package org.unipod.unipoderpbackend.service.booking;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.BookingStatus;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;

/**
 * Reminds the requester once before an approved booking begins (C-BE4). The reminder marker is saved
 * in the same transaction as the notification, so a retry or a second sweep never sends it twice.
 */
@Service
public class BookingReminderService {
    private static final Logger log = LoggerFactory.getLogger(BookingReminderService.class);
    private static final Limit BATCH = Limit.of(100);

    private final BookingRepository bookings;
    private final StandardNotifications notifications;
    private final Clock clock;
    private final Duration lead;
    private final TransactionTemplate transaction;

    public BookingReminderService(
            BookingRepository bookings,
            StandardNotifications notifications,
            Clock clock,
            @Value("${booking.reminder.lead-minutes:60}") long leadMinutes,
            PlatformTransactionManager transactionManager) {
        this.bookings = bookings;
        this.notifications = notifications;
        this.clock = clock;
        this.lead = Duration.ofMinutes(leadMinutes);
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** One sweep; returns how many reminders were sent. Safe to run repeatedly. */
    public int sendDueReminders() {
        Instant now = clock.instant();
        int sent = 0;
        for (UUID id : bookings.findReminderDueIds(now, now.plus(lead), BATCH)) {
            try {
                if (Boolean.TRUE.equals(transaction.execute(status -> remindOne(id, now)))) {
                    sent++;
                }
            } catch (RuntimeException exception) {
                log.warn("Booking reminder skipped {}: {}", id, exception.getMessage());
            }
        }
        return sent;
    }

    /** Runs inside the transaction the sweep opens for each booking (a self-call would bypass @Transactional). */
    boolean remindOne(UUID id, Instant now) {
        Booking booking = bookings.findByIdForUpdate(id).orElse(null);
        if (booking == null || booking.getStatus() != BookingStatus.APPROVED || booking.getReminderSentAt() != null
                || !booking.getStartsAt().isAfter(now) || booking.getStartsAt().isAfter(now.plus(lead))) {
            return false;
        }
        booking.markReminderSent(now);
        bookings.save(booking);
        notifications.bookingReminder(booking.getId(), booking.getReference(), booking.getFacility().getName(),
                booking.getStartsAt(), booking.getRequesterId());
        return true;
    }
}
