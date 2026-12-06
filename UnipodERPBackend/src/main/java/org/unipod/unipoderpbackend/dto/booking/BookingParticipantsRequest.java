package org.unipod.unipoderpbackend.dto.booking;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;
import java.util.UUID;

/** The complete set of submitter accounts taking part in a booking; send an empty set to clear it. */
public record BookingParticipantsRequest(@NotNull @Size(max = 20) Set<UUID> submitterIds) {
}
