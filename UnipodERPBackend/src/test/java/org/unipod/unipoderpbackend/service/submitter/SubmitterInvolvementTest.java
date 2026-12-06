package org.unipod.unipoderpbackend.service.submitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.dto.training.CreateFollowUpRequest;
import org.unipod.unipoderpbackend.dto.training.FollowUpResponse;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.training.MentorshipFollowUp;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.training.MentorshipFollowUpRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.training.MentorshipService;

class SubmitterInvolvementTest {
    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

    private ApiUserRepository users;
    private SubmitterDirectoryService directory;
    private MentorshipFollowUpRepository followUps;
    private NotificationService notifications;
    private MentorshipService mentorship;
    private final Actor officer = new Actor("officer@example.com", ApiUserRole.MULTIMEDIA_OFFICER, Set.of());

    @BeforeEach
    void setUp() {
        users = mock(ApiUserRepository.class);
        directory = new SubmitterDirectoryService(users);
        followUps = mock(MentorshipFollowUpRepository.class);
        notifications = mock(NotificationService.class);
        mentorship = new MentorshipService(followUps, mock(AuditService.class),
                Clock.fixed(NOW, ZoneOffset.UTC), directory, notifications);
    }

    private ApiUser user(ApiUserRole role, boolean enabled) {
        ApiUser user = mock(ApiUser.class);
        when(user.getId()).thenReturn(UUID.randomUUID());
        when(user.getEmail()).thenReturn("mentee@example.com");
        when(user.getRole()).thenReturn(role);
        when(user.isEnabled()).thenReturn(enabled);
        return user;
    }

    private CreateFollowUpRequest request(UUID menteeUserId) {
        return new CreateFollowUpRequest("Portfolio review", "Amina", "Mentor", LocalDate.parse("2026-12-10"),
                "Review portfolio", null, null, null, null, null, null, null, menteeUserId);
    }

    @Test
    void linkedFollowUpNotifiesTheMenteeWithoutPrivateNotes() {
        ApiUser mentee = user(ApiUserRole.SUBMITTER, true);
        when(users.findById(mentee.getId())).thenReturn(Optional.of(mentee));

        FollowUpResponse created = mentorship.create(request(mentee.getId()), officer);

        assertThat(created.menteeUserId()).isEqualTo(mentee.getId());
        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notifications).publish(event.capture());
        assertThat(event.getValue().type()).isEqualTo(NotificationType.MENTORSHIP_FOLLOW_UP_SCHEDULED);
        assertThat(event.getValue().recipients()).containsExactly("mentee@example.com");
    }

    @Test
    void unlinkedFollowUpStillWorksAndNotifiesNobody() {
        FollowUpResponse created = mentorship.create(request(null), officer);

        assertThat(created.menteeUserId()).isNull();
        verify(notifications, never()).publish(any());
    }

    @Test
    void rejectsAccountsThatAreNotActiveSubmitters() {
        ApiUser staff = user(ApiUserRole.RECEPTIONIST, true);
        ApiUser disabled = user(ApiUserRole.SUBMITTER, false);
        when(users.findById(staff.getId())).thenReturn(Optional.of(staff));
        when(users.findById(disabled.getId())).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> mentorship.create(request(staff.getId()), officer))
                .isInstanceOf(InvalidTrainingException.class);
        assertThatThrownBy(() -> mentorship.create(request(disabled.getId()), officer))
                .isInstanceOf(InvalidTrainingException.class);
        assertThatThrownBy(() -> mentorship.create(request(UUID.randomUUID()), officer))
                .isInstanceOf(InvalidTrainingException.class);
        verify(followUps, never()).saveAndFlush(any(MentorshipFollowUp.class));
    }

    @Test
    void searchStripsLikeWildcards() {
        when(users.searchSubmitters(any(), any())).thenReturn(List.of());

        directory.search("  %Am_ina ", 500);

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<org.springframework.data.domain.Pageable> page =
                ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        verify(users).searchSubmitters(query.capture(), page.capture());
        assertThat(query.getValue()).isEqualTo("amina");
        assertThat(page.getValue().getPageSize()).isEqualTo(25);
    }
}
