package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.unipod.unipoderpbackend.dto.sector.SectorFilterOption;
import org.unipod.unipoderpbackend.dto.training.CreateSessionRequest;
import org.unipod.unipoderpbackend.dto.training.UpdateSessionRequest;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.booking.Facility;
import org.unipod.unipoderpbackend.model.booking.FacilityStatus;
import org.unipod.unipoderpbackend.model.training.TrainingSession;
import org.unipod.unipoderpbackend.model.training.TrainingTrack;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.repository.booking.FacilityRepository;
import org.unipod.unipoderpbackend.repository.operations.TimetableBlockRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.config.ConfigService;
import org.unipod.unipoderpbackend.service.finance.InvoiceService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.rules.RuleAcceptanceService;

@ExtendWith(MockitoExtension.class)
class TrainingSessionServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T06:00:00Z");
    private static final OffsetDateTime START = OffsetDateTime.ofInstant(NOW.plusSeconds(86400), ZoneOffset.UTC);

    @Mock
    private TrainingSessionRepository sessions;
    @Mock
    private TrainingParticipantRepository participants;
    @Mock
    private ConfigService config;
    @Mock
    private AuditService audit;
    @Mock
    private InvoiceService invoices;
    @Mock
    private DepartmentAccess departmentAccess;
    @Mock
    private RuleAcceptanceService ruleAcceptance;
    @Mock
    private BookingRepository bookings;
    @Mock
    private FacilityRepository facilities;
    @Mock
    private TimetableBlockRepository timetable;
    @Mock
    private TrainingInstructorAvailabilityService instructorAvailability;
    @Mock
    private EntityManager entityManager;
    @Mock
    private Query query;

    private TrainingSessionService service;
    private final UUID departmentId = UUID.randomUUID();
    private final UUID facilityId = UUID.randomUUID();

    @BeforeEach
    void createService() {
        service = new TrainingSessionService(
                sessions,
                participants,
                config,
                audit,
                Clock.fixed(NOW, ZoneOffset.UTC),
                invoices,
                departmentAccess,
                ruleAcceptance,
                bookings,
                facilities,
                timetable,
                instructorAvailability,
                entityManager,
                org.mockito.Mockito.mock(org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService.class),
                org.mockito.Mockito.mock(org.unipod.unipoderpbackend.service.notification.NotificationService.class));
    }

    @Test
    void rejectsCapacityGreaterThanFacilityCapacity() {
        when(entityManager.createNativeQuery(org.mockito.ArgumentMatchers.anyString())).thenReturn(query);
        when(query.setParameter(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(query);
        when(query.getSingleResult()).thenReturn(null);
        when(config.departments()).thenReturn(List.of(new SectorFilterOption(departmentId, "Multimedia")));
        when(sessions.existsInstructorConflict(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);
        Facility facility = new Facility(
                facilityId, "Studio", "Building A", 8, FacilityStatus.AVAILABLE, "MULTIMEDIA",
                "admin@example.test", NOW);
        when(facilities.findByIdForUpdate(facilityId)).thenReturn(java.util.Optional.of(facility));

        assertThrows(InvalidTrainingException.class,
                () -> service.create(request(9), administrator()));

        verify(sessions, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
        verify(bookings, never()).existsConflict(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void refusesToEditAFinishedSession() {
        TrainingSession session = session(NOW.minusSeconds(7200), NOW.minusSeconds(3600), 10);
        when(sessions.findByIdForUpdate(session.getId())).thenReturn(java.util.Optional.of(session));

        assertThrows(TrainingConflictException.class,
                () -> service.update(session.getId(), updateRequest(START, 10, null), administrator()));

        verify(sessions, never()).saveAndFlush(any());
    }

    @Test
    void refusesToShrinkCapacityBelowTheSeatsAlreadyTaken() {
        TrainingSession session = session(START.toInstant(), START.plusHours(2).toInstant(), 10);
        when(sessions.findByIdForUpdate(session.getId())).thenReturn(java.util.Optional.of(session));
        when(participants.countSeats(session.getId())).thenReturn(5L);

        assertThrows(TrainingConflictException.class,
                () -> service.update(session.getId(), updateRequest(START, 4, null), administrator()));

        verify(sessions, never()).saveAndFlush(any());
    }

    @Test
    void refusesToChangeFeesAfterParticipantsRegistered() {
        TrainingSession session = session(START.toInstant(), START.plusHours(2).toInstant(), 10);
        when(sessions.findByIdForUpdate(session.getId())).thenReturn(java.util.Optional.of(session));
        when(participants.countSeats(session.getId())).thenReturn(2L);

        assertThrows(TrainingConflictException.class,
                () -> service.update(session.getId(), updateRequest(START, 10, 5_000), administrator()));

        verify(sessions, never()).saveAndFlush(any());
    }

    @Test
    void refusesToDeleteASessionWithParticipantRows() {
        TrainingSession session = session(START.toInstant(), START.plusHours(2).toInstant(), 10);
        when(sessions.findByIdForUpdate(session.getId())).thenReturn(java.util.Optional.of(session));
        when(participants.existsBySessionId(session.getId())).thenReturn(true);

        assertThrows(TrainingConflictException.class, () -> service.delete(session.getId(), administrator()));

        verify(sessions, never()).delete(any());
        verify(audit, never()).log(any());
    }

    @Test
    void deletesASessionWithoutParticipantRowsAndRecordsIt() {
        TrainingSession session = session(START.toInstant(), START.plusHours(2).toInstant(), 10);
        when(sessions.findByIdForUpdate(session.getId())).thenReturn(java.util.Optional.of(session));
        when(participants.existsBySessionId(session.getId())).thenReturn(false);

        service.delete(session.getId(), administrator());

        verify(sessions).delete(session);
        verify(sessions).flush();
        verify(audit).log(any());
    }

    private TrainingSession session(Instant startsAt, Instant endsAt, int capacity) {
        return new TrainingSession(
                UUID.randomUUID(), departmentId, "Workshop", "Facilitator", startsAt, endsAt, capacity,
                "Studio", "", 0, false, true, NOW);
    }

    private UpdateSessionRequest updateRequest(OffsetDateTime date, int capacity, Integer fee) {
        return new UpdateSessionRequest(
                "Workshop", "Facilitator", date, null, capacity, "Studio", "", fee, null, null,
                null, null, TrainingTrack.OTHER, null, null, null);
    }

    private CreateSessionRequest request(int capacity) {
        return new CreateSessionRequest(
                "Workshop",
                "Facilitator",
                START,
                null,
                capacity,
                "Studio",
                "",
                departmentId,
                0,
                false,
                true,
                null,
                null,
                null,
                null,
                null,
                facilityId);
    }

    private static Actor administrator() {
        return new Actor("admin@example.test", ApiUserRole.ADMINISTRATOR, Set.of());
    }
}
