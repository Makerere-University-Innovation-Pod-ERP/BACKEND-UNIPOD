package org.unipod.unipoderpbackend.service.media;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;

/**
 * Small, idempotent automation for media requests (A-BE6).
 * Promotes due scheduled requests to IN_PRODUCTION so staff do not have to flip them manually.
 */
@Service
public class MediaAutomationService {
    private static final Logger log = LoggerFactory.getLogger(MediaAutomationService.class);
    private static final int BATCH_LIMIT = 100;
    static final Actor SYSTEM_ACTOR = new Actor("system@unipod.local", ApiUserRole.ADMINISTRATOR, Set.of());

    private final MediaRequestRepository requests;
    private final AuditService audit;
    private final ServiceRequestProgress progress;
    private final Clock clock;

    public MediaAutomationService(
            MediaRequestRepository requests,
            AuditService audit,
            ServiceRequestProgress progress,
            Clock clock) {
        this.requests = requests;
        this.audit = audit;
        this.progress = progress;
        this.clock = clock;
    }

    /** Promotes due SCHEDULED requests to IN_PRODUCTION. Safe to run repeatedly. */
    public int promoteDueScheduled() {
        Instant now = clock.instant();
        List<UUID> dueIds = requests.findDueScheduledIds(now);
        if (dueIds.isEmpty()) {
            return 0;
        }

        int promoted = 0;
        int limit = Math.min(dueIds.size(), BATCH_LIMIT);
        for (int i = 0; i < limit; i++) {
            try {
                if (promoteOne(dueIds.get(i), now)) {
                    promoted++;
                }
            } catch (Exception ex) {
                log.warn("Media automation skipped request {}: {}", dueIds.get(i), ex.getMessage());
            }
        }
        return promoted;
    }

    @Transactional
    public boolean promoteOne(UUID id, Instant now) {
        MediaRequest request = requests.findByIdForUpdate(id).orElse(null);
        if (request == null) {
            return false;
        }
        if (!"SCHEDULED".equals(request.getStatus())) {
            return false;
        }
        if (request.getScheduledAt() == null || request.getScheduledAt().isAfter(now)) {
            return false;
        }

        String before = request.getStatus();
        request.moveTo(MediaBoardStatus.IN_PRODUCTION, SYSTEM_ACTOR.email(), now);
        requests.saveAndFlush(request);

        audit.log(AuditEvent.changed(SYSTEM_ACTOR, "media_request.status_changed", "media_request", id,
                Map.of("status", before, "source", "automation"),
                Map.of("status", request.getStatus())));
        if (request.getBriefId() != null) {
            progress.advance(request.getBriefId(), SubmissionStage.IN_PROGRESS, SYSTEM_ACTOR.email());
        }
        return true;
    }
}
