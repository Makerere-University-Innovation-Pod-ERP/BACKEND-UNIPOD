package org.unipod.unipoderpbackend.service.reception;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.unipod.unipoderpbackend.dto.reception.frontend.ReceptionWalkInAccountRequest;
import org.unipod.unipoderpbackend.dto.submission.ReceptionCheckResponse;
import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.auth.UserProfile;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.model.submission.MissingItem;
import org.unipod.unipoderpbackend.model.submission.MissingItemStatus;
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

    @Test
    void includesStoredFileMetadataInBriefDocuments() {
        UUID submissionId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID sectorId = UUID.randomUUID();
        var auth = new UsernamePasswordAuthenticationToken(
                "receptionist",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_RECEPTIONIST"))
        );
        Submission submission = mock(Submission.class);
        when(submission.getId()).thenReturn(submissionId);
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(submission.getStage()).thenReturn(SubmissionStage.SUBMITTED);
        when(submission.getTitle()).thenReturn("Brief");
        when(submission.getSubmitterName()).thenReturn("Submitter");
        when(submission.getSubmitterEmail()).thenReturn("submitter@example.test");
        when(submission.getPurpose()).thenReturn("Purpose");
        when(submission.getProblemAddressed()).thenReturn("Problem");
        when(submission.getResponsibleSectorId()).thenReturn(sectorId);
        when(submission.getResponsibleSectorName()).thenReturn("Innovation");
        when(submission.getSubmittedAt()).thenReturn(NOW);
        when(submission.getCreatedAt()).thenReturn(NOW);
        when(submission.getUpdatedAt()).thenReturn(NOW);

        SubmissionDocument document = mock(SubmissionDocument.class);
        when(document.getId()).thenReturn(documentId);
        when(document.getName()).thenReturn("Project brief");
        when(document.getContentType()).thenReturn("application/pdf");
        when(document.getOriginalFilename()).thenReturn("project-brief.pdf");
        when(submissions.findVisibleById(submissionId, "ALL", "receptionist"))
                .thenReturn(Optional.of(submission));
        when(documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(submissionId))
                .thenReturn(List.of(document));
        when(missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(
                submissionId,
                org.unipod.unipoderpbackend.model.submission.MissingItemStatus.OPEN
        )).thenReturn(List.of());
        when(checklist.get(submissionId, auth)).thenReturn(
                new ReceptionCheckResponse(submissionId, true, 0, 0, List.of())
        );
        when(history.findAllBySubmissionIdOrderByChangedAtAsc(submissionId)).thenReturn(List.of());

        var response = service.get(submissionId, auth);

        assertEquals(1, response.documents().size());
        assertEquals("application/pdf", response.documents().get(0).contentType());
        assertEquals("project-brief.pdf", response.documents().get(0).originalFilename());
    }

    @Test
    void briefCarriesTheSubmittersLatestReplyWithTheFilesThatAnsweredEachItem() {
        UUID submissionId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        var auth = new UsernamePasswordAuthenticationToken(
                "receptionist", null, List.of(new SimpleGrantedAuthority("ROLE_RECEPTIONIST")));
        Submission submission = mock(Submission.class);
        when(submission.getId()).thenReturn(submissionId);
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(submission.getStage()).thenReturn(SubmissionStage.SUBMITTED);
        when(submission.getTitle()).thenReturn("Brief");
        when(submission.getSubmitterEmail()).thenReturn("submitter@example.test");
        when(submission.getUpdatedAt()).thenReturn(NOW);
        when(submission.getCreatedAt()).thenReturn(NOW);

        SubmissionDocument document = mock(SubmissionDocument.class);
        when(document.getId()).thenReturn(documentId);
        when(document.getName()).thenReturn("letter.pdf");

        MissingItem answered = mock(MissingItem.class);
        when(answered.getStatus()).thenReturn(MissingItemStatus.RESOLVED);
        when(answered.getKind()).thenReturn(org.unipod.unipoderpbackend.model.submission.MissingItemKind.DOCUMENT);
        when(answered.getLabel()).thenReturn("Recommendation letter");
        when(answered.getResolvedBy()).thenReturn("submitter@example.test");
        when(answered.getResolvedAt()).thenReturn(NOW);
        when(answered.getResolutionNote()).thenReturn("Document uploaded: letter.pdf");

        var reply = mock(org.unipod.unipoderpbackend.model.submission.CaseStageHistory.class);
        when(reply.getId()).thenReturn(UUID.randomUUID());
        when(reply.getFromStage()).thenReturn(SubmissionStage.AWAITING_INFORMATION);
        when(reply.getToStage()).thenReturn(SubmissionStage.SUBMITTED);
        when(reply.getChangedAt()).thenReturn(NOW);
        when(reply.getChangedBy()).thenReturn("submitter@example.test");
        when(reply.getNote()).thenReturn("Letter attached.");

        when(submissions.findVisibleById(submissionId, "ALL", "receptionist")).thenReturn(Optional.of(submission));
        when(documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(submissionId)).thenReturn(List.of(document));
        when(missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(submissionId, MissingItemStatus.OPEN))
                .thenReturn(List.of());
        when(missingItems.findAllBySubmissionIdOrderByRequestedAtAscIdAsc(submissionId)).thenReturn(List.of(answered));
        when(checklist.get(submissionId, auth)).thenReturn(new ReceptionCheckResponse(submissionId, true, 0, 0, List.of()));
        when(history.findAllBySubmissionIdOrderByChangedAtAsc(submissionId)).thenReturn(List.of(reply));

        var response = service.get(submissionId, auth);

        assertEquals("Letter attached.", response.latestReply().note());
        assertEquals("submitter@example.test", response.latestReply().repliedBy());
        assertEquals(1, response.latestReply().answers().size());
        var answer = response.latestReply().answers().get(0);
        assertEquals("Recommendation letter", answer.label());
        assertEquals("letter.pdf", answer.documentName());
        assertEquals(documentId.toString(), answer.documentId());
    }

    @Test
    void briefHasNoLatestReplyWhenNothingWasAnswered() {
        UUID submissionId = UUID.randomUUID();
        var auth = new UsernamePasswordAuthenticationToken(
                "receptionist", null, List.of(new SimpleGrantedAuthority("ROLE_RECEPTIONIST")));
        Submission submission = mock(Submission.class);
        when(submission.getId()).thenReturn(submissionId);
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(submission.getStage()).thenReturn(SubmissionStage.SUBMITTED);
        when(submission.getTitle()).thenReturn("Brief");
        when(submission.getUpdatedAt()).thenReturn(NOW);
        when(submission.getCreatedAt()).thenReturn(NOW);
        when(submissions.findVisibleById(submissionId, "ALL", "receptionist")).thenReturn(Optional.of(submission));
        when(documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(submissionId)).thenReturn(List.of());
        when(missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(submissionId, MissingItemStatus.OPEN))
                .thenReturn(List.of());
        when(checklist.get(submissionId, auth)).thenReturn(new ReceptionCheckResponse(submissionId, true, 0, 0, List.of()));
        when(history.findAllBySubmissionIdOrderByChangedAtAsc(submissionId)).thenReturn(List.of());

        assertEquals(null, service.get(submissionId, auth).latestReply());
    }

    @Test
    void homeMissingCounterMatchesTheMissingDocumentsQueue() {
        UUID awaitingInformationId = UUID.randomUUID();
        UUID submittedWithMissingItemId = UUID.randomUUID();
        Submission awaitingInformation = activeSubmission(
                awaitingInformationId,
                SubmissionStage.AWAITING_INFORMATION
        );
        Submission submittedWithMissingItem = activeSubmission(
                submittedWithMissingItemId,
                SubmissionStage.SUBMITTED
        );
        var auth = new UsernamePasswordAuthenticationToken(
                "receptionist",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_RECEPTIONIST"))
        );
        when(submissions.findAllByStageInOrderByUpdatedAtDescIdAsc(
                org.mockito.ArgumentMatchers.anyCollection(),
                org.mockito.ArgumentMatchers.any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(awaitingInformation, submittedWithMissingItem)));
        when(missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(
                awaitingInformationId,
                MissingItemStatus.OPEN
        )).thenReturn(List.of());
        when(missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(
                submittedWithMissingItemId,
                MissingItemStatus.OPEN
        )).thenReturn(List.of(mock(MissingItem.class)));

        var home = service.home(null, auth);
        var missingDocuments = service.missingDocuments(null, auth);

        assertEquals(1, home.counters().missingDocuments());
        assertEquals(missingDocuments.size(), home.counters().missingDocuments());
    }

    private static Submission activeSubmission(UUID id, SubmissionStage stage) {
        Submission submission = mock(Submission.class);
        when(submission.getId()).thenReturn(id);
        when(submission.getTitle()).thenReturn("Brief");
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(submission.getStage()).thenReturn(stage);
        when(submission.getSubmitterName()).thenReturn("Submitter");
        when(submission.getSubmitterEmail()).thenReturn("submitter@example.test");
        when(submission.getCreatedAt()).thenReturn(NOW);
        when(submission.getSubmittedAt()).thenReturn(NOW);
        when(submission.getUpdatedAt()).thenReturn(NOW);
        return submission;
    }

    private static ApiUser user(String email) {
        return new ApiUser(UUID.randomUUID(), email, "hash", ApiUserRole.SUBMITTER, NOW);
    }
}
