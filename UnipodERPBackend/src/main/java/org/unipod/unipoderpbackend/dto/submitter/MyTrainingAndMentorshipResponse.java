package org.unipod.unipoderpbackend.dto.submitter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.booking.BookingStatus;
import org.unipod.unipoderpbackend.model.training.AttendanceStatus;
import org.unipod.unipoderpbackend.model.training.FollowUpPriority;
import org.unipod.unipoderpbackend.model.training.FollowUpStatus;
import org.unipod.unipoderpbackend.model.training.RegistrationStatus;

/**
 * Everything staff have linked to the signed-in submitter. Mentors' private notes are deliberately
 * left out: the submitter sees outcome and next steps, not the mentor's working notes.
 */
public record MyTrainingAndMentorshipResponse(
        List<FollowUp> followUps,
        List<TrainingSession> trainingSessions,
        List<Booking> bookings) {

    public record FollowUp(
            UUID id,
            String title,
            String mentor,
            LocalDate scheduledDate,
            String focus,
            FollowUpStatus status,
            FollowUpPriority priority,
            String programName,
            String cohort,
            String outcome,
            String nextSteps,
            int progressPercent,
            Instant updatedAt) {
    }

    public record TrainingSession(
            UUID participantId,
            UUID sessionId,
            String title,
            String facilitator,
            Instant startsAt,
            Instant endsAt,
            String venue,
            RegistrationStatus status,
            AttendanceStatus attendance,
            boolean passed,
            int fee) {
    }

    public record Booking(
            UUID id,
            String reference,
            String facilityName,
            String purpose,
            Instant startsAt,
            Instant endsAt,
            BookingStatus status) {
    }
}
