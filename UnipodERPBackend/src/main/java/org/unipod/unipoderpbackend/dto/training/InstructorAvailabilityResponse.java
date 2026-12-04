package org.unipod.unipoderpbackend.dto.training;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.training.TrainingInstructorAvailability;

public record InstructorAvailabilityResponse(
        UUID id,
        String facilitator,
        DayOfWeek dayOfWeek,
        LocalTime startsAt,
        LocalTime endsAt,
        LocalDate effectiveFrom,
        LocalDate effectiveTo) {

    public static InstructorAvailabilityResponse from(TrainingInstructorAvailability availability) {
        return new InstructorAvailabilityResponse(
                availability.getId(),
                availability.getFacilitator(),
                availability.getDayOfWeek(),
                availability.getStartsAt(),
                availability.getEndsAt(),
                availability.getEffectiveFrom(),
                availability.getEffectiveTo());
    }
}
