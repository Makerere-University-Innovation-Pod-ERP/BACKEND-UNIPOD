package org.unipod.unipoderpbackend.service.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the booking reminder sweep on a fixed delay (C-BE4). */
@Component
@ConditionalOnProperty(name = "booking.reminder.enabled", havingValue = "true", matchIfMissing = true)
public class BookingReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(BookingReminderScheduler.class);

    private final BookingReminderService reminders;

    public BookingReminderScheduler(BookingReminderService reminders) {
        this.reminders = reminders;
    }

    @Scheduled(fixedDelayString = "${booking.reminder.delay-ms:300000}", initialDelayString = "${booking.reminder.initial-delay-ms:60000}")
    public void run() {
        int sent = reminders.sendDueReminders();
        if (sent > 0) {
            log.info("Sent {} booking reminder(s)", sent);
        }
    }
}
