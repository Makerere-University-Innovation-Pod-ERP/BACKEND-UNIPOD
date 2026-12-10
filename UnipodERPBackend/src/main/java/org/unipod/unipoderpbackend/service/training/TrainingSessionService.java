package org.unipod.unipoderpbackend.service.training;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.training.CreateSessionRequest;
import org.unipod.unipoderpbackend.dto.training.RegisterParticipantRequest;
import org.unipod.unipoderpbackend.dto.training.SessionResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateSessionRequest;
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
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService;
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
    private final SubmitterDirectoryService submitters;
    private final NotificationService notifications;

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
            EntityManager entityManager,
            SubmitterDirectoryService submitters,
            NotificationService notifications) {
        this.submitters = submitters;
        this.notifications = notifications;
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
        Facility facility = requireAvailableFacility(
                request.facilityId(), request.capacity(), sessionStartsAt, sessionEndsAt, actor, null);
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

    @Transactional
    public SessionResponse update(UUID id, UpdateSessionRequest request, Actor actor) {
        TrainingSession session = sessions.findByIdForUpdate(id)
                .orElseThrow(TrainingNotFoundException::session);
        requireMultimediaDepartment(actor, session.getDepartmentId());
        Instant now = clock.instant();
        if (session.hasEndedAt(now)) {
            throw new TrainingConflictException("A finished session cannot be edited.");
        }
        Instant startsAt = request.date().toInstant();
        Instant endsAt = request.endsAt() == null
                ? startsAt.plus(TrainingSession.DEFAULT_DURATION)
                : request.endsAt().toInstant();
        Integer requestedFee = request.fee();
        int fee = requestedFee == null ? session.getFee() : requestedFee;
        int studentFee = request.studentFee() == null
                ? (requestedFee == null ? session.getStudentFee() : fee)
                : request.studentFee();
        int publicFee = request.publicFee() == null
                ? (requestedFee == null ? session.getPublicFee() : fee)
                : request.publicFee();
        boolean safetyCourse = request.safetyCourse() == null
                ? session.isSafetyCourse() : request.safetyCourse();
        long seatsHeld = participants.countSeats(id);
        if (request.capacity() < seatsHeld) {
            throw new TrainingConflictException(
                    "Capacity cannot be lower than the " + seatsHeld + " seats already taken.");
        }
        if (seatsHeld > 0 && (fee != session.getFee() || studentFee != session.getStudentFee()
                || publicFee != session.getPublicFee() || safetyCourse != session.isSafetyCourse())) {
            throw new TrainingConflictException("Fees cannot change after participants have registered.");
        }
        lockInstructor(request.facilitator());
        if (sessions.existsInstructorConflictExcluding(request.facilitator(), startsAt, endsAt, id)) {
            throw new TrainingConflictException("The facilitator already has a training session at this time.");
        }
        instructorAvailability.requireAvailable(
                session.getDepartmentId(), request.facilitator(), startsAt, endsAt);
        UUID facilityId = request.facilityId() == null ? session.getFacilityId() : request.facilityId();
        Facility facility = requireAvailableFacility(
                facilityId, request.capacity(), startsAt, endsAt, actor, id);
        Map<String, Object> before = sessionSnapshot(session);
        session.updateDetails(
                request.title(),
                request.facilitator(),
                startsAt,
                endsAt,
                request.capacity(),
                facility == null ? request.venue() : facility.getName(),
                request.description() == null ? session.getDescription() : request.description(),
                fee,
                studentFee,
                publicFee,
                request.track() == null ? session.getTrack() : request.track(),
                request.modules() == null ? session.getModules() : request.modules(),
                request.certificateTitle() == null ? session.getCertificateTitle() : request.certificateTitle(),
                facilityId,
                safetyCourse,
                request.publish() == null ? session.isPublished() : request.publish(),
                now);
        sessions.saveAndFlush(session);
        audit.log(new AuditEvent(
                actor,
                "training.session.updated",
                SESSION_ENTITY,
                session.getId(),
                before,
                sessionSnapshot(session),
                session.getDepartmentId()));
        return SessionResponse.from(
                session, participants.findActiveBySessionIds(List.of(id)), now, clock.getZone());
    }

    @Transactional
    public void delete(UUID id, Actor actor) {
        TrainingSession session = sessions.findByIdForUpdate(id)
                .orElseThrow(TrainingNotFoundException::session);
        requireMultimediaDepartment(actor, session.getDepartmentId());
        if (participants.existsBySessionId(id)) {
            throw new TrainingConflictException(
                    "This session has participant records and cannot be deleted. Cancel registrations instead.");
        }
        Map<String, Object> before = sessionSnapshot(session);
        sessions.delete(session);
        sessions.flush();
        audit.log(new AuditEvent(
                actor,
                "training.session.deleted",
                SESSION_ENTITY,
                id,
                before,
                null,
                session.getDepartmentId()));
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
        ApiUser submitter = request.submitterId() == null ? null : submitters.requireSubmitter(request.submitterId());
        if (submitter != null && participants.existsActiveSubmitter(sessionId, submitter.getId())) {
            throw new TrainingConflictException("This submitter is already registered for the session.");
        }
        AccountKind participantType = request.participantType() == null
                ? AccountKind.PUBLIC : request.participantType();
        int fee = session.feeFor(participantType);
        String contactEmail = request.contactEmail() != null && !request.contactEmail().isBlank()
                ? request.contactEmail()
                : (submitter == null ? null : submitter.getEmail());
        if (fee > 0 && (contactEmail == null || contactEmail.isBlank())) {
            throw new InvalidTrainingException("An email address is required to issue the payment invoice.");
        }
        TrainingParticipant participant = new TrainingParticipant(
                UUID.randomUUID(),
                sessionId,
                request.name(),
                regNumber,
                request.department(),
                contactEmail,
                participantType,
                fee,
                now);
        if (submitter != null) {
            participant.linkSubmitter(submitter.getId());
        }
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
                    contactEmail.trim(),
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
                        "capacity", session.getCapacity(),
                        "submitterLinked", submitter != null),
                session.getDepartmentId()));
        if (submitter != null) {
            notifications.publish(new NotificationEvent(
                    NotificationType.TRAINING_REGISTERED,
                    Set.of(submitter.getEmail()),
                    "You are registered for a training session",
                    "You have been registered for \"" + session.getTitle() + "\"."
                            + (fee > 0 ? " Payment is required to confirm your seat." : ""),
                    SESSION_ENTITY,
                    sessionId));
        }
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

    private Facility requireAvailableFacility(
            UUID facilityId,
            int capacity,
            Instant startsAt,
            Instant endsAt,
            Actor actor,
            UUID excludeSessionId) {
        if (facilityId == null) {
            if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER) {
                throw new InvalidTrainingException("Choose a Multimedia facility for this training session.");
            }
            return null;
        }
        Facility facility = facilities.findByIdForUpdate(facilityId)
                .orElseThrow(() -> new InvalidTrainingException("Choose an existing facility."));
        if (facility.getStatus() == FacilityStatus.MAINTENANCE) {
            throw new TrainingConflictException("The selected facility is under maintenance.");
        }
        if (capacity > facility.getCapacity()) {
            throw new InvalidTrainingException("Session capacity cannot exceed the selected facility capacity.");
        }
        if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER
                && !"MULTIMEDIA".equalsIgnoreCase(facility.getDepartment())) {
            throw new AccessDeniedException("The Multimedia Officer can only use Multimedia facilities.");
        }
        List<BookingStatus> blockingStatuses = List.of(
                BookingStatus.PENDING, BookingStatus.APPROVED, BookingStatus.CHECKED_IN, BookingStatus.OUT);
        boolean sessionConflict = excludeSessionId == null
                ? sessions.existsFacilityConflict(facility.getId(), startsAt, endsAt)
                : sessions.existsFacilityConflictExcluding(facility.getId(), startsAt, endsAt, excludeSessionId);
        if (bookings.existsConflict(facility.getId(), blockingStatuses, startsAt, endsAt)
                || !timetable.findOverlapping(facility.getId(), startsAt, endsAt).isEmpty()
                || sessionConflict) {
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
