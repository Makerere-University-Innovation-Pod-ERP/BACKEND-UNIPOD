package org.unipod.unipoderpbackend.dto.media;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

/**
 * One card on the media board, matching the frontend's {@code mediaRequestSchema}. The schema declares
 * {@code date}, {@code slaDueAt} and {@code description} optional but not nullable, so they are left
 * out when empty; {@code studio} may be null, {@code assignee} is never null, and {@code payment}
 * carries the derived payment status (D-040).
 */
public record MediaBoardRequest(
        String id,
        String title,
        String studio,
        String assignee,
        MediaBoardStatus status,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime date,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime slaDueAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) String description,
        Payment payment) {

    public record Payment(String status) {
    }

    /** @param studioName the name of the request's studio facility, or null when none is set */
    public static MediaBoardRequest from(
            MediaRequest request, String studioName, String paymentStatus, ZoneId zone) {
        return new MediaBoardRequest(
                request.getId().toString(),
                request.getTitle(),
                studioName,
                request.getAssignee() == null ? "" : request.getAssignee(),
                MediaBoardStatus.shown(request.getStatus()).orElseThrow(),
                request.getScheduledAt() == null ? null : request.getScheduledAt().atZone(zone).toOffsetDateTime(),
                request.getSlaDueAt() == null ? null : request.getSlaDueAt().atZone(zone).toOffsetDateTime(),
                request.getDescription(),
                new Payment(paymentStatus));
    }
}
