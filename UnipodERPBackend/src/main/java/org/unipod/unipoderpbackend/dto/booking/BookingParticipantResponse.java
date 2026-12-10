package org.unipod.unipoderpbackend.dto.booking;

import java.util.UUID;

public record BookingParticipantResponse(UUID id, String email, String fullName) {
}
