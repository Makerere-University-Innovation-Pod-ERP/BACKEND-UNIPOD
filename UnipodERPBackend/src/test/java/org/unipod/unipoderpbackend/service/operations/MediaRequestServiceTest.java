package org.unipod.unipoderpbackend.service.operations;

import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.unipod.unipoderpbackend.dto.operations.MediaRequestCreateRequest;
import org.unipod.unipoderpbackend.dto.submission.CaseTransitionRequest;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.finance.PriceItemStatus;
import org.unipod.unipoderpbackend.model.finance.PriceListItem;
import org.unipod.unipoderpbackend.model.finance.PriceUnit;
import org.unipod.unipoderpbackend.model.submission.CaseStage;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.repository.finance.PriceListItemRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.finance.PriceListService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.dto.operations.MediaRequestQuoteRequest;
import org.unipod.unipoderpbackend.service.submission.CaseFileService;
import tools.jackson.databind.ObjectMapper;

class MediaRequestServiceTest {
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final UUID BRIEF_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-16T09:00:00Z");
    private static final Authentication ADMIN = new UsernamePasswordAuthenticationToken(
            "admin@example.org", "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMINISTRATOR")));

    private final MediaRequestRepository mediaRequests = mock(MediaRequestRepository.class);
    private final SubmissionRepository submissions = mock(SubmissionRepository.class);
    private final CaseFileService caseFiles = mock(CaseFileService.class);
    private final PriceListItemRepository priceListItems = mock(PriceListItemRepository.class);
    private final PriceListService priceList = mock(PriceListService.class);
    private final DepartmentLookup departments = mock(DepartmentLookup.class);
    private final MediaRequestService service = new MediaRequestService(
            mediaRequests,
            submissions,
            caseFiles,
            mock(DepartmentOrderRepository.class),
            new StandardNotifications(mock(NotificationService.class)),
            mock(AuditTrail.class),
            Clock.fixed(NOW, ZoneOffset.UTC),
            priceListItems,
            priceList,
            departments,
            mock(org.unipod.unipoderpbackend.service.media.ServiceRequestProgress.class),
            mock(org.unipod.unipoderpbackend.service.media.MediaDeliveryPayload.class),
            mock(org.unipod.unipoderpbackend.service.media.MediaPaymentSchedulingService.class)
    );

    @Test
    void zeroRateQuoteExplicitlyExemptsTheRequestFromPayment() {
        UUID priceItemId = UUID.randomUUID();
        UUID departmentId = UUID.randomUUID();
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", BRIEF_ID, null, "owner@example.test", "Photography", NOW);
        PriceListItem freeRate = new PriceListItem(
                priceItemId, departmentId, "Student photography", PriceUnit.PER_SESSION, 0,
                NOW.atZone(ZoneOffset.UTC).toLocalDate(), PriceItemStatus.ACTIVE, "finance@example.test", NOW);
        when(mediaRequests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(priceList.requireActive(priceItemId)).thenReturn(freeRate);
        when(departments.sectorIds(DepartmentCode.MULTIMEDIA)).thenReturn(List.of(departmentId));

        Map<String, Object> response = service.quote(
                REQUEST_ID, new MediaRequestQuoteRequest(priceItemId), "finance@example.test");

        assertEquals("FREE", response.get("paymentStatus"));
        assertEquals(0L, request.getQuotedPriceUgx());
        assertEquals(true, request.isPaymentExempt());
        assertEquals(null, request.getInvoiceId());
        verify(mediaRequests).saveAndFlush(request);
    }

    @Test
    void createStoresNormalizedBriefOwnerInsteadOfCallerSpelling() {
        Submission submission = mock(Submission.class);
        when(submission.getSubmitterId()).thenReturn("Owner@Example.org");
        when(submissions.findById(BRIEF_ID)).thenReturn(Optional.of(submission));
        when(mediaRequests.nextCodeSeq()).thenReturn(1L);

        Map<String, Object> response = service.create(
                new MediaRequestCreateRequest(BRIEF_ID, null, "OWNER@example.org", "Media support"),
                "coordinator@example.org");

        assertEquals("owner@example.org", response.get("submitterId"));
    }

    @Test
    void staffListAppliesBriefAndStatusFiltersTogether() {
        when(mediaRequests.findAllByBriefIdAndStatusOrderByUpdatedAtDesc(BRIEF_ID, "DELIVERED"))
                .thenReturn(List.of());

        service.list("delivered", BRIEF_ID, null, true);

        verify(mediaRequests).findAllByBriefIdAndStatusOrderByUpdatedAtDesc(BRIEF_ID, "DELIVERED");
    }

    @Test
    void completingRequestLeavesBriefInProgressWhileAnotherRequestIsOpen() {
        MediaRequest request = deliveredRequest();
        Submission submission = inProgressSubmission();
        when(mediaRequests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(submissions.findByIdForUpdate(BRIEF_ID)).thenReturn(Optional.of(submission));
        when(mediaRequests.existsByBriefIdAndIdNotAndStatusNotIn(eq(BRIEF_ID), eq(REQUEST_ID), any()))
                .thenReturn(true);

        Map<String, Object> response = service.complete(REQUEST_ID, ADMIN);

        assertEquals("COMPLETED", response.get("status"));
        verify(caseFiles, never()).transition(any(), any(CaseTransitionRequest.class), any());
    }

    @Test
    void completingLastRequestTransitionsBriefThroughCaseFileLifecycle() {
        MediaRequest request = deliveredRequest();
        Submission submission = inProgressSubmission();
        when(mediaRequests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(submissions.findByIdForUpdate(BRIEF_ID)).thenReturn(Optional.of(submission));
        when(mediaRequests.existsByBriefIdAndIdNotAndStatusNotIn(eq(BRIEF_ID), eq(REQUEST_ID), any()))
                .thenReturn(false);

        service.complete(REQUEST_ID, ADMIN);

        verify(caseFiles).transition(
                eq(BRIEF_ID),
                eq(new CaseTransitionRequest(CaseStage.COMPLETED, null, null, null, 4L)),
                eq(ADMIN));
    }

    @Test
    void completionCannotBypassCaseFileTransitionAuthorization() {
        MediaRequest request = deliveredRequest();
        Submission submission = inProgressSubmission();
        Authentication multimediaOfficer = new UsernamePasswordAuthenticationToken(
                "media@example.org", "n/a", List.of(new SimpleGrantedAuthority("ROLE_MULTIMEDIA_OFFICER")));
        when(mediaRequests.findByIdForUpdate(REQUEST_ID)).thenReturn(Optional.of(request));
        when(submissions.findByIdForUpdate(BRIEF_ID)).thenReturn(Optional.of(submission));
        when(mediaRequests.existsByBriefIdAndIdNotAndStatusNotIn(eq(BRIEF_ID), eq(REQUEST_ID), any()))
                .thenReturn(false);
        org.mockito.Mockito.doThrow(new AccessDeniedException("Case transition not allowed."))
                .when(caseFiles).transition(eq(BRIEF_ID), any(CaseTransitionRequest.class), eq(multimediaOfficer));

        assertThrows(AccessDeniedException.class, () -> service.complete(REQUEST_ID, multimediaOfficer));

        verify(caseFiles).transition(eq(BRIEF_ID), any(CaseTransitionRequest.class), eq(multimediaOfficer));
    }

    private static MediaRequest deliveredRequest() {
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", BRIEF_ID, null, "owner@example.org", "Media support", NOW);
        request.moveTo(org.unipod.unipoderpbackend.model.media.MediaBoardStatus.SCHEDULED, "coordinator@example.org", NOW);
        request.moveTo(org.unipod.unipoderpbackend.model.media.MediaBoardStatus.IN_PRODUCTION, "coordinator@example.org", NOW);
        request.deliver("{}", "coordinator@example.org", NOW);
        return request;
    }

    private static Submission inProgressSubmission() {
        Submission submission = mock(Submission.class);
        when(submission.getId()).thenReturn(BRIEF_ID);
        when(submission.getStage()).thenReturn(SubmissionStage.IN_PROGRESS);
        when(submission.getVersion()).thenReturn(4L);
        return submission;
    }
}
