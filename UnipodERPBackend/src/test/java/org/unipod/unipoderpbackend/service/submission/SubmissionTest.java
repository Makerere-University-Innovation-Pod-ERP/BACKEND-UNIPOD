package org.unipod.unipoderpbackend.service.submission;

import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.exception.submission.SubmissionConflictException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.unipod.unipoderpbackend.model.submission.DocumentStatus;
import org.unipod.unipoderpbackend.model.submission.RecommendationLetterStatus;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SubmissionTest {
    @Test
    void registrationRequiresStudentDetails() {
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.STUDENT,
                "Prototype",
                "Test a prototype",
                "Limited access to equipment",
                "staff-1",
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-04T00:00:00Z")
        );

        assertThrows(
                InvalidSubmissionException.class,
                () -> submission.register("STU-2026-000001", Instant.parse("2026-11-04T01:00:00Z"), "staff-2")
        );
    }

    @Test
    void studentRegistrationDoesNotRequireSupervisor() {
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.STUDENT,
                "Prototype",
                "Test a prototype",
                "Limited access to equipment",
                "staff-1",
                "2026001234",
                "Computer Science",
                null,
                RecommendationLetterStatus.SUBMITTED,
                Instant.parse("2026-11-04T00:00:00Z")
        );
        ReflectionTestUtils.setField(submission, "acceptedRulesVersion", "2026-01");

        submission.register("STU-2026-000001", Instant.parse("2026-11-04T01:00:00Z"), "staff-2");

        assertEquals(SubmissionStage.SUBMITTED, submission.getStage());
        assertNull(submission.getSupervisor());
    }

    @Test
    void successfulRegistrationRecordsReceipt() {
        Instant receivedAt = Instant.parse("2026-11-04T01:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-04T00:00:00Z")
        );
        submission.applyIntakeDetails(null, null, null, null, null, null, "2026-01");

        submission.register("GEN-2026-000001", receivedAt, "staff-2");

        assertEquals("GEN-2026-000001", submission.getCode());
        assertEquals(SubmissionStage.SUBMITTED, submission.getStage());
        assertEquals(receivedAt, submission.getReceivedAt());
        assertEquals("staff-2", submission.getReceivingOfficer());
    }

    @Test
    void registrationKeepsTrackingReference() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Instant requestedAt = Instant.parse("2026-11-04T01:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "submitter@example.test",
                "submitter@example.test",
                null,
                null,
                null,
                null,
                createdAt
        );
        submission.assignTrackingReference("GEN-2026-000001");
        submission.applyIntakeDetails(null, null, null, null, null, null, "2026-01");

        submission.register("GEN-2026-000001", requestedAt.plusSeconds(60), "receptionist-1");

        assertEquals("GEN-2026-000001", submission.getCode());
        assertEquals(SubmissionStage.SUBMITTED, submission.getStage());
    }

    @Test
    void requestInformationRejectsDraftSubmissions() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "submitter@example.test",
                "submitter@example.test",
                null,
                null,
                null,
                null,
                createdAt
        );

        assertThrows(
                SubmissionConflictException.class,
                () -> submission.requestInformation(
                        "Please attach a brief.",
                        "receptionist-1",
                        createdAt.plusSeconds(60)
                )
        );
    }

    @Test
    void submittersCannotMarkDocumentsAsVerified() {
        assertThrows(
                AccessDeniedException.class,
                () -> SubmissionService.requireSubmitterDocumentStatus(DocumentStatus.VERIFIED, true)
        );
        SubmissionService.requireSubmitterDocumentStatus(DocumentStatus.SUBMITTED, true);
    }

    @Test
    void registrationCannotBeRepeated() {
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-04T00:00:00Z")
        );
        submission.applyIntakeDetails(null, null, null, null, null, null, "2026-01");
        submission.register("GEN-2026-000001", Instant.parse("2026-11-04T01:00:00Z"), "staff-2");

        assertThrows(
                SubmissionConflictException.class,
                () -> submission.register("GEN-2026-000002", Instant.parse("2026-11-04T02:00:00Z"), "staff-3")
        );
    }

    @Test
    void submitRequiresPhoneOrEmail() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                "staff-1",
                null,
                null,
                null,
                null,
                createdAt
        );

        assertThrows(
                InvalidSubmissionException.class,
                () -> submission.submit("GEN-2026-000001", createdAt.plusSeconds(60))
        );
        assertEquals(SubmissionStage.DRAFT, submission.getStage());
    }

    @Test
    void submitAcceptsPhoneWithoutEmail() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                "staff-1",
                null,
                null,
                null,
                null,
                createdAt
        );
        submission.applyIntakeDetails("+256700000000", null, null, null, null, null, "2026-01");

        submission.submit("GEN-2026-000001", createdAt.plusSeconds(60));

        assertEquals(SubmissionStage.SUBMITTED, submission.getStage());
    }

    @Test
    void caseCodeYearUsesUgandaLocalDate() {
        Instant receivedAt = Instant.parse("2026-12-31T21:30:00Z");

        assertEquals(2027, SubmissionService.caseYear(receivedAt));
    }

    @Test
    void submitRequiresBriefContent() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "",
                "",
                "",
                "submitter@example.test",
                "submitter@example.test",
                null,
                null,
                null,
                null,
                createdAt
        );
        submission.applyIntakeDetails(null, null, null, null, null, null, "2026-01");

        assertThrows(
                InvalidSubmissionException.class,
                () -> submission.submit("GEN-2026-000001", createdAt.plusSeconds(60))
        );
        assertEquals(SubmissionStage.DRAFT, submission.getStage());
    }

    @Test
    void patchDraftUpdatesOnlySuppliedFields() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Original title",
                "Original purpose",
                "Original problem",
                "submitter@example.test",
                "submitter@example.test",
                null,
                null,
                null,
                null,
                createdAt
        );

        submission.patchDraft(
                "Working title",
                null,
                null,
                null,
                null,
                null,
                null,
                "+256700000000",
                null,
                null,
                null,
                null,
                null,
                "2026-01",
                "submitter@example.test",
                null,
                createdAt.plusSeconds(60)
        );

        assertEquals("Working title", submission.getTitle());
        assertEquals("Original purpose", submission.getPurpose());
        assertEquals("Original problem", submission.getProblemAddressed());
        assertEquals("+256700000000", submission.getSubmitterPhone());
        assertEquals("2026-01", submission.getAcceptedRulesVersion());
        assertEquals(SubmissionStage.DRAFT, submission.getStage());
    }

    @Test
    void patchDraftRejectsBriefThatHasLeftDraft() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "submitter@example.test",
                "submitter@example.test",
                null,
                null,
                null,
                null,
                createdAt
        );
        submission.applyIntakeDetails("+256700000000", null, null, null, null, null, "2026-01");
        submission.submit("GEN-2026-000001", createdAt.plusSeconds(60));

        assertThrows(
                SubmissionConflictException.class,
                () -> submission.patchDraft(
                        "Changed after submit",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        createdAt.plusSeconds(120)
                )
        );
    }

    @Test
    void resubmittedCaseCanBeSentBackForMoreImprovement() {
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-04T00:00:00Z")
        );
        ReflectionTestUtils.setField(submission, "stage", SubmissionStage.RESUBMITTED);

        submission.transitionTo(
                SubmissionStage.IMPROVEMENT_REQUESTED,
                Instant.parse("2026-11-04T01:00:00Z")
        );

        assertEquals(SubmissionStage.IMPROVEMENT_REQUESTED, submission.getStage());
    }

    @Test
    void forwardedCaseCannotMoveIntoFactFinding() {
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                null,
                null,
                null,
                null,
                Instant.parse("2026-11-04T00:00:00Z")
        );
        ReflectionTestUtils.setField(submission, "stage", SubmissionStage.FORWARDED);

        // There is no fact-finding step any more: a forwarded brief goes straight to review.
        assertThrows(
                SubmissionConflictException.class,
                () -> submission.transitionTo(
                        SubmissionStage.IN_FACT_FINDING,
                        Instant.parse("2026-11-04T01:00:00Z")
                )
        );
        submission.transitionTo(SubmissionStage.IMPROVEMENT_REQUESTED, Instant.parse("2026-11-04T01:00:00Z"));
        assertEquals(SubmissionStage.IMPROVEMENT_REQUESTED, submission.getStage());
    }

    @Test
    void reviewerAssignmentUpdatesTimestampAndNormalizesSubject() {
        Instant createdAt = Instant.parse("2026-11-04T00:00:00Z");
        Instant assignedAt = Instant.parse("2026-11-04T01:00:00Z");
        Submission submission = new Submission(
                UUID.randomUUID(),
                SubmissionCategory.GENERAL,
                "Public idea",
                "Improve access",
                "Current access is limited",
                "staff-1",
                null,
                null,
                null,
                null,
                createdAt
        );

        submission.assignReviewer(" reviewer-1 ", assignedAt);

        assertEquals("reviewer-1", submission.getAssignedReviewerSubject());
        assertEquals(assignedAt, submission.getUpdatedAt());
    }
}
