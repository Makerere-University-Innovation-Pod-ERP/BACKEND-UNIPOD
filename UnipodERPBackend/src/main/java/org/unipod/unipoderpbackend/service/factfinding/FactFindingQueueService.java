package org.unipod.unipoderpbackend.service.factfinding;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.PageResponse;
import org.unipod.unipoderpbackend.dto.factfinding.FactFindingQueueCheckState;
import org.unipod.unipoderpbackend.dto.factfinding.FactFindingQueueResponse;
import org.unipod.unipoderpbackend.dto.factfinding.FactFindingQueueRow;
import org.unipod.unipoderpbackend.repository.factfinding.FactFindingQueueCounters;
import org.unipod.unipoderpbackend.repository.factfinding.FactFindingQueueEntry;
import org.unipod.unipoderpbackend.repository.factfinding.FactFindingQueueRepository;

/**
 * The fact-finding officer's queue of briefs waiting for the first check (screen F1). Read-only and not audited: one
 * page query, its count when the page is full, and one counters query. "Updated recently" means the brief or its saved
 * check changed within {@link #RECENTLY_UPDATED_WINDOW} of the shared clock's instant.
 */
@Service
public class FactFindingQueueService {
    /** The same three staff roles as the refinement queue. */
    public static final String QUEUE_ROLES =
            "hasAnyRole('FACT_FINDING_OFFICER', 'INNOVATION_COORDINATOR', 'ADMINISTRATOR')";

    /** The same 14 days the reception queue uses for its "recently updated" counter. */
    static final Duration RECENTLY_UPDATED_WINDOW = Duration.ofDays(14);

    private final FactFindingQueueRepository queue;
    private final Clock clock;

    public FactFindingQueueService(FactFindingQueueRepository queue, Clock clock) {
        this.queue = queue;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(QUEUE_ROLES)
    public FactFindingQueueResponse queue(Pageable pageable, Authentication authentication) {
        boolean staff = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_FACT_FINDING_OFFICER".equals(authority.getAuthority())
                        || "ROLE_INNOVATION_COORDINATOR".equals(authority.getAuthority())
                        || "ROLE_ADMINISTRATOR".equals(authority.getAuthority()));
        if (!staff) {
            throw new AccessDeniedException("Only fact-finding officers, coordinators and administrators can see "
                    + "the fact-finding queue.");
        }
        Page<FactFindingQueueRow> rows = queue.findQueue(pageable).map(FactFindingQueueService::rowOf);
        Instant recentSince = clock.instant().minus(RECENTLY_UPDATED_WINDOW);
        FactFindingQueueCounters counters = queue.countQueue(recentSince);
        return new FactFindingQueueResponse(PageResponse.from(rows), counters.waitingForCheck(),
                counters.updatedRecently());
    }

    /** DRAFT whenever a check row exists, even a completed one (the state means only "a check row exists"). */
    static FactFindingQueueRow rowOf(FactFindingQueueEntry entry) {
        return new FactFindingQueueRow(
                entry.briefId(),
                entry.title(),
                entry.code(),
                entry.category(),
                entry.stage(),
                entry.forwardedAt(),
                entry.checkId() == null ? FactFindingQueueCheckState.NOT_STARTED : FactFindingQueueCheckState.DRAFT
        );
    }
}
