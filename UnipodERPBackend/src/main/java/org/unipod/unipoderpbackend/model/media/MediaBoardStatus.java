package org.unipod.unipoderpbackend.model.media;

import java.util.Optional;

/**
 * Every status a media request can be stored with. The board moves a request through the four open
 * stages (REQUESTED, SCHEDULED, IN_PRODUCTION, DELIVERED); DELIVERED, COMPLETED and CANCELLED are
 * closed to edits, and the last two are shown read-only so finished work stays visible (D-039).
 */
public enum MediaBoardStatus {
    REQUESTED,
    SCHEDULED,
    IN_PRODUCTION,
    DELIVERED,
    COMPLETED,
    CANCELLED;

    /** How a stored status is shown; a value the board does not know is empty. */
    public static Optional<MediaBoardStatus> shown(String storedStatus) {
        return switch (storedStatus) {
            case "REQUESTED" -> Optional.of(REQUESTED);
            case "SCHEDULED" -> Optional.of(SCHEDULED);
            case "IN_PRODUCTION" -> Optional.of(IN_PRODUCTION);
            case "DELIVERED" -> Optional.of(DELIVERED);
            case "COMPLETED" -> Optional.of(COMPLETED);
            case "CANCELLED" -> Optional.of(CANCELLED);
            default -> Optional.empty();
        };
    }

    /** The stages a request can still move through; a closed request is read-only. */
    public boolean isOpen() {
        return this == REQUESTED || this == SCHEDULED || this == IN_PRODUCTION;
    }

    public boolean isClosed() {
        return !isOpen();
    }
}
