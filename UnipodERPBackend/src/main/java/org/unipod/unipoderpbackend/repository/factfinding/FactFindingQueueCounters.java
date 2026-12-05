package org.unipod.unipoderpbackend.repository.factfinding;

/**
 * Counters over every row of the fact-finding queue, as read by {@link FactFindingQueueRepository#countQueue}:
 * {@code waitingForCheck} is the number of rows; {@code updatedRecently} counts the rows whose brief, or whose
 * round-1 check, was updated at or after the cutoff.
 */
public record FactFindingQueueCounters(long waitingForCheck, long updatedRecently) {
}
