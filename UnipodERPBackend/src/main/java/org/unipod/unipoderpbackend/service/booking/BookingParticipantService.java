package org.unipod.unipoderpbackend.service.booking;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.booking.BookingParticipantResponse;
import org.unipod.unipoderpbackend.exception.booking.BookingNotFoundException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.BookingParticipant;
import org.unipod.unipoderpbackend.model.notification.NotificationEntityTypes;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.booking.BookingParticipantRepository;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService;

/** Which submitter accounts take part in a booking, e.g. the guests of a podcast recording. */
@Service
public class BookingParticipantService {
    private static final String ENTITY = "booking_participants";

    private final BookingRepository bookings;
    private final BookingParticipantRepository participants;
    private final ApiUserRepository users;
    private final SubmitterDirectoryService submitters;
    private final NotificationService notifications;
    private final DepartmentLookup departments;
    private final AuditService audit;
    private final Clock clock;

    public BookingParticipantService(
            BookingRepository bookings,
            BookingParticipantRepository participants,
            ApiUserRepository users,
            SubmitterDirectoryService submitters,
            NotificationService notifications,
            DepartmentLookup departments,
            AuditService audit,
            Clock clock) {
        this.bookings = bookings;
        this.participants = participants;
        this.users = users;
        this.submitters = submitters;
        this.notifications = notifications;
        this.departments = departments;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<BookingParticipantResponse> list(UUID bookingId, Actor actor) {
        Booking booking = bookings.findById(bookingId).orElseThrow(() -> new BookingNotFoundException(bookingId));
        requireScope(actor, booking);
        return describe(participants.findByBookingId(bookingId));
    }

    @Transactional
    public List<BookingParticipantResponse> replace(UUID bookingId, Set<UUID> submitterIds, Actor actor) {
        Booking booking = bookings.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new BookingNotFoundException(bookingId));
        requireScope(actor, booking);
        Set<UUID> wanted = new HashSet<>(submitterIds);
        Map<UUID, ApiUser> accounts = wanted.stream()
                .collect(Collectors.toMap(id -> id, submitters::requireSubmitter));
        List<BookingParticipant> current = participants.findByBookingId(bookingId);
        Set<UUID> existing = current.stream().map(BookingParticipant::getUserId).collect(Collectors.toSet());

        List<BookingParticipant> removed = current.stream()
                .filter(participant -> !wanted.contains(participant.getUserId()))
                .toList();
        participants.deleteAll(removed);
        Set<UUID> added = new HashSet<>(wanted);
        added.removeAll(existing);
        participants.saveAll(added.stream()
                .map(userId -> new BookingParticipant(bookingId, userId, clock.instant()))
                .toList());
        participants.flush();

        if (!added.isEmpty() || !removed.isEmpty()) {
            audit.log(AuditEvent.changed(actor, "booking.participants.changed", ENTITY, bookingId,
                    Map.of("count", existing.size()),
                    Map.of("count", wanted.size(), "added", added.size(), "removed", removed.size())));
        }
        if (!added.isEmpty()) {
            Set<String> emails = added.stream().map(id -> accounts.get(id).getEmail()).collect(Collectors.toSet());
            notifications.publish(new NotificationEvent(
                    NotificationType.BOOKING_PARTICIPANT_ADDED,
                    emails,
                    "You were added to a booking: " + booking.getReference(),
                    "You have been added as a participant for " + booking.getFacility().getName()
                            + " on " + booking.getStartsAt() + ".",
                    NotificationEntityTypes.BOOKING,
                    bookingId));
        }
        return describe(participants.findByBookingId(bookingId));
    }

    private List<BookingParticipantResponse> describe(List<BookingParticipant> rows) {
        Map<UUID, ApiUser> byId = users.findAllById(rows.stream().map(BookingParticipant::getUserId).toList())
                .stream().collect(Collectors.toMap(ApiUser::getId, user -> user));
        return rows.stream()
                .map(row -> byId.get(row.getUserId()))
                .filter(java.util.Objects::nonNull)
                .map(user -> new BookingParticipantResponse(user.getId(), user.getEmail(), user.getFullName()))
                .toList();
    }

    private void requireScope(Actor actor, Booking booking) {
        if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER
                && !departments.isDepartmentName(DepartmentCode.MULTIMEDIA, booking.getFacility().getDepartment())) {
            throw new AccessDeniedException("The booking is outside your department.");
        }
    }
}
