package org.unipod.unipoderpbackend.dto.training;

import java.time.Instant;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.training.NaviFeedback;

public record NaviFeedbackResponse(
        UUID id,
        Instant createdAt,
        String actorRole,
        String outcome,
        String mode,
        String expecting,
        String phase,
        String phrase,
        String correction) {

    public static NaviFeedbackResponse from(NaviFeedback feedback) {
        return new NaviFeedbackResponse(
                feedback.getId(),
                feedback.getCreatedAt(),
                feedback.getActorRole(),
                feedback.getOutcome(),
                feedback.getInputMode(),
                feedback.getExpecting(),
                feedback.getPhase(),
                feedback.getPhrase(),
                feedback.getCorrection());
    }
}
