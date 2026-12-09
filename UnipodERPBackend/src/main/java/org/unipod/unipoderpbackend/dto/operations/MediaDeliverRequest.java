package org.unipod.unipoderpbackend.dto.operations;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Delivery payload for a media request. At least one link, one file, or a note is required (enforced in service).
 * Links are structured entries so the submitter page can render name/url/type/size.
 */
public record MediaDeliverRequest(
        @Size(max = 50, message = "At most 50 delivery links are allowed")
        List<@Valid DeliveryLink> delivery_links,
        @Size(max = 50, message = "At most 50 file references are allowed")
        List<UUID> file_ids,
        @Size(max = 2000, message = "Note must be at most 2000 characters")
        String note_to_submitter) {

    public record DeliveryLink(
            @Size(max = 200, message = "Link name must be at most 200 characters")
            String name,
            @NotBlank(message = "Delivery link URL is required")
            @Size(max = 2048, message = "Delivery link URL must be at most 2048 characters")
            String url,
            @Size(max = 100, message = "Link type must be at most 100 characters")
            String type,
            @PositiveOrZero(message = "File size must not be negative")
            Long size) {
    }
}

