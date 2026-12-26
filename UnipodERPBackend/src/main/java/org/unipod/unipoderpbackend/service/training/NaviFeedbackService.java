package org.unipod.unipoderpbackend.service.training;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackRequest;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackResponse;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.training.NaviFeedback;
import org.unipod.unipoderpbackend.repository.training.NaviFeedbackRepository;

/**
 * Collects what Navi could not understand so the language rules can be improved. Only the phrase and the question
 * it answered are kept (plus the actor's role): never a name or email. Entries expire after a retention window.
 */
@Service
public class NaviFeedbackService {
    static final int MAX_LIST = 500;

    private final NaviFeedbackRepository feedback;
    private final Clock clock;
    private final long retentionDays;

    public NaviFeedbackService(
            NaviFeedbackRepository feedback,
            Clock clock,
            @Value("${navi.feedback.retention-days:90}") long retentionDays) {
        this.feedback = feedback;
        this.clock = clock;
        this.retentionDays = retentionDays;
    }

    /** Stores the valid entries and returns how many were kept. Unknown outcomes or modes are skipped. */
    @Transactional
    public int record(NaviFeedbackRequest request, Actor actor) {
        Instant now = clock.instant();
        List<NaviFeedback> rows = request.entries().stream()
                .map(entry -> toRow(entry, actor, now))
                .filter(row -> row != null)
                .toList();
        feedback.saveAll(rows);
        return rows.size();
    }

    @Transactional(readOnly = true)
    public List<NaviFeedbackResponse> recent(int limit) {
        int capped = Math.max(1, Math.min(limit, MAX_LIST));
        return feedback.findAllByOrderByCreatedAtDesc(Limit.of(capped)).stream()
                .map(NaviFeedbackResponse::from)
                .toList();
    }

    /** Deletes entries older than the retention window. Returns how many were removed. */
    @Transactional
    public int purgeExpired() {
        return feedback.deleteOlderThan(clock.instant().minus(Duration.ofDays(retentionDays)));
    }

    private static NaviFeedback toRow(NaviFeedbackRequest.Entry entry, Actor actor, Instant now) {
        String outcome = entry.outcome().strip().toUpperCase(Locale.ROOT);
        String mode = entry.mode().strip().toUpperCase(Locale.ROOT);
        String phrase = entry.phrase().strip();
        if (phrase.isEmpty() || !(outcome.equals("MISSED") || outcome.equals("CORRECTED"))
                || !(mode.equals("VOICE") || mode.equals("TYPED"))) {
            return null;
        }
        return new NaviFeedback(
                UUID.randomUUID(),
                now,
                actor.role().name(),
                outcome,
                mode,
                blankToNull(entry.expecting()),
                blankToNull(entry.phase()),
                phrase,
                blankToNull(entry.correction()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
