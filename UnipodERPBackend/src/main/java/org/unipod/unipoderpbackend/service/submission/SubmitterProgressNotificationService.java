package org.unipod.unipoderpbackend.service.submission;

import java.util.Set;
import org.springframework.stereotype.Service;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

@Service
public class SubmitterProgressNotificationService {
    private final NotificationService notifications;

    public SubmitterProgressNotificationService(NotificationService notifications) {
        this.notifications = notifications;
    }

    public void stageEntered(Submission submission, SubmissionStage previous, SubmissionStage next) {
        Milestone milestone = Milestone.forStage(next);
        if (milestone == null || milestone == Milestone.forStage(previous)) {
            return;
        }

        String recipient = SubmissionService.isEmailAddress(submission.getSubmitterEmail())
                ? submission.getSubmitterEmail()
                : SubmissionService.isEmailAddress(submission.getSubmitterId())
                        ? submission.getSubmitterId()
                        : null;
        if (recipient == null) {
            return;
        }

        String code = submission.getCode();
        String brief = code == null ? "your brief" : "brief " + code;
        String body = next == SubmissionStage.CONFIRMED_AS_PROJECT
                ? "Your " + brief + " has been confirmed as a project."
                : milestone.body.formatted(brief);
        notifications.publish(new NotificationEvent(
                milestone.type,
                Set.of(recipient),
                milestone.title,
                body,
                "submission",
                submission.getId()
        ));
    }

    private enum Milestone {
        DRAFT(
                NotificationType.BRIEF_DRAFTED,
                "Draft saved",
                "%s has been saved as a draft. You can continue editing it before submitting."
        ),
        RECEIVED(
                NotificationType.BRIEF_SUBMITTED,
                "Brief received",
                "%s has been submitted and is awaiting reception review."
        ),
        FACT_FINDING(
                NotificationType.BRIEF_FORWARDED,
                "Fact-finding started",
                "%s has been forwarded and is now in fact-finding."
        ),
        UNDER_REVIEW(
                NotificationType.BRIEF_UNDER_REVIEW,
                "Brief under review",
                "%s has completed fact-finding and is under review."
        ),
        DECISION(
                NotificationType.BRIEF_DECIDED,
                "Decision recorded",
                "A decision has been recorded for %s. Open the brief to view the outcome."
        );

        private final NotificationType type;
        private final String title;
        private final String body;

        Milestone(NotificationType type, String title, String body) {
            this.type = type;
            this.title = title;
            this.body = body;
        }

        private static Milestone forStage(SubmissionStage stage) {
            if (stage == null) {
                return null;
            }
            return switch (stage) {
                case DRAFT -> DRAFT;
                case SUBMITTED -> RECEIVED;
                case FORWARDED, IN_FACT_FINDING -> FACT_FINDING;
                case READY_FOR_REVIEW, IN_REVIEW -> UNDER_REVIEW;
                case CONFIRMED_AS_PROJECT, CLOSED -> DECISION;
                default -> null;
            };
        }
    }
}
