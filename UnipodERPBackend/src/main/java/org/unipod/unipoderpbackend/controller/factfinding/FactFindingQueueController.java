package org.unipod.unipoderpbackend.controller.factfinding;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.factfinding.FactFindingQueueResponse;
import org.unipod.unipoderpbackend.service.factfinding.FactFindingQueueService;

/** The fact-finding officer's queue (screen F1). Paging follows the other list endpoints (default 25, max 100). */
@RestController
@RequestMapping("/queues")
@Validated
public class FactFindingQueueController {
    private static final String QUEUE_ROLES = FactFindingQueueService.QUEUE_ROLES;

    private final FactFindingQueueService queues;

    public FactFindingQueueController(FactFindingQueueService queues) {
        this.queues = queues;
    }

    @GetMapping("/fact-finding")
    @PreAuthorize(QUEUE_ROLES)
    public FactFindingQueueResponse factFinding(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size,
            Authentication authentication
    ) {
        return queues.queue(PageRequest.of(page, size), authentication);
    }
}
