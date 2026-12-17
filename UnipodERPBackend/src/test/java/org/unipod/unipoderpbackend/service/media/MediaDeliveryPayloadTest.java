package org.unipod.unipoderpbackend.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.DocumentStatus;
import org.unipod.unipoderpbackend.model.submission.DocumentType;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class MediaDeliveryPayloadTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");
    private static final UUID BRIEF_ID = UUID.randomUUID();
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final UUID DOCUMENT_ID = UUID.randomUUID();

    private final SubmissionDocumentRepository documents = mock(SubmissionDocumentRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private MediaDeliveryPayload delivery;

    @BeforeEach
    void setUp() {
        delivery = new MediaDeliveryPayload(documents, mapper);
    }

    @Test
    void resolvesFileIdsToDocumentMetadataAndDownloadUrl() {
        when(documents.findAllById(List.of(DOCUMENT_ID))).thenReturn(List.of(document(BRIEF_ID)));

        JsonNode payload = stored(new MediaDeliverRequest(List.of(), List.of(DOCUMENT_ID), "Your video is ready."));

        assertEquals(DOCUMENT_ID.toString(), payload.path("files").get(0).path("document_id").asString());
        assertEquals("Final cut", payload.path("files").get(0).path("name").asString());
        assertEquals("final-cut.mp4", payload.path("files").get(0).path("file_name").asString());
        assertEquals("video/mp4", payload.path("files").get(0).path("content_type").asString());
        assertEquals(2048L, payload.path("files").get(0).path("size").asLong());
        assertEquals(1, payload.path("files").get(0).path("version").asInt());
        assertEquals("/submissions/" + BRIEF_ID + "/documents/" + DOCUMENT_ID + "/file",
                payload.path("files").get(0).path("download_url").asString());
        assertEquals(DOCUMENT_ID.toString(), payload.path("file_ids").get(0).asString());
        assertEquals("Your video is ready.", payload.path("note_to_submitter").asString());
    }

    @Test
    void keepsOneEntryForARepeatedFileId() {
        when(documents.findAllById(List.of(DOCUMENT_ID))).thenReturn(List.of(document(BRIEF_ID)));

        JsonNode payload = stored(new MediaDeliverRequest(List.of(), List.of(DOCUMENT_ID, DOCUMENT_ID), null));

        assertEquals(1, payload.path("files").size());
        assertEquals(1, payload.path("file_ids").size());
    }

    @Test
    void refusesAFileThatIsNotOnTheRequestsBrief() {
        UUID otherBrief = UUID.randomUUID();
        when(documents.findAllById(List.of(DOCUMENT_ID))).thenReturn(List.of(document(otherBrief)));
        MediaRequest request = request();

        InvalidOperationsRequestException exception = assertThrows(InvalidOperationsRequestException.class,
                () -> delivery.serialize(request, new MediaDeliverRequest(List.of(), List.of(DOCUMENT_ID), null)));

        assertTrue(exception.getMessage().contains("stored document on this request's brief"));
    }

    @Test
    void refusesAFileIdThatDoesNotResolveToAnyDocument() {
        MediaRequest request = request();

        assertThrows(InvalidOperationsRequestException.class,
                () -> delivery.serialize(request, new MediaDeliverRequest(List.of(), List.of(DOCUMENT_ID), null)));
    }

    @Test
    void refusesFilesOnARequestWithoutABrief() {
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", null, UUID.randomUUID(), "owner@example.test", "Studio session", NOW);

        InvalidOperationsRequestException exception = assertThrows(InvalidOperationsRequestException.class,
                () -> delivery.serialize(request, new MediaDeliverRequest(List.of(), List.of(DOCUMENT_ID), null)));

        assertTrue(exception.getMessage().contains("linked to a brief"));
    }

    @Test
    void stillRequiresSomethingToDeliver() {
        assertThrows(InvalidOperationsRequestException.class,
                () -> delivery.serialize(request(), new MediaDeliverRequest(List.of(), List.of(), "  ")));
    }

    @Test
    void stillRefusesUnsafeDeliveryLinks() {
        MediaDeliverRequest invalid = new MediaDeliverRequest(
                List.of(new MediaDeliverRequest.DeliveryLink("Bad", "javascript:alert(1)", "video", null)),
                List.of(), null);

        assertThrows(InvalidOperationsRequestException.class,
                () -> delivery.serialize(request(), invalid));
    }

    @Test
    void readsLegacyPayloadsByResolvingTheirFileIds() {
        MediaRequest request = request();
        request.deliver("{\"delivery_links\":[],\"file_ids\":[\"" + DOCUMENT_ID + "\"],"
                + "\"note_to_submitter\":null}", "media@example.test", NOW);
        when(documents.findAllById(List.of(DOCUMENT_ID))).thenReturn(List.of(document(BRIEF_ID)));

        JsonNode payload = delivery.read(request);

        assertEquals("Final cut", payload.path("files").get(0).path("name").asString());
        assertEquals("/submissions/" + BRIEF_ID + "/documents/" + DOCUMENT_ID + "/file",
                payload.path("files").get(0).path("download_url").asString());
    }

    @Test
    void readingALegacyPayloadDoesNotFailWhenADocumentWasRemoved() {
        MediaRequest request = request();
        request.deliver("{\"delivery_links\":[],\"file_ids\":[\"" + DOCUMENT_ID + "\"]}", "media@example.test", NOW);

        JsonNode payload = delivery.read(request);

        assertEquals(0, payload.path("files").size());
        assertEquals(DOCUMENT_ID.toString(), payload.path("file_ids").get(0).asString());
    }

    @Test
    void anUndeliveredRequestHasNoPayload() {
        assertNull(delivery.read(request()));
    }

    private JsonNode stored(MediaDeliverRequest request) {
        String json = delivery.serialize(request(), request);
        return mapper.readTree(json);
    }

    private static MediaRequest request() {
        MediaRequest request = new MediaRequest(
                REQUEST_ID, "MRQ-2026-000001", BRIEF_ID, null, "owner@example.test", "Studio session", NOW);
        request.moveTo(org.unipod.unipoderpbackend.model.media.MediaBoardStatus.SCHEDULED, "media@example.test", NOW);
        request.moveTo(org.unipod.unipoderpbackend.model.media.MediaBoardStatus.IN_PRODUCTION, "media@example.test", NOW);
        return request;
    }

    private static SubmissionDocument document(UUID briefId) {
        SubmissionDocument document = new SubmissionDocument(
                DOCUMENT_ID, briefId, "Final cut", DocumentType.OTHER, DocumentStatus.SUBMITTED,
                "opaque-file", "video/mp4", 2048L, "final-cut.mp4", "media@example.test", NOW);
        document.assignVersion(1);
        return document;
    }
}
