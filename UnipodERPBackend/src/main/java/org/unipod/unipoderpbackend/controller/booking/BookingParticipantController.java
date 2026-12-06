package org.unipod.unipoderpbackend.controller.booking;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.booking.BookingParticipantResponse;
import org.unipod.unipoderpbackend.dto.booking.BookingParticipantsRequest;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.booking.BookingParticipantService;

/** Staff link the submitter accounts that take part in a booking (podcast guests, for example). */
@RestController
@RequestMapping("/bookings/{bookingId}/participants")
public class BookingParticipantController {
    private static final String STAFF = "hasAnyRole('ADMINISTRATOR', 'DEPARTMENT_COORDINATOR', 'MULTIMEDIA_OFFICER')";

    private final BookingParticipantService participants;
    private final CurrentActor currentActor;

    public BookingParticipantController(BookingParticipantService participants, CurrentActor currentActor) {
        this.participants = participants;
        this.currentActor = currentActor;
    }

    @GetMapping
    @PreAuthorize(STAFF)
    public List<BookingParticipantResponse> list(@PathVariable UUID bookingId, Authentication authentication) {
        return participants.list(bookingId, currentActor.from(authentication));
    }

    @PutMapping
    @PreAuthorize(STAFF)
    public List<BookingParticipantResponse> replace(
            @PathVariable UUID bookingId,
            @Valid @RequestBody BookingParticipantsRequest request,
            Authentication authentication) {
        return participants.replace(bookingId, request.submitterIds(), currentActor.from(authentication));
    }
}
