package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.training.FollowUpPriority;

/**
 * {@code priority} defaults to NORMAL, {@code notes}, {@code programName}, {@code cohort},
 * {@code outcome}, and {@code nextSteps} default to blank text, {@code progressPercent}
 * defaults to 0, and the status always starts as PENDING_FOLLOW_UP.
 */
public record CreateFollowUpRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 200) String mentee,
        @NotBlank @Size(max = 200) String mentor,
        @NotNull LocalDate scheduledDate,
        @NotBlank @Size(max = 500) String focus,
        FollowUpPriority priority,
        @Size(max = 2000) String notes,
        @Size(max = 200) String programName,
        @Size(max = 200) String cohort,
        @Size(max = 1000) String outcome,
        @Size(max = 1000) String nextSteps,
        @Min(0) @Max(100) Integer progressPercent,
        UUID menteeUserId) {

    /** Compatibility constructor for callers that do not link a submitter account. */
    public CreateFollowUpRequest(
            String title, String mentee, String mentor, LocalDate scheduledDate, String focus,
            FollowUpPriority priority, String notes, String programName, String cohort,
            String outcome, String nextSteps, Integer progressPercent) {
        this(title, mentee, mentor, scheduledDate, focus, priority, notes, programName, cohort,
                outcome, nextSteps, progressPercent, null);
    }
}
