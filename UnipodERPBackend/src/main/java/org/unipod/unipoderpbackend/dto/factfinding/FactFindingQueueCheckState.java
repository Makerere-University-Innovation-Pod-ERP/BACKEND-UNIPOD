package org.unipod.unipoderpbackend.dto.factfinding;

/** Whether the officer has started the brief's first fact-finding check. */
public enum FactFindingQueueCheckState {
    /** No check row exists yet. */
    NOT_STARTED,
    /** A check row exists (the officer has saved answers). */
    DRAFT
}
