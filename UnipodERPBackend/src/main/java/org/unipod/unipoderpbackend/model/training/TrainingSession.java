package org.unipod.unipoderpbackend.model.training;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.model.auth.AccountKind;

@Entity
@Table(name = "training_sessions")
public class TrainingSession {
    // The frontend does not always send an end time, so a session defaults to a two-hour slot.
    public static final Duration DEFAULT_DURATION = Duration.ofHours(2);

    @Id
    private UUID id;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "facility_id")
    private UUID facilityId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 200)
    private String facilitator;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false, length = 200)
    private String venue;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(nullable = false)
    private int fee;

    @Column(name = "student_fee_ugx", nullable = false)
    private int studentFee;

    @Column(name = "public_fee_ugx", nullable = false)
    private int publicFee;

    @Enumerated(EnumType.STRING)
    @Column(name = "training_track", nullable = false, length = 32)
    private TrainingTrack track = TrainingTrack.OTHER;

    @Column(nullable = false, length = 2000)
    private String modules = "";

    @Column(name = "certificate_title", length = 200)
    private String certificateTitle;

    @Column(name = "safety_course", nullable = false)
    private boolean safetyCourse;

    @Column(nullable = false)
    private boolean published;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TrainingSession() {
    }

    /**
     * @param endsAt optional; defaults to two hours after {@code startsAt}
     * @param fee    whole UGX, 0 for a free session
     */
    public TrainingSession(
            UUID id,
            UUID departmentId,
            String title,
            String facilitator,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            String venue,
            String description,
            int fee,
            boolean safetyCourse,
            boolean published,
            Instant now
    ) {
        this(id, departmentId, title, facilitator, startsAt, endsAt, capacity, venue, description,
                fee, fee, fee, TrainingTrack.OTHER, "", null, safetyCourse, published, now);
    }

    public TrainingSession(
            UUID id,
            UUID departmentId,
            String title,
            String facilitator,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            String venue,
            String description,
            int fee,
            int studentFee,
            int publicFee,
            TrainingTrack track,
            String modules,
            String certificateTitle,
            boolean safetyCourse,
            boolean published,
            Instant now
    ) {
        this(id, departmentId, title, facilitator, startsAt, endsAt, capacity, venue, description,
                fee, studentFee, publicFee, track, modules, certificateTitle, null, safetyCourse, published, now);
    }

    public TrainingSession(
            UUID id,
            UUID departmentId,
            String title,
            String facilitator,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            String venue,
            String description,
            int fee,
            int studentFee,
            int publicFee,
            TrainingTrack track,
            String modules,
            String certificateTitle,
            UUID facilityId,
            boolean safetyCourse,
            boolean published,
            Instant now
    ) {
        if (id == null || departmentId == null || startsAt == null || now == null) {
            throw new InvalidTrainingException("A session needs a department and a start time.");
        }
        Instant end = endsAt == null ? startsAt.plus(DEFAULT_DURATION) : endsAt;
        if (!end.isAfter(startsAt)) {
            throw new InvalidTrainingException("A session must end after it starts.");
        }
        if (capacity <= 0) {
            throw new InvalidTrainingException("Capacity must be at least 1.");
        }
        if (fee < 0 || studentFee < 0 || publicFee < 0) {
            throw new InvalidTrainingException("The fee cannot be negative.");
        }
        this.id = id;
        this.departmentId = departmentId;
        this.facilityId = facilityId;
        this.title = required(title, "title");
        this.facilitator = required(facilitator, "facilitator");
        this.venue = required(venue, "venue");
        this.description = description == null ? "" : description.strip();
        this.startsAt = startsAt;
        this.endsAt = end;
        this.capacity = capacity;
        this.fee = fee;
        this.studentFee = studentFee;
        this.publicFee = publicFee;
        this.track = track == null ? TrainingTrack.OTHER : track;
        this.modules = modules == null ? "" : modules.strip();
        this.certificateTitle = certificateTitle == null || certificateTitle.isBlank()
                ? null : certificateTitle.strip();
        this.safetyCourse = safetyCourse;
        this.published = published;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Changes the editable fields. The department never moves, and the caller has already checked that
     * capacity still covers the seats taken and that the facility and facilitator are free.
     */
    public void updateDetails(
            String title,
            String facilitator,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            String venue,
            String description,
            int fee,
            int studentFee,
            int publicFee,
            TrainingTrack track,
            String modules,
            String certificateTitle,
            UUID facilityId,
            boolean safetyCourse,
            boolean published,
            Instant now) {
        if (startsAt == null) {
            throw new InvalidTrainingException("A session needs a start time.");
        }
        Instant end = endsAt == null ? startsAt.plus(DEFAULT_DURATION) : endsAt;
        if (!end.isAfter(startsAt)) {
            throw new InvalidTrainingException("A session must end after it starts.");
        }
        if (capacity <= 0) {
            throw new InvalidTrainingException("Capacity must be at least 1.");
        }
        if (fee < 0 || studentFee < 0 || publicFee < 0) {
            throw new InvalidTrainingException("The fee cannot be negative.");
        }
        this.title = required(title, "title");
        this.facilitator = required(facilitator, "facilitator");
        this.venue = required(venue, "venue");
        this.description = description == null ? "" : description.strip();
        this.startsAt = startsAt;
        this.endsAt = end;
        this.capacity = capacity;
        this.fee = fee;
        this.studentFee = studentFee;
        this.publicFee = publicFee;
        this.track = track == null ? TrainingTrack.OTHER : track;
        this.modules = modules == null ? "" : modules.strip();
        this.certificateTitle = certificateTitle == null || certificateTitle.isBlank()
                ? null : certificateTitle.strip();
        this.facilityId = facilityId;
        this.safetyCourse = safetyCourse;
        this.published = published;
        this.updatedAt = now;
    }

    // Independent of the publish flag: a draft whose time has passed is just as over as a published one.
    public boolean hasEndedAt(Instant now) {
        return !now.isBefore(endsAt);
    }

    public TrainingStatus statusAt(Instant now) {
        if (!published) {
            return TrainingStatus.DRAFT;
        }
        if (now.isBefore(startsAt)) {
            return TrainingStatus.UPCOMING;
        }
        if (now.isBefore(endsAt)) {
            return TrainingStatus.IN_PROGRESS;
        }
        return TrainingStatus.COMPLETED;
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidTrainingException("The session " + field + " is required.");
        }
        return value.strip();
    }

    public UUID getId() {
        return id;
    }

    public UUID getDepartmentId() {
        return departmentId;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public String getTitle() {
        return title;
    }

    public String getFacilitator() {
        return facilitator;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public int getCapacity() {
        return capacity;
    }

    public String getVenue() {
        return venue;
    }

    public String getDescription() {
        return description;
    }

    public int getFee() {
        return fee;
    }

    public int getStudentFee() {
        return studentFee;
    }

    public int getPublicFee() {
        return publicFee;
    }

    public int feeFor(AccountKind accountKind) {
        if (safetyCourse) {
            if (fee > 0) {
                return fee;
            }
            return accountKind == AccountKind.STUDENT ? studentFee : publicFee;
        }
        return accountKind == AccountKind.STUDENT ? studentFee : publicFee;
    }

    public TrainingTrack getTrack() {
        return track;
    }

    public String getModules() {
        return modules;
    }

    public String getCertificateTitle() {
        return certificateTitle;
    }

    public boolean isSafetyCourse() {
        return safetyCourse;
    }

    public boolean isPublished() {
        return published;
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
