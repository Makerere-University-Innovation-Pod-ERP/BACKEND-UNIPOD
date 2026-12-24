package org.unipod.unipoderpbackend.service.operations;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sweeps for due payment milestones on a fixed delay (B-BE5). */
@Component
@ConditionalOnProperty(name = "media.contracts.reminders-enabled", havingValue = "true", matchIfMissing = true)
public class MediaContractReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(MediaContractReminderScheduler.class);

    private final MediaContractMilestoneReminders reminders;

    public MediaContractReminderScheduler(MediaContractMilestoneReminders reminders) {
        this.reminders = reminders;
    }

    @Scheduled(fixedDelayString = "${media.contracts.reminder-delay-ms:3600000}", initialDelayString = "${media.contracts.reminder-initial-delay-ms:60000}")
    public void run() {
        int sent = reminders.sendDueReminders();
        if (sent > 0) {
            log.info("Sent {} contract milestone reminder(s)", sent);
        }
    }
}
