package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.training.InstructorAvailabilityResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateInstructorAvailabilityRequest;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.training.TrainingInstructorAvailability;
import org.unipod.unipoderpbackend.repository.training.TrainingInstructorAvailabilityRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;

class TrainingInstructorAvailabilityServiceTest {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private static final UUID MULTIMEDIA_ID = UUID.randomUUID();

    private final TrainingInstructorAvailabilityRepository repository =
            mock(TrainingInstructorAvailabilityRepository.class);
    private final DepartmentAccess departmentAccess = mock(DepartmentAccess.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final Query query = mock(Query.class);
    private final TrainingInstructorAvailabilityService service = new TrainingInstructorAvailabilityService(
            repository, departmentAccess, mock(AuditService.class), entityManager);

    @Test
    void acceptsSessionInsideRecurringInstructorWindow() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of(window(LocalTime.of(9, 0), LocalTime.of(17, 0))));

        assertDoesNotThrow(() -> service.requireAvailable(
                MULTIMEDIA_ID,
                "A. Facilitator",
                instant(10, 0),
                instant(12, 0)));
    }

    @Test
    void rejectsSessionOutsideRecurringInstructorWindow() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of(window(LocalTime.of(9, 0), LocalTime.of(17, 0))));

        assertThrows(TrainingConflictException.class, () -> service.requireAvailable(
                MULTIMEDIA_ID,
                "A. Facilitator",
                instant(17, 0),
                instant(18, 0)));
    }

    @Test
    void rejectsSessionBeforeTheAvailabilityEffectiveFromDate() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of(window(
                        DayOfWeek.MONDAY,
                        LocalTime.of(9, 0),
                        LocalTime.of(17, 0),
                        LocalDate.of(2026, 12, 8),
                        null)));

        assertThrows(TrainingConflictException.class, () -> service.requireAvailable(
                MULTIMEDIA_ID,
                "A. Facilitator",
                instant(10, 0),
                instant(12, 0)));
    }

    @Test
    void rejectsSessionAfterTheAvailabilityEffectiveToDate() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of(window(
                        DayOfWeek.MONDAY,
                        LocalTime.of(9, 0),
                        LocalTime.of(17, 0),
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 12, 6))));

        assertThrows(TrainingConflictException.class, () -> service.requireAvailable(
                MULTIMEDIA_ID,
                "A. Facilitator",
                instant(10, 0),
                instant(12, 0)));
    }

    @Test
    void rejectsSessionOnANonMatchingWeekday() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of(window(
                        DayOfWeek.TUESDAY,
                        LocalTime.of(9, 0),
                        LocalTime.of(17, 0),
                        LocalDate.of(2026, 1, 1),
                        null)));

        assertThrows(TrainingConflictException.class, () -> service.requireAvailable(
                MULTIMEDIA_ID,
                "A. Facilitator",
                instant(10, 0),
                instant(12, 0)));
    }

    @Test
    void rejectsAnUpdateWhoseWindowEndsBeforeItStarts() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        UpdateInstructorAvailabilityRequest request = new UpdateInstructorAvailabilityRequest(
                "A. Facilitator", DayOfWeek.MONDAY, LocalTime.of(12, 0), LocalTime.of(11, 0),
                LocalDate.of(2026, 1, 1), null);

        assertThrows(InvalidTrainingException.class,
                () -> service.update(UUID.randomUUID(), request, administrator()));
    }

    @Test
    void updatesAWindowAndRecordsIt() {
        UUID id = UUID.randomUUID();
        TrainingInstructorAvailability existing = new TrainingInstructorAvailability(
                id, MULTIMEDIA_ID, "A. Facilitator", DayOfWeek.MONDAY,
                LocalTime.of(9, 0), LocalTime.of(17, 0),
                LocalDate.of(2026, 1, 1), null, "coordinator@example.test");
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(MULTIMEDIA_ID);
        when(repository.findById(id)).thenReturn(Optional.of(existing));
        when(repository.findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(MULTIMEDIA_ID, "A. Facilitator"))
                .thenReturn(List.of());
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(null);

        InstructorAvailabilityResponse response = service.update(id,
                new UpdateInstructorAvailabilityRequest(
                        "A. Facilitator", DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(12, 0),
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 12, 31)),
                administrator());

        assertEquals(LocalTime.of(10, 0), response.startsAt());
        assertEquals(LocalTime.of(12, 0), response.endsAt());
        assertEquals(LocalDate.of(2026, 2, 1), response.effectiveFrom());
        verify(repository).saveAndFlush(existing);
    }

    private static Actor administrator() {
        return new Actor("admin@example.test", ApiUserRole.ADMINISTRATOR, Set.of());
    }

    private static TrainingInstructorAvailability window(LocalTime from, LocalTime to) {
        return window(DayOfWeek.MONDAY, from, to, LocalDate.of(2026, 1, 1), null);
    }

    private static TrainingInstructorAvailability window(
            DayOfWeek day, LocalTime from, LocalTime to, LocalDate effectiveFrom, LocalDate effectiveTo) {
        return new TrainingInstructorAvailability(
                UUID.randomUUID(), MULTIMEDIA_ID, "A. Facilitator", day,
                from, to, effectiveFrom, effectiveTo, "coordinator@example.test");
    }

    private static Instant instant(int hour, int minute) {
        return LocalDate.of(2026, 12, 7).atTime(hour, minute).atZone(KAMPALA).toInstant();
    }
}
