package org.unipod.unipoderpbackend.dto.factfinding;

import org.unipod.unipoderpbackend.dto.PageResponse;

/** The fact-finding officer's queue of briefs waiting for the first check (screen F1). Counters come later. */
public record FactFindingQueueResponse(PageResponse<FactFindingQueueRow> rows) {
}
