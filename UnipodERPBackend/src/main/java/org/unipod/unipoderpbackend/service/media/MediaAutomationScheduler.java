package org.unipod.unipoderpbackend.service.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs media board automation on a fixed delay (A-BE6). */
@Component
@ConditionalOnProperty(name = "media.automation.enabled", havingValue = "true", matchIfMissing = true)
public class MediaAutomationScheduler {
    private static final Logger log = LoggerFactory.getLogger(MediaAutomationScheduler.class);

    private final MediaAutomationService automation;
    private final MediaPaymentSchedulingService scheduling;

    public MediaAutomationScheduler(
            MediaAutomationService automation, MediaPaymentSchedulingService scheduling) {
        this.automation = automation;
        this.scheduling = scheduling;
    }

    @Scheduled(fixedDelayString = "${media.automation.delay-ms:300000}")
    public void run() {
        int promoted = automation.promoteDueScheduled();
        if (promoted > 0) {
            log.info("Media automation promoted {} scheduled request(s) to IN_PRODUCTION", promoted);
        }

        int reminded = automation.remindUpcoming();
        if (reminded > 0) {
            log.info("Media automation sent {} upcoming reminder(s)", reminded);
        }

        int overdue = scheduling.sendOverdueReminders();
        if (overdue > 0) {
            log.info("Media automation sent {} SLA overdue reminder(s)", overdue);
        }
    }
}
