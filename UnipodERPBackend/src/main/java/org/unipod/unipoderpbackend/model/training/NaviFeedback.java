package org.unipod.unipoderpbackend.model.training;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One phrase Navi could not understand, or one the officer corrected. Holds no user identity. */
@Entity
@Table(name = "navi_feedback")
public class NaviFeedback {
    @Id
    private UUID id;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "actor_role", nullable = false, length = 40)
    private String actorRole;

    @Column(nullable = false, length = 12)
    private String outcome;

    @Column(name = "input_mode", nullable = false, length = 8)
    private String inputMode;

    @Column(length = 40)
    private String expecting;

    @Column(length = 40)
    private String phase;

    @Column(nullable = false, length = 300)
    private String phrase;

    @Column(length = 300)
    private String correction;

    protected NaviFeedback() {
    }

    public NaviFeedback(
            UUID id,
            Instant createdAt,
            String actorRole,
            String outcome,
            String inputMode,
            String expecting,
            String phase,
            String phrase,
            String correction) {
        this.id = id;
        this.createdAt = createdAt;
        this.actorRole = actorRole;
        this.outcome = outcome;
        this.inputMode = inputMode;
        this.expecting = expecting;
        this.phase = phase;
        this.phrase = phrase;
        this.correction = correction;
    }

    public UUID getId() { return id; }
    public Instant getCreatedAt() { return createdAt; }
    public String getActorRole() { return actorRole; }
    public String getOutcome() { return outcome; }
    public String getInputMode() { return inputMode; }
    public String getExpecting() { return expecting; }
    public String getPhase() { return phase; }
    public String getPhrase() { return phrase; }
    public String getCorrection() { return correction; }
}
