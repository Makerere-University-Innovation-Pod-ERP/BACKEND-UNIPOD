package org.unipod.unipoderpbackend.model.submission;

import java.time.Instant;
import org.unipod.unipoderpbackend.model.sector.Sector;

public record SubmissionForwardedEvent(
        Submission submission,
        Sector sector,
        String actor,
        Instant forwardedAt) {
}
