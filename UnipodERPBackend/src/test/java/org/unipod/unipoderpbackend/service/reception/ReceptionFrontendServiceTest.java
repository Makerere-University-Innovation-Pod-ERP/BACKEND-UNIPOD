package org.unipod.unipoderpbackend.service.reception;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.reception.frontend.ReceptionWalkInAccountRequest;
import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.auth.UserProfile;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.auth.UserProfileRepository;
import org.unipod.unipoderpbackend.repository.sector.SectorRepository;
import org.unipod.unipoderpbackend.repository.submission.CaseStageHistoryRepository;
import org.unipod.unipoderpbackend.repository.submission.MissingItemRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.auth.AuthenticationService;
import org.unipod.unipoderpbackend.service.submission.ReceptionChecklistService;
import org.unipod.unipoderpbackend.service.submission.SubmissionService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReceptionFrontendServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    private final SubmissionRepository submissions = mock(SubmissionRepository.class);
    private final SubmissionDocumentRepository documents = mock(SubmissionDocumentRepository.class);
    private final MissingItemRepository missingItems = mock(MissingItemRepository.class);
    private final CaseStageHistoryRepository history = mock(CaseStageHistoryRepository.class);
    private final ReceptionChecklistService checklist = mock(ReceptionChecklistService.class);
    private final SubmissionService submissionService = mock(SubmissionService.class);
    private final SectorRepository sectors = mock(SectorRepository.class);
    private final ApiUserRepository users = mock(ApiUserRepository.class);
    private final UserProfileRepository profiles = mock(UserProfileRepository.class);
    private final AuthenticationService authentication = mock(AuthenticationService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private ReceptionFrontendService service;

    @BeforeEach
    void setUp() {
        service = new ReceptionFrontendService(
                submissions,
                documents,
                missingItems,
                history,
                checklist,
                submissionService,
                sectors,
                users,
                profiles,
                authentication,
                clock
        );
    }

    @Test
    void returnsTheExistingAccountAndProfileDetails() {
        ApiUser user = user("person@example.test");
        UserProfile profile = new UserProfile(
                user.getId(),
                AccountKind.STUDENT,
                "Profile Name",
                "Profile",
                "+256700000000",
                "2026-01",
                NOW
        );
        when(users.findByEmailIgnoreCase("person@example.test")).thenReturn(Optional.of(user));
        when(profiles.findById(user.getId())).thenReturn(Optional.of(profile));

        var response = service.walkInAccount(
                new ReceptionWalkInAccountRequest("public", "Typed Name", "person@example.test")
        );

        assertEquals("person@example.test", response.submitterId());
        assertEquals("person@example.test", response.email());
        assertEquals("Profile Name", response.fullName());
        assertEquals("student", response.type());
        assertTrue(response.existing());
        verifyNoInteractions(authentication);
    }

    @Test
    void createsAMinimalAccountAndUsesTheEmailAsTheSubmitterIdentity() {
        String email = "new-walk-in@example.test";
        ApiUser createdUser = user(email);
        when(users.findByEmailIgnoreCase(email))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(createdUser));
        when(authentication.createAssistedSubmitter(email, "New Person"))
                .thenReturn(new AuthenticationService.AssistedAccount(
                        email,
                        true,
                        "temporary",
                        "token",
                        "https://portal.example.test/set-password?token=token"
                ));
        when(profiles.findById(createdUser.getId())).thenReturn(Optional.empty());

        var response = service.walkInAccount(
                new ReceptionWalkInAccountRequest("student", "New Person", email)
        );

        assertEquals(email, response.submitterId());
        assertEquals(email, response.email());
        assertEquals("New Person", response.fullName());
        assertEquals("student", response.type());
        assertFalse(response.existing());
        verify(authentication).createAssistedSubmitter(email, "New Person");
    }

    @Test
    void requiresAFullNameBeforeCreatingAnAccount() {
        String email = "new-walk-in@example.test";
        when(users.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());

        assertThrows(
                InvalidSubmissionException.class,
                () -> service.walkInAccount(new ReceptionWalkInAccountRequest("public", null, email))
        );
        verifyNoInteractions(authentication);
    }

    private static ApiUser user(String email) {
        return new ApiUser(UUID.randomUUID(), email, "hash", ApiUserRole.SUBMITTER, NOW);
    }
}
