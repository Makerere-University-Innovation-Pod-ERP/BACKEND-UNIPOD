package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.training.MentorshipFollowUpRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;

@ExtendWith(MockitoExtension.class)
class TrainingQueryServiceTest {
    @Mock
    private TrainingSessionRepository sessions;
    @Mock
    private TrainingParticipantRepository participants;
    @Mock
    private MentorshipFollowUpRepository followUps;
    @Mock
    private DepartmentAccess departmentAccess;

    private TrainingQueryService service;
    private final UUID multimediaId = UUID.randomUUID();

    @BeforeEach
    void createService() {
        service = new TrainingQueryService(
                sessions,
                participants,
                followUps,
                Clock.fixed(Instant.parse("2026-12-01T06:00:00Z"), ZoneOffset.UTC),
                departmentAccess);
    }

    @Test
    void multimediaOverviewWithoutAFilterIsStillDepartmentScoped() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(multimediaId);
        when(sessions.findByDepartmentNewestFirst(multimediaId)).thenReturn(List.of());
        when(followUps.findByDepartmentCodeOrderByScheduledDateAscIdAsc(DepartmentCode.MULTIMEDIA))
                .thenReturn(List.of());

        service.overview(null, multimediaActor());

        verify(sessions).findByDepartmentNewestFirst(multimediaId);
        verify(sessions, never()).findAllNewestFirst();
    }

    @Test
    void multimediaOverviewRejectsAnExplicitOtherDepartment() {
        when(departmentAccess.requireSector(DepartmentCode.MULTIMEDIA)).thenReturn(multimediaId);

        assertThrows(AccessDeniedException.class,
                () -> service.overview(UUID.randomUUID(), multimediaActor()));

        verify(sessions, never()).findAllNewestFirst();
        verify(sessions, never()).findByDepartmentNewestFirst(org.mockito.ArgumentMatchers.any());
    }

    private static Actor multimediaActor() {
        return new Actor("multimedia@example.test", ApiUserRole.MULTIMEDIA_OFFICER, Set.of());
    }
}
