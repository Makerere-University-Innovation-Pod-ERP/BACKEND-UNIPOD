package org.unipod.unipoderpbackend.model.submission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

class SubmissionProgressTest {
    private static final Instant NOW = Instant.parse("2026-12-06T08:00:00Z");

    private static Submission submissionAt(SubmissionCategory category, SubmissionStage stage) {
        Submission submission = mock(Submission.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(submission, "category", category);
        ReflectionTestUtils.setField(submission, "stage", stage);
        return submission;
    }

    @ParameterizedTest
    @EnumSource(SubmissionCategory.class)
    void everyPathwayFollowsMediaWorkFromForwardedToCompleted(SubmissionCategory category) {
        Submission submission = submissionAt(category, SubmissionStage.FORWARDED);

        assertTrue(submission.progressServiceRequest(SubmissionStage.IN_PROGRESS, NOW));
        assertEquals(SubmissionStage.IN_PROGRESS, submission.getStage());
        assertTrue(submission.progressServiceRequest(SubmissionStage.COMPLETED, NOW));
        assertEquals(SubmissionStage.COMPLETED, submission.getStage());
        assertFalse(submission.progressServiceRequest(SubmissionStage.IN_PROGRESS, NOW));
    }

    @ParameterizedTest
    @EnumSource(SubmissionCategory.class)
    void aBriefAlreadyInReviewIsLeftAlone(SubmissionCategory category) {
        Submission submission = submissionAt(category, SubmissionStage.READY_FOR_REVIEW);

        assertFalse(submission.progressServiceRequest(SubmissionStage.IN_PROGRESS, NOW));
        assertFalse(submission.progressServiceRequest(SubmissionStage.COMPLETED, NOW));
        assertEquals(SubmissionStage.READY_FOR_REVIEW, submission.getStage());
    }
}
