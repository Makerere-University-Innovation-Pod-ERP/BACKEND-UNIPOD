package org.unipod.unipoderpbackend.model.training;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;

@Entity
@Table(name = "mentorship_follow_ups")
public class MentorshipFollowUp {
    @Id
    private UUID id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 200)
    private String mentee;

    @Column(nullable = false, length = 200)
    private String mentor;

    @Column(name = "scheduled_date", nullable = false)
    private LocalDate scheduledDate;

    @Column(nullable = false, length = 500)
    private String focus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FollowUpStatus status;

    @Column(nullable = false, length = 2000)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(name = "department_code", nullable = false, length = 32)
    private DepartmentCode departmentCode;

    @Column(name = "program_name", nullable = false, length = 200)
    private String programName;

    @Column(nullable = false, length = 200)
    private String cohort;

    @Column(nullable = false, length = 1000)
    private String outcome;

    @Column(name = "next_steps", nullable = false, length = 1000)
    private String nextSteps;

    @Column(name = "progress_percent", nullable = false)
    private int progressPercent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private FollowUpPriority priority;

    @Column(name = "mentee_user_id")
    private UUID menteeUserId;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MentorshipFollowUp() {
    }

    /**
     * A new follow-up always starts as PENDING_FOLLOW_UP.
     *
     * @param priority optional; defaults to NORMAL
     * @param notes    optional; defaults to empty text
     */
    public MentorshipFollowUp(
            UUID id,
            String title,
            String mentee,
            String mentor,
            LocalDate scheduledDate,
            String focus,
            FollowUpPriority priority,
            String notes,
            Instant now
    ) {
        this(id, title, mentee, mentor, scheduledDate, focus, priority, notes,
                "MULTIMEDIA", "", "", "", "", 0, now);
    }

    public MentorshipFollowUp(
            UUID id,
            String title,
            String mentee,
            String mentor,
            LocalDate scheduledDate,
            String focus,
            FollowUpPriority priority,
            String notes,
            String departmentCode,
            String programName,
            String cohort,
            String outcome,
            String nextSteps,
            int progressPercent,
            Instant now
    ) {
        this(id, title, mentee, mentor, scheduledDate, focus, priority, notes,
                parseDepartmentCode(departmentCode), programName, cohort, outcome, nextSteps, progressPercent, now);
    }

    public MentorshipFollowUp(
            UUID id,
            String title,
            String mentee,
            String mentor,
            LocalDate scheduledDate,
            String focus,
            FollowUpPriority priority,
            String notes,
            DepartmentCode departmentCode,
            String programName,
            String cohort,
            String outcome,
            String nextSteps,
            int progressPercent,
            Instant now
    ) {
        if (scheduledDate == null) {
            throw new InvalidTrainingException("A follow-up needs a scheduled date.");
        }
        if (id == null || now == null) {
            throw new InvalidTrainingException("A follow-up needs an id and a creation time.");
        }
        this.id = id;
        this.title = required(title, "title");
        this.mentee = required(mentee, "mentee");
        this.mentor = required(mentor, "mentor");
        this.focus = required(focus, "focus");
        this.scheduledDate = scheduledDate;
        this.priority = priority == null ? FollowUpPriority.NORMAL : priority;
        this.notes = notes == null ? "" : notes.strip();
        if (departmentCode == null) {
            throw new InvalidTrainingException("The follow-up department is required.");
        }
        this.departmentCode = departmentCode;
        this.programName = optional(programName, 200);
        this.cohort = optional(cohort, 200);
        this.outcome = optional(outcome, 1000);
        this.nextSteps = optional(nextSteps, 1000);
        if (progressPercent < 0 || progressPercent > 100) {
            throw new InvalidTrainingException("Follow-up progress must be between 0 and 100.");
        }
        this.progressPercent = progressPercent;
        this.status = FollowUpStatus.PENDING_FOLLOW_UP;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Moves the follow-up to a new status. Notes are replaced only when given, so a status-only
     * PATCH keeps what is already written. A completed follow-up is closed for good.
     */
    public void update(FollowUpStatus newStatus, String newNotes, Instant now) {
        update(newStatus, newNotes, null, null, null, now);
    }

    public void update(
            FollowUpStatus newStatus,
            String newNotes,
            String newOutcome,
            String newNextSteps,
            Integer newProgressPercent,
            Instant now) {
        if (newStatus == null) {
            throw new InvalidTrainingException("A follow-up status is required.");
        }
        if (status == FollowUpStatus.COMPLETED) {
            throw new TrainingConflictException("This follow-up is already completed.");
        }
        String cleanedNotes = newNotes == null ? notes : newNotes.strip();
        String cleanedOutcome = newOutcome == null ? outcome : optional(newOutcome, 1000);
        String cleanedNextSteps = newNextSteps == null ? nextSteps : optional(newNextSteps, 1000);
        int cleanedProgress = progressPercent;
        if (newProgressPercent != null) {
            if (newProgressPercent < 0 || newProgressPercent > 100) {
                throw new InvalidTrainingException("Follow-up progress must be between 0 and 100.");
            }
            cleanedProgress = newProgressPercent;
        }
        if (status == newStatus
                && notes.equals(cleanedNotes)
                && outcome.equals(cleanedOutcome)
                && nextSteps.equals(cleanedNextSteps)
                && progressPercent == cleanedProgress) {
            return;
        }
        status = newStatus;
        notes = cleanedNotes;
        outcome = cleanedOutcome;
        nextSteps = cleanedNextSteps;
        progressPercent = cleanedProgress;
        updatedAt = now;
    }

    private static DepartmentCode parseDepartmentCode(String departmentCode) {
        if (departmentCode == null || departmentCode.isBlank()) {
            throw new InvalidTrainingException("The follow-up department is required.");
        }
        try {
            return DepartmentCode.fromPath(departmentCode);
        } catch (RuntimeException invalidCode) {
            throw new InvalidTrainingException("Choose a valid follow-up department.");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidTrainingException("The follow-up " + field + " is required.");
        }
        return value.strip();
    }

    private static String optional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String cleanValue = value.strip();
        if (cleanValue.length() > maxLength) {
            throw new InvalidTrainingException("Follow-up details must not exceed " + maxLength + " characters.");
        }
        return cleanValue;
    }

    /** Links the follow-up to the mentee's submitter account; the free-text mentee name stays as the display name. */
    public void linkMentee(UUID userId) {
        this.menteeUserId = userId;
    }

    public UUID getMenteeUserId() {
        return menteeUserId;
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getMentee() {
        return mentee;
    }

    public String getMentor() {
        return mentor;
    }

    public LocalDate getScheduledDate() {
        return scheduledDate;
    }

    public String getFocus() {
        return focus;
    }

    public FollowUpStatus getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public DepartmentCode getDepartmentCode() {
        return departmentCode;
    }

    public String getProgramName() {
        return programName;
    }

    public String getCohort() {
        return cohort;
    }

    public String getOutcome() {
        return outcome;
    }

    public String getNextSteps() {
        return nextSteps;
    }

    public int getProgressPercent() {
        return progressPercent;
    }

    public FollowUpPriority getPriority() {
        return priority;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
