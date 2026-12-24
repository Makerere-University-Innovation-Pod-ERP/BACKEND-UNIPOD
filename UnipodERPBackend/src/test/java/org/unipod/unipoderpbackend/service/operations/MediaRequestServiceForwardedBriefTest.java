package org.unipod.unipoderpbackend.service.operations;

import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.model.sector.Sector;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionForwardedEvent;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.repository.finance.PriceListItemRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.finance.PriceListService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submission.CaseFileService;
import tools.jackson.databind.ObjectMapper;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

class MediaRequestServiceForwardedBriefTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    private final MediaRequestRepository mediaRequests = mock(MediaRequestRepository.class);
    private final DepartmentLookup departments = mock(DepartmentLookup.class);
    private final MediaRequestService service = new MediaRequestService(
            mediaRequests,
            mock(SubmissionRepository.class),
            mock(CaseFileService.class),
            mock(DepartmentOrderRepository.class),
            new StandardNotifications(mock(NotificationService.class)),
            mock(AuditTrail.class),
            Clock.fixed(NOW, ZoneOffset.UTC),
            mock(PriceListItemRepository.class),
            mock(PriceListService.class),
            departments,
            mock(org.unipod.unipoderpbackend.service.media.ServiceRequestProgress.class),
            mock(org.unipod.unipoderpbackend.service.media.MediaDeliveryPayload.class),
            mock(org.unipod.unipoderpbackend.service.media.MediaPaymentSchedulingService.class));

    @Test
    void forwardingAServiceBriefToMultimediaCreatesARequestedBoardItem() {
        UUID briefId = UUID.randomUUID();
        Submission submission = mock(Submission.class);
        Sector sector = mock(Sector.class);
        when(submission.getId()).thenReturn(briefId);
        when(submission.getCategory()).thenReturn(SubmissionCategory.SERVICE_REQUEST);
        when(submission.getSubmitterId()).thenReturn("Owner@Example.test");
        when(submission.getTitle()).thenReturn("Podcast interview");
        when(submission.getServiceRequested()).thenReturn("Podcast production");
        when(sector.getName()).thenReturn("Multimedia");
        when(departments.isSectorName(DepartmentCode.MULTIMEDIA, "Multimedia")).thenReturn(true);
        when(mediaRequests.existsByBriefId(briefId)).thenReturn(false);
        when(mediaRequests.nextCodeSeq()).thenReturn(10L);

        service.createFromForwardedMultimediaBrief(
                new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

        ArgumentCaptor<MediaRequest> request = ArgumentCaptor.forClass(MediaRequest.class);
        verify(mediaRequests).saveAndFlush(request.capture());
        assertEquals(briefId, request.getValue().getBriefId());
        assertEquals("owner@example.test", request.getValue().getSubmitterId());
        assertEquals("REQUESTED", request.getValue().getStatus());
        assertEquals("Podcast production", request.getValue().getDescription());
    }

    @Test
    void recognizesMultimediaSectorAliasesUsingDepartmentLookupRules() {
        UUID briefId = UUID.randomUUID();
        Submission submission = mock(Submission.class);
        Sector sector = mock(Sector.class);
        when(submission.getId()).thenReturn(briefId);
        when(submission.getCategory()).thenReturn(SubmissionCategory.SERVICE_REQUEST);
        when(sector.getName()).thenReturn(" Media ");
        when(departments.isSectorName(DepartmentCode.MULTIMEDIA, " Media ")).thenReturn(true);
        when(mediaRequests.existsByBriefId(briefId)).thenReturn(false);
        when(mediaRequests.nextCodeSeq()).thenReturn(11L);

        service.createFromForwardedMultimediaBrief(
                new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

        verify(mediaRequests).saveAndFlush(any(MediaRequest.class));
    }

    @Test
    void forwardingStudentAndGeneralBriefsToMultimediaAlsoCreatesBoardItems() {
        for (SubmissionCategory category : new SubmissionCategory[] {SubmissionCategory.STUDENT, SubmissionCategory.GENERAL}) {
            UUID briefId = UUID.randomUUID();
            Submission submission = mock(Submission.class);
            Sector sector = mock(Sector.class);
            when(submission.getId()).thenReturn(briefId);
            when(submission.getCategory()).thenReturn(category);
            when(submission.getSubmitterId()).thenReturn("owner@example.test");
            when(submission.getTitle()).thenReturn("Brief " + category);
            when(sector.getName()).thenReturn("Multimedia");
            when(departments.isSectorName(DepartmentCode.MULTIMEDIA, "Multimedia")).thenReturn(true);
            when(mediaRequests.existsByBriefId(briefId)).thenReturn(false);
            when(mediaRequests.nextCodeSeq()).thenReturn(20L);

            service.createFromForwardedMultimediaBrief(
                    new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

            ArgumentCaptor<MediaRequest> request = ArgumentCaptor.forClass(MediaRequest.class);
            verify(mediaRequests, atLeastOnce()).saveAndFlush(request.capture());
            MediaRequest saved = request.getValue();
            assertEquals(briefId, saved.getBriefId());
            assertEquals("REQUESTED", saved.getStatus());
            assertEquals(category == SubmissionCategory.STUDENT ? "Student project" : "General innovation",
                    saved.getDescription());
        }
    }

    @Test
    void doesNotCreateMediaRequestsForOtherDepartmentsEvenForGeneralBriefs() {
        Submission submission = mock(Submission.class);
        Sector sector = mock(Sector.class);
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(sector.getName()).thenReturn("Textile");

        service.createFromForwardedMultimediaBrief(
                new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

        verify(mediaRequests, never()).saveAndFlush(any(MediaRequest.class));
    }

    @Test
    void doesNotCreateMediaRequestsForNonMultimediaDepartments() {
        Submission submission = mock(Submission.class);
        Sector sector = mock(Sector.class);
        when(submission.getCategory()).thenReturn(SubmissionCategory.SERVICE_REQUEST);
        when(sector.getName()).thenReturn("Textile");
        when(departments.isSectorName(DepartmentCode.MULTIMEDIA, "Textile")).thenReturn(false);

        service.createFromForwardedMultimediaBrief(
                new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

        verify(mediaRequests, never()).saveAndFlush(any(MediaRequest.class));
    }
}
