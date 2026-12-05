package org.unipod.unipoderpbackend.dto.factfinding;

import org.unipod.unipoderpbackend.dto.PageResponse;

/**
 * The fact-finding officer's queue of briefs waiting for the first check (screen F1). Both counters cover every row
 * of the queue, not only this page: {@code waitingForCheck} is the number of rows and {@code updatedRecently} those
 * whose brief or saved check changed in the last 14 days.
 */
public record FactFindingQueueResponse(
        PageResponse<FactFindingQueueRow> rows,
        long waitingForCheck,
        long updatedRecently
) {
}
