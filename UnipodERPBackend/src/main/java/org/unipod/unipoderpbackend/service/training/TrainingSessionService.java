package org.unipod.unipoderpbackend.service.training;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.training.CreateSessionRequest;
import org.unipod.unipoderpbackend.dto.training.RegisterParticipantRequest;
import org.unipod.unipoderpbackend.dto.training.SessionResponse;
import org.unipod.unipoderpbackend.dto.finance.CreateInvoiceRequest;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.exception.training.TrainingNotFoundException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.model.training.TrainingSession;
import org.unipod.unipoderpbackend.model.training.TrainingTrack;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.booking.BookingStatus;
import org.unipod.unipoderpbackend.model.booking.Facility;
import org.unipod.unipoderpbackend.model.booking.FacilityStatus;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.repository.booking.FacilityRepository;
import org.unipod.unipoderpbackend.repository.operations.TimetableBlockRepository;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.config.ConfigService;
import org.unipod.unipoderpbackend.service.finance.InvoiceService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.rules.RuleAcceptanceService;

@Service
public class TrainingSessionService {
    private static final String SESSION_ENTITY = "training_session";
    private static final String PARTICIPANT_ENTITY = "training_participant";

    private final TrainingSessionRepository sessions;
    private final TrainingParticipantRepository participants;
    private final ConfigService config;
    private final AuditService audit;
    private final Clock clock;
    private final InvoiceService invoices;
    private final DepartmentAccess departmentAccess;
    private final RuleAcceptanceService ruleAcceptance;
    private final BookingRepository bookings;
    private final FacilityRepository facilities;
    private final TimetableBlockRepository timetable;
    private final TrainingInstructorAvailabilityService instructorAvailability;
    private final EntityManager entityManager;

    public TrainingSessionService(
            TrainingSessionRepository sessions,
            TrainingParticipantRepository participants,
            ConfigService config,
            AuditService audit,
            Clock clock,
            InvoiceService invoices,
            DepartmentAccess departmentAccess,
            RuleAcceptanceService ruleAcceptance,
            BookingRepository bookings,
            FacilityRepository facilities,
            TimetableBlockRepository timetable,
            TrainingInstructorAvailabilityService instructorAvailability,
            EntityManager entityManager) {
        this.sessions = sessions;
        this.participants = participants;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
        this.invoices = invoices;
        this.departmentAccess = departmentAccess;
        this.ruleAcceptance = ruleAcceptance;
        this.bookings = bookings;
        this.facilities = facilities;
        this.timetable = timetable;
        this.instructorAvailability = instructorAvailability;
        this.entityManager = entityManager;
    }

    @Transactional
    public SessionResponse create(CreateSessionRequest request, Actor actor) {
        requireMultimediaDepartment(actor, request.departmentId());
        // The department list is cached for a minute; reload it so a department deactivated a moment ago
        // is refused. The foreign key only proves the row exists, not that it is still active.
        config.refresh();
        boolean activeDepartment = config.departments().stream()
                .anyMatch(department -> department.id().equals(request.departmentId()));
        if (!activeDepartment) {
            throw unknownDepartment();
        }
        Instant sessionStartsAt = request.date().toInstant();
        Instant sessionEndsAt = request.endsAt() == null
                ? sessionStartsAt.plus(TrainingSession.DEFAULT_DURATION)
                : request.endsAt().toInstant();
        lockInstructor(request.facilitator());
        if (sessions.existsInstructorConflict(request.facilitator(), sessionStartsAt, sessionEndsAt)) {
            throw new TrainingConflictException("The facilitator already has a training session at this time.");
        }
        instructorAvailability.requireAvailable(
                request.departmentId(), request.facilitator(), sessionStartsAt, sessionEndsAt);
        Facility facility = requireAvailableFacility(request, actor);
        Instant now = clock.instant();
        TrainingSession session = new TrainingSession(
                UUID.randomUUID(),
                request.departmentId(),
                request.title(),
                request.facilitator(),
                request.date().toInstant(),
                request.endsAt() == null ? null : request.endsAt().toInstant(),
                request.capacity(),
                facility == null ? request.venue() : facility.getName(),
                request.description(),
                request.fee() == null ? 0 : request.fee(),
                request.studentFee() == null ? (request.fee() == null ? 0 : request.fee()) : request.studentFee(),
                request.publicFee() == null ? (request.fee() == null ? 0 : request.fee()) : request.publicFee(),
                request.track() == null ? TrainingTrack.OTHER : request.track(),
                request.modules(),
                request.certificateTitle(),
                request.facilityId(),
                Boolean.TRUE.equals(request.safetyCourse()),
                request.publish() == null || request.publish(),
                now);
        try {
            sessions.saveAndFlush(session);
        } catch (DataIntegrityViolationException departmentRemoved) {
            throw unknownDepartment();
        }
        audit.log(new AuditEvent(
                actor,
                "training.session.created",
                SESSION_ENTITY,
                session.getId(),
                null,
                sessionSnapshot(session),
                session.getDepartmentId()));
        return SessionResponse.from(session, List.of(), now, clock.getZone());
    }

    /**
     * Takes the session row lock before counting, so two requests for the last seat are served one
     * after the other and the second sees the seat gone (D-007).
     */
    @Transactional
    public SessionResponse registerParticipant(UUID sessionId, RegisterParticipantRequest request, Actor actor) {
        TrainingSession session = sessions.findByIdForUpdate(sessionId)
                .orElseThrow(TrainingNotFoundException::session);
        requireMultimediaDepartment(actor, session.getDepartmentId());
        ruleAcceptance.requireCurrentAcceptance(session.getDepartmentId(), request.acceptedRulesVersion());
        Instant now = clock.instant();
        if (session.hasEndedAt(now)) {
            throw new TrainingConflictException("Registration is closed for this session.");
        }
        String regNumber = request.regNumber().strip();
        if (participants.existsActiveRegNumber(sessionId, regNumber)) {
            throw regNumberTaken();
        }
        long seatsHeld = participants.countSeats(sessionId);
        if (seatsHeld >= session.getCapacity()) {
            throw new TrainingConflictException("This session is full.");
        }
        AccountKind participantType = request.participantType() == null
                ? AccountKind.PUBLIC : request.participantType();
        int fee = session.feeFor(participantType);
        if (fee > 0 && (request.contactEmail() == null || request.contactEmail().isBlank())) {
            throw new InvalidTrainingException("An email address is required to issue the payment invoice.");
        }
        TrainingParticipant participant = new TrainingParticipant(
                UUID.randomUUID(),
                sessionId,
                request.name(),
                regNumber,
                request.department(),
                request.contactEmail(),
                participantType,
                fee,
                now);
        try {
            participants.saveAndFlush(participant);
        } catch (DataIntegrityViolationException duplicate) {
            // The lock already serialises registrations; the unique index is the last line of defence.
            throw regNumberTaken();
        }
        if (fee > 0) {
            String departmentName = config.departments().stream()
                    .filter(department -> department.id().equals(session.getDepartmentId()))
                    .map(department -> department.name())
                    .findFirst()
                    .orElse("Multimedia");
            var invoice = invoices.create(new CreateInvoiceRequest(
                    request.contactEmail().trim(),
                    request.name().trim(),
                    departmentName,
                    "Training registration: " + session.getTitle(),
                    fee,
                    InvoiceSourceType.SESSION,
                    participant.getId().toString()), actor.email());
            participant.attachInvoice(invoice.id());
            participants.saveAndFlush(participant);
        }
        audit.log(new AuditEvent(
                actor,
                "training.participant.registered",
                PARTICIPANT_ENTITY,
                participant.getId(),
                null,
                // Ids, status and counts only: names, emails and registration numbers stay out of the audit log (D-027).
                Map.of(
                        "sessionId", sessionId.toString(),
                        "status", participant.getStatus().name(),
                        "seatsHeld", seatsHeld + 1,
                        "capacity", session.getCapacity()),
                session.getDepartmentId()));
        return SessionResponse.from(
                session, participants.findActiveBySessionIds(List.of(sessionId)), now, clock.getZone());
    }

    // The facilitator is a named person, so audit snapshots leave the name out (D-027).
    private static Map<String, Object> sessionSnapshot(TrainingSession session) {
        return Map.of(
                "title", session.getTitle(),
                "startsAt", session.getStartsAt().toString(),
                "endsAt", session.getEndsAt().toString(),
                "capacity", session.getCapacity(),
                "fee", session.getFee(),
                "safetyCourse", session.isSafetyCourse(),
                "published", session.isPublished());
    }

    private void requireMultimediaDepartment(Actor actor, UUID departmentId) {
        if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER
                && !departmentAccess.requireSector(DepartmentCode.MULTIMEDIA).equals(departmentId)) {
            throw new AccessDeniedException("The Multimedia Officer can only manage the Multimedia department.");
        }
    }

    private Facility requireAvailableFacility(CreateSessionRequest request, Actor actor) {
        if (request.facilityId() == null) {
            if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER) {
                throw new InvalidTrainingException("Choose a Multimedia facility for this training session.");
            }
            return null;
        }
        Facility facility = facilities.findByIdForUpdate(request.facilityId())
                .orElseThrow(() -> new InvalidTrainingException("Choose an existing facility."));
        if (facility.getStatus() == FacilityStatus.MAINTENANCE) {
            throw new TrainingConflictException("The selected facility is under maintenance.");
        }
        if (request.capacity() > facility.getCapacity()) {
            throw new InvalidTrainingException("Session capacity cannot exceed the selected facility capacity.");
        }
        if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER
                && !"MULTIMEDIA".equalsIgnoreCase(facility.getDepartment())) {
            throw new AccessDeniedException("The Multimedia Officer can only use Multimedia facilities.");
        }
        Instant startsAt = request.date().toInstant();
        Instant endsAt = request.endsAt() == null
                ? startsAt.plus(TrainingSession.DEFAULT_DURATION)
                : request.endsAt().toInstant();
        List<BookingStatus> blockingStatuses = List.of(
                BookingStatus.PENDING, BookingStatus.APPROVED, BookingStatus.CHECKED_IN, BookingStatus.OUT);
        if (bookings.existsConflict(facility.getId(), blockingStatuses, startsAt, endsAt)
                || !timetable.findOverlapping(facility.getId(), startsAt, endsAt).isEmpty()
                || sessions.existsFacilityConflict(facility.getId(), startsAt, endsAt)) {
            throw new TrainingConflictException(
                    "The selected facility already has a booking, class or training session at this time.");
        }
        return facility;
    }

    private void lockInstructor(String facilitator) {
        String normalized = facilitator == null ? "" : facilitator.strip().toLowerCase(Locale.ROOT);
        entityManager.createNativeQuery("select pg_advisory_xact_lock(hashtext(:key))")
                .setParameter("key", "training-instructor:" + normalized)
                .getSingleResult();
    }

    private static InvalidTrainingException unknownDepartment() {
        return new InvalidTrainingException("Choose an active department.");
    }

    private static TrainingConflictException regNumberTaken() {
        return new TrainingConflictException("This registration number is already registered for this session.");
    }
}
