package org.unipod.unipoderpbackend.service.media;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the delivery record stored on a media request.
 *
 * <p>Both the submitter endpoint and the media board go through this one component so a delivery is
 * written the same way everywhere. File ids are validated against the documents actually uploaded
 * to the request's brief and resolved to the metadata and download path the submitter page needs;
 * an id that names no document on the brief is rejected instead of being stored as a dangling
 * reference.
 */
@Component
public class MediaDeliveryPayload {
    static final int MAX_FILES = 50;

    private final SubmissionDocumentRepository documents;
    private final ObjectMapper mapper;

    public MediaDeliveryPayload(SubmissionDocumentRepository documents, ObjectMapper mapper) {
        this.documents = documents;
        this.mapper = mapper;
    }

    /**
     * Serializes a delivery for storage, resolving each file id to a document on the request's brief.
     *
     * @throws InvalidOperationsRequestException when the payload is empty, a link is invalid, or a
     *                                           file id does not name a stored document on the brief
     */
    public String serialize(MediaRequest request, MediaDeliverRequest delivery) {
        List<MediaDeliverRequest.DeliveryLink> links =
                delivery.delivery_links() == null ? List.of() : delivery.delivery_links();
        List<UUID> fileIds = distinctFiles(delivery.file_ids());
        String note = clean(delivery.note_to_submitter());

        for (MediaDeliverRequest.DeliveryLink link : links) {
            validateDeliveryUrl(link.url());
        }
        List<SubmissionDocument> files = resolveForDelivery(request, fileIds);

        boolean hasDeliverable = !links.isEmpty() || !files.isEmpty() || note != null;
        if (!hasDeliverable) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_EMPTY",
                    "Add at least one delivery link, one file, or a note explaining why no files are attached.");
        }

        List<Map<String, Object>> structuredLinks = new ArrayList<>();
        for (MediaDeliverRequest.DeliveryLink link : links) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", clean(link.name()));
            entry.put("url", link.url().trim());
            entry.put("type", clean(link.type()));
            entry.put("size", link.size());
            structuredLinks.add(entry);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("delivery_links", structuredLinks);
        payload.put("files", metadata(request.getBriefId(), files));
        payload.put("file_ids", fileIds);
        payload.put("note_to_submitter", note);
        try {
            return mapper.writeValueAsString(payload);
        } catch (JacksonException exception) {
            throw new InvalidOperationsRequestException(
                    "OPERATIONS_INVALID", "Could not serialize media delivery data.", exception);
        }
    }

    /**
     * Reads a stored delivery payload. Deliveries recorded before files were resolved only carry
     * {@code file_ids}, so those are resolved on read; documents that have since been removed are
     * left out rather than failing the request view.
     */
    public JsonNode read(MediaRequest request) {
        String stored = request.getDeliveryPayload();
        if (stored == null || stored.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = mapper.readTree(stored);
        } catch (JacksonException exception) {
            throw new InvalidOperationsRequestException(
                    "OPERATIONS_INVALID", "Could not read media delivery data.", exception);
        }
        if (!(root instanceof ObjectNode payload) || payload.has("files")) {
            return root;
        }
        payload.set("files", metadata(request.getBriefId(), resolveForReading(request, payload.path("file_ids"))));
        return payload;
    }

    static void validateDeliveryUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "A delivery link URL is required.");
        }
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "Delivery link URL is not valid.");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_INVALID_URL", "Delivery link URL must start with http:// or https://.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new InvalidOperationsRequestException("MEDIA_DELIVERY_INVALID_URL", "Delivery link URL must include a host.");
        }
    }

    private List<UUID> distinctFiles(List<UUID> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<UUID> distinct = new LinkedHashSet<>();
        for (UUID id : requested) {
            if (id == null) {
                throw new InvalidOperationsRequestException(
                        "MEDIA_DELIVERY_FILE_NOT_FOUND", "A delivered file reference is required.");
            }
            distinct.add(id);
        }
        if (distinct.size() > MAX_FILES) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_TOO_MANY_FILES", "At most " + MAX_FILES + " files can be delivered.");
        }
        return List.copyOf(distinct);
    }

    private List<SubmissionDocument> resolveForDelivery(MediaRequest request, List<UUID> fileIds) {
        if (fileIds.isEmpty()) {
            return List.of();
        }
        UUID briefId = request.getBriefId();
        if (briefId == null) {
            throw new InvalidOperationsRequestException(
                    "MEDIA_DELIVERY_FILES_WITHOUT_BRIEF",
                    "Files can only be delivered for a request linked to a brief.");
        }
        Map<UUID, SubmissionDocument> found = new LinkedHashMap<>();
        documents.findAllById(fileIds).forEach(document -> found.put(document.getId(), document));
        List<SubmissionDocument> resolved = new ArrayList<>(fileIds.size());
        for (UUID id : fileIds) {
            SubmissionDocument document = found.get(id);
            if (document == null
                    || !briefId.equals(document.getSubmissionId())
                    || document.getFileReference() == null
                    || document.getFileReference().isBlank()) {
                throw new InvalidOperationsRequestException(
                        "MEDIA_DELIVERY_FILE_NOT_FOUND",
                        "A delivered file must be a stored document on this request's brief: " + id);
            }
            resolved.add(document);
        }
        return resolved;
    }

    private List<SubmissionDocument> resolveForReading(MediaRequest request, JsonNode fileIds) {
        UUID briefId = request.getBriefId();
        if (briefId == null || !fileIds.isArray() || fileIds.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = new ArrayList<>();
        for (JsonNode id : fileIds) {
            if (id.isTextual()) {
                try {
                    ids.add(UUID.fromString(id.asText()));
                } catch (IllegalArgumentException ignored) {
                    // A stored payload we cannot parse is left as it is.
                }
            }
        }
        Map<UUID, SubmissionDocument> found = new LinkedHashMap<>();
        documents.findAllById(ids).forEach(document -> found.put(document.getId(), document));
        List<SubmissionDocument> resolved = new ArrayList<>();
        for (UUID id : ids) {
            SubmissionDocument document = found.get(id);
            if (document != null
                    && briefId.equals(document.getSubmissionId())
                    && document.getFileReference() != null
                    && !document.getFileReference().isBlank()) {
                resolved.add(document);
            }
        }
        return resolved;
    }

    private ArrayNode metadata(UUID briefId, List<SubmissionDocument> files) {
        ArrayNode entries = mapper.createArrayNode();
        for (SubmissionDocument document : files) {
            ObjectNode entry = entries.addObject();
            entry.put("document_id", document.getId().toString());
            entry.put("name", document.getName());
            entry.put("file_name", document.getOriginalFilename());
            entry.put("document_type", document.getDocumentType().name());
            entry.put("content_type", document.getContentType());
            if (document.getFileSize() == null) {
                entry.putNull("size");
            } else {
                entry.put("size", document.getFileSize());
            }
            entry.put("version", document.getVersion());
            entry.put("download_url", "/submissions/" + briefId
                    + "/documents/" + document.getId() + "/file");
        }
        return entries;
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
