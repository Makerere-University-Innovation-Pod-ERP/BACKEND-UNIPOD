package org.unipod.unipoderpbackend.service.training;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Removes Navi feedback older than the retention window, once a day. */
@Component
public class NaviFeedbackRetentionScheduler {
    private static final Logger log = LoggerFactory.getLogger(NaviFeedbackRetentionScheduler.class);

    private final NaviFeedbackService feedback;

    public NaviFeedbackRetentionScheduler(NaviFeedbackService feedback) {
        this.feedback = feedback;
    }

    @Scheduled(fixedDelayString = "${navi.feedback.purge-delay-ms:86400000}", initialDelayString = "${navi.feedback.purge-initial-delay-ms:600000}")
    public void run() {
        int removed = feedback.purgeExpired();
        if (removed > 0) {
            log.info("Removed {} expired Navi feedback entr(ies)", removed);
        }
    }
}
