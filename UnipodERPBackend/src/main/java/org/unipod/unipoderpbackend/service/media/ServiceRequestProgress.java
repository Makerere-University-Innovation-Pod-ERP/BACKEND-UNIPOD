package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.submission.CaseStageHistory;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.submission.CaseStageHistoryRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.submission.SubmitterProgressNotificationService;

/**
 * Keeps the submitter's service request in step with the department's work on it, so they see
 * "In progress" and "Completed" instead of a request that stays forwarded for ever.
 */
@Component
public class ServiceRequestProgress {
    private final SubmissionRepository submissions;
    private final CaseStageHistoryRepository stageHistory;
    private final SubmitterProgressNotificationService notifications;
    private final Clock clock;

    public ServiceRequestProgress(
            SubmissionRepository submissions,
            CaseStageHistoryRepository stageHistory,
            SubmitterProgressNotificationService notifications,
            Clock clock) {
        this.submissions = submissions;
        this.stageHistory = stageHistory;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Innovation briefs and submissions already at or past {@code next} are left alone. */
    @Transactional
    public void advance(UUID submissionId, SubmissionStage next, String actor) {
        Submission submission = submissions.findByIdForUpdate(submissionId).orElse(null);
        if (submission == null) {
            return;
        }
        SubmissionStage previous = submission.getStage();
        Instant now = clock.instant();
        if (!submission.progressServiceRequest(next, now)) {
            return;
        }
        notifications.stageEntered(submission, previous, next);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(), submissionId, previous, next, actor, now));
    }
}
