package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

public record CreateInstructorAvailabilityRequest(
        @NotBlank @Size(max = 200) String facilitator,
        @NotNull DayOfWeek dayOfWeek,
        @NotNull LocalTime startsAt,
        @NotNull LocalTime endsAt,
        @NotNull LocalDate effectiveFrom,
        LocalDate effectiveTo) {
}
