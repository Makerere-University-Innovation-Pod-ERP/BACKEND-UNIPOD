package org.unipod.unipoderpbackend.model.training;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "training_instructor_availability")
public class TrainingInstructorAvailability {
    @Id
    private UUID id;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(nullable = false, length = 200)
    private String facilitator;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", nullable = false, length = 9)
    private DayOfWeek dayOfWeek;

    @Column(name = "starts_at", nullable = false)
    private LocalTime startsAt;

    @Column(name = "ends_at", nullable = false)
    private LocalTime endsAt;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_by", nullable = false, length = 254)
    private String createdBy;

    protected TrainingInstructorAvailability() {
    }

    public TrainingInstructorAvailability(
            UUID id,
            UUID departmentId,
            String facilitator,
            DayOfWeek dayOfWeek,
            LocalTime startsAt,
            LocalTime endsAt,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String createdBy) {
        this.id = id;
        this.departmentId = departmentId;
        this.facilitator = facilitator.strip();
        this.dayOfWeek = dayOfWeek;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
        this.createdBy = createdBy;
        this.active = true;
    }

    public void update(
            String facilitator,
            DayOfWeek dayOfWeek,
            LocalTime startsAt,
            LocalTime endsAt,
            LocalDate effectiveFrom,
            LocalDate effectiveTo) {
        this.facilitator = facilitator.strip();
        this.dayOfWeek = dayOfWeek;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
    }

    public UUID getId() { return id; }
    public UUID getDepartmentId() { return departmentId; }
    public String getFacilitator() { return facilitator; }
    public DayOfWeek getDayOfWeek() { return dayOfWeek; }
    public LocalTime getStartsAt() { return startsAt; }
    public LocalTime getEndsAt() { return endsAt; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public boolean isActive() { return active; }
    public String getCreatedBy() { return createdBy; }
}
