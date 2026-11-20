package org.unipod.unipoderpbackend.dto.factfinding;

import java.time.Instant;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;

/**
 * One brief waiting for the officer's first fact-finding check. {@code trackingReference} is the brief's code;
 * {@code forwardedAt} is when reception forwarded it and is {@code null} if it was never recorded.
 */
public record FactFindingQueueRow(
        UUID briefId,
        String title,
        String trackingReference,
        SubmissionCategory briefType,
        SubmissionStage stage,
        Instant forwardedAt,
        FactFindingQueueCheckState checkState
) {
}
