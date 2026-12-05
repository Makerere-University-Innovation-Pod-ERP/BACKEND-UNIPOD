package org.unipod.unipoderpbackend.service.submission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

class SubmitterProgressNotificationServiceTest {
    private static final UUID CASE_ID = UUID.randomUUID();

    private final NotificationService notifications = mock(NotificationService.class);
    private final SubmitterProgressNotificationService service =
            new SubmitterProgressNotificationService(notifications);

    @Test
    void publishesOneNotificationForEachSubmitterProgressMilestone() {
        Submission submission = new Submission(
                CASE_ID,
                SubmissionCategory.GENERAL,
                "Title",
                "Purpose",
                "Problem",
                "owner@example.test",
                "owner@example.test",
                null,
                null,
                null,
                null,
                "owner@example.test",
                Instant.parse("2026-11-08T09:00:00Z")
        );

        service.stageEntered(submission, null, SubmissionStage.DRAFT);
        service.stageEntered(submission, SubmissionStage.DRAFT, SubmissionStage.SUBMITTED);
        service.stageEntered(submission, SubmissionStage.SUBMITTED, SubmissionStage.FORWARDED);
        service.stageEntered(submission, SubmissionStage.FORWARDED, SubmissionStage.IN_FACT_FINDING);
        service.stageEntered(submission, SubmissionStage.IN_FACT_FINDING, SubmissionStage.READY_FOR_REVIEW);
        service.stageEntered(submission, SubmissionStage.READY_FOR_REVIEW, SubmissionStage.IN_REVIEW);
        service.stageEntered(submission, SubmissionStage.IN_REVIEW, SubmissionStage.CLOSED);

        var events = forClass(NotificationEvent.class);
        verify(notifications, times(5)).publish(events.capture());
        assertEquals(
                List.of(
                        NotificationType.BRIEF_DRAFTED,
                        NotificationType.BRIEF_SUBMITTED,
                        NotificationType.BRIEF_FORWARDED,
                        NotificationType.BRIEF_UNDER_REVIEW,
                        NotificationType.BRIEF_DECIDED
                ),
                events.getAllValues().stream().map(NotificationEvent::type).toList()
        );
        assertEquals("owner@example.test", events.getAllValues().get(0).recipients().iterator().next());
        assertEquals("submission", events.getAllValues().get(0).entityType());
        assertEquals(CASE_ID, events.getAllValues().get(0).entityId());
        assertEquals("Fact-finding started", events.getAllValues().get(2).title());
    }

    @Test
    void skipsNotificationWhenSubmitterHasNoEmailIdentity() {
        Submission submission = new Submission(
                CASE_ID,
                SubmissionCategory.GENERAL,
                "Title",
                "Purpose",
                "Problem",
                "receptionist",
                "submitter-id",
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-08T09:00:00Z")
        );

        service.stageEntered(submission, null, SubmissionStage.DRAFT);

        verify(notifications, never()).publish(org.mockito.ArgumentMatchers.any());
    }
}
