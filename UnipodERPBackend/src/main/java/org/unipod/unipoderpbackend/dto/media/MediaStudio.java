package org.unipod.unipoderpbackend.dto.media;

import java.util.UUID;

/** A facility a media request can be assigned to. */
public record MediaStudio(UUID id, String name) {
}
