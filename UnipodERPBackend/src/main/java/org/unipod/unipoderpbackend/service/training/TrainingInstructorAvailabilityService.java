package org.unipod.unipoderpbackend.service.training;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.training.CreateInstructorAvailabilityRequest;
import org.unipod.unipoderpbackend.dto.training.InstructorAvailabilityResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateInstructorAvailabilityRequest;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.exception.training.TrainingNotFoundException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.training.TrainingInstructorAvailability;
import org.unipod.unipoderpbackend.repository.training.TrainingInstructorAvailabilityRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;

@Service
public class TrainingInstructorAvailabilityService {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");

    private final TrainingInstructorAvailabilityRepository availability;
    private final DepartmentAccess departmentAccess;
    private final AuditService audit;
    private final EntityManager entityManager;

    public TrainingInstructorAvailabilityService(
            TrainingInstructorAvailabilityRepository availability,
            DepartmentAccess departmentAccess,
            AuditService audit,
            EntityManager entityManager) {
        this.availability = availability;
        this.departmentAccess = departmentAccess;
        this.audit = audit;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<InstructorAvailabilityResponse> list(Actor actor) {
        UUID departmentId = multimediaDepartment(actor);
        return availability.findByDepartmentIdOrderByFacilitatorAscDayOfWeekAscStartsAtAsc(departmentId)
                .stream().map(InstructorAvailabilityResponse::from).toList();
    }

    @Transactional
    public InstructorAvailabilityResponse create(CreateInstructorAvailabilityRequest request, Actor actor) {
        UUID departmentId = multimediaDepartment(actor);
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new InvalidTrainingException("An instructor availability window must end after it starts.");
        }
        if (request.effectiveTo() != null && request.effectiveTo().isBefore(request.effectiveFrom())) {
            throw new InvalidTrainingException("The availability end date cannot be before its start date.");
        }
        String facilitator = request.facilitator().strip();
        lockAvailability(departmentId, facilitator, request.dayOfWeek());
        boolean overlaps = availability
                .findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(departmentId, facilitator)
                .stream()
                .filter(existing -> existing.getDayOfWeek() == request.dayOfWeek())
                .filter(existing -> dateRangesOverlap(
                        existing.getEffectiveFrom(), existing.getEffectiveTo(),
                        request.effectiveFrom(), request.effectiveTo()))
                .anyMatch(existing -> request.startsAt().isBefore(existing.getEndsAt())
                        && request.endsAt().isAfter(existing.getStartsAt()));
        if (overlaps) {
            throw new InvalidTrainingException("This instructor already has an overlapping recurring availability window.");
        }
        TrainingInstructorAvailability created = availability.saveAndFlush(new TrainingInstructorAvailability(
                UUID.randomUUID(),
                departmentId,
                facilitator,
                request.dayOfWeek(),
                request.startsAt(),
                request.endsAt(),
                request.effectiveFrom(),
                request.effectiveTo(),
                actor.email()));
        audit.log(new AuditEvent(
                actor,
                "training.instructor_availability.created",
                "training_instructor_availability",
                created.getId(),
                null,
                java.util.Map.of(
                        "dayOfWeek", created.getDayOfWeek().name(),
                        "startsAt", created.getStartsAt().toString(),
                        "endsAt", created.getEndsAt().toString()),
                departmentId));
        return InstructorAvailabilityResponse.from(created);
    }

    @Transactional
    public InstructorAvailabilityResponse update(
            UUID id, UpdateInstructorAvailabilityRequest request, Actor actor) {
        UUID departmentId = multimediaDepartment(actor);
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new InvalidTrainingException("An instructor availability window must end after it starts.");
        }
        if (request.effectiveTo() != null && request.effectiveTo().isBefore(request.effectiveFrom())) {
            throw new InvalidTrainingException("The availability end date cannot be before its start date.");
        }
        TrainingInstructorAvailability existing = availability.findById(id)
                .filter(item -> item.getDepartmentId().equals(departmentId))
                .orElseThrow(TrainingNotFoundException::instructorAvailability);
        String facilitator = request.facilitator().strip();
        lockAvailability(departmentId, facilitator, request.dayOfWeek());
        boolean overlaps = availability
                .findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(departmentId, facilitator)
                .stream()
                .filter(item -> !item.getId().equals(id))
                .filter(item -> item.getDayOfWeek() == request.dayOfWeek())
                .filter(item -> dateRangesOverlap(
                        item.getEffectiveFrom(), item.getEffectiveTo(),
                        request.effectiveFrom(), request.effectiveTo()))
                .anyMatch(item -> request.startsAt().isBefore(item.getEndsAt())
                        && request.endsAt().isAfter(item.getStartsAt()));
        if (overlaps) {
            throw new InvalidTrainingException("This instructor already has an overlapping recurring availability window.");
        }
        Map<String, Object> before = Map.of(
                "dayOfWeek", existing.getDayOfWeek().name(),
                "startsAt", existing.getStartsAt().toString(),
                "endsAt", existing.getEndsAt().toString());
        existing.update(
                facilitator,
                request.dayOfWeek(),
                request.startsAt(),
                request.endsAt(),
                request.effectiveFrom(),
                request.effectiveTo());
        availability.saveAndFlush(existing);
        audit.log(new AuditEvent(
                actor,
                "training.instructor_availability.updated",
                "training_instructor_availability",
                existing.getId(),
                before,
                Map.of(
                        "dayOfWeek", existing.getDayOfWeek().name(),
                        "startsAt", existing.getStartsAt().toString(),
                        "endsAt", existing.getEndsAt().toString()),
                departmentId));
        return InstructorAvailabilityResponse.from(existing);
    }

    @Transactional
    public void delete(UUID id, Actor actor) {
        UUID departmentId = multimediaDepartment(actor);
        TrainingInstructorAvailability existing = availability.findById(id)
                .filter(item -> item.getDepartmentId().equals(departmentId))
                .orElseThrow(TrainingNotFoundException::instructorAvailability);
        availability.delete(existing);
        audit.log(new AuditEvent(
                actor,
                "training.instructor_availability.deleted",
                "training_instructor_availability",
                existing.getId(),
                java.util.Map.of("dayOfWeek", existing.getDayOfWeek().name()),
                null,
                departmentId));
    }

    @Transactional(readOnly = true)
    public void requireAvailable(UUID departmentId, String facilitator, Instant startsAt, Instant endsAt) {
        UUID multimediaId;
        try {
            multimediaId = departmentAccess.requireSector(DepartmentCode.MULTIMEDIA);
        } catch (org.unipod.unipoderpbackend.exception.operations.DepartmentNotSetUpException ignored) {
            return;
        }
        if (!multimediaId.equals(departmentId)) {
            return;
        }
        LocalDate date = LocalDate.ofInstant(startsAt, KAMPALA);
        var start = startsAt.atZone(KAMPALA);
        var end = endsAt.atZone(KAMPALA);
        if (LocalDate.ofInstant(endsAt, KAMPALA).isAfter(date)) {
            throw new InvalidTrainingException("A training session must fit within one instructor availability day.");
        }
        List<TrainingInstructorAvailability> windows =
                availability.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(departmentId, facilitator.strip());
        boolean allowed = windows.stream()
                .filter(window -> window.getDayOfWeek() == start.getDayOfWeek())
                .filter(window -> !date.isBefore(window.getEffectiveFrom()))
                .filter(window -> window.getEffectiveTo() == null || !date.isAfter(window.getEffectiveTo()))
                .anyMatch(window -> !start.toLocalTime().isBefore(window.getStartsAt())
                        && !end.toLocalTime().isAfter(window.getEndsAt()));
        if (!allowed) {
            throw new TrainingConflictException(
                    "The facilitator has no recurring availability covering this day and time.");
        }
    }

    private void lockAvailability(UUID departmentId, String facilitator, java.time.DayOfWeek dayOfWeek) {
        String key = departmentId + ":" + facilitator.toLowerCase(Locale.ROOT) + ":" + dayOfWeek.name();
        entityManager.createNativeQuery("select pg_advisory_xact_lock(hashtext(:key))")
                .setParameter("key", "training-instructor-availability:" + key)
                .getSingleResult();
    }

    private UUID multimediaDepartment(Actor actor) {
        if (actor.role() != ApiUserRole.ADMINISTRATOR
                && actor.role() != ApiUserRole.DEPARTMENT_COORDINATOR
                && actor.role() != ApiUserRole.MULTIMEDIA_OFFICER) {
            throw new AccessDeniedException("Only Multimedia managers can manage instructor availability.");
        }
        departmentAccess.requireManage(actor, DepartmentCode.MULTIMEDIA);
        return departmentAccess.requireSector(DepartmentCode.MULTIMEDIA);
    }

    private static boolean dateRangesOverlap(
            LocalDate startA, LocalDate endA, LocalDate startB, LocalDate endB) {
        return (endA == null || !endA.isBefore(startB))
                && (endB == null || !endB.isBefore(startA));
    }
}
