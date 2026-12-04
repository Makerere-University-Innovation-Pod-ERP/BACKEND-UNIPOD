package org.unipod.unipoderpbackend.service.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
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
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionForwardedEvent;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submission.CaseFileService;
import tools.jackson.databind.ObjectMapper;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

class MediaRequestServiceForwardedBriefTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    private final MediaRequestRepository mediaRequests = mock(MediaRequestRepository.class);
    private final MediaRequestService service = new MediaRequestService(
            mediaRequests,
            mock(SubmissionRepository.class),
            mock(CaseFileService.class),
            mock(DepartmentOrderRepository.class),
            mock(NotificationService.class),
            mock(AuditTrail.class),
            mock(ObjectMapper.class),
            Clock.fixed(NOW, ZoneOffset.UTC));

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
    void doesNotCreateMediaRequestsForOtherDepartmentsOrNonServiceBriefs() {
        Submission submission = mock(Submission.class);
        Sector sector = mock(Sector.class);
        when(submission.getCategory()).thenReturn(SubmissionCategory.GENERAL);
        when(sector.getName()).thenReturn("Textile");

        service.createFromForwardedMultimediaBrief(
                new SubmissionForwardedEvent(submission, sector, "reception@test.local", NOW));

        verify(mediaRequests, never()).saveAndFlush(any(MediaRequest.class));
    }
}
