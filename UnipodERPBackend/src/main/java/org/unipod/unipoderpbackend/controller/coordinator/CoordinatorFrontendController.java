package org.unipod.unipoderpbackend.controller.coordinator;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.unipod.unipoderpbackend.dto.coordinator.CoordinatorDtos.*;
import org.unipod.unipoderpbackend.service.coordinator.CoordinatorFrontendService;

@RestController
@Validated
@RequestMapping("/coordinator")
@PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR')")
public class CoordinatorFrontendController {
    private final CoordinatorFrontendService service;
    public CoordinatorFrontendController(CoordinatorFrontendService service) { this.service = service; }

    @GetMapping("/briefs")
    public BriefList briefs() { return service.briefs(); }

    @GetMapping("/briefs/{id}")
    public Brief brief(@PathVariable UUID id, Authentication auth) { return service.brief(id, auth); }

    @GetMapping("/reviewers")
    public ReviewerPool reviewers() { return service.reviewers(); }

    @PostMapping("/briefs/{id}/reviewers")
    public Brief assignReviewers(@PathVariable UUID id, @RequestBody(required = false) AssignReviewersRequest request, Authentication auth) { return service.assignReviewers(id, request, auth); }

    @GetMapping("/briefs/{id}/decision")
    public DecisionView decision(@PathVariable UUID id, Authentication auth) { return service.decision(id, auth); }

    @PostMapping("/briefs/{id}/decision")
    public Brief recordDecision(@PathVariable UUID id, @RequestBody(required = false) RecordDecisionRequest request, Authentication auth) { return service.recordDecision(id, request, auth); }

    @GetMapping("/improvements")
    public ImprovementList improvements() { return service.improvements(); }

    @GetMapping("/briefs/{id}/changes")
    public ChangesView changes(@PathVariable UUID id, Authentication auth) { return service.changes(id, auth); }

    @PostMapping("/briefs/{id}/changes")
    public Brief requestChanges(@PathVariable UUID id, @RequestBody(required = false) ChangeRequest request, Authentication auth) { return service.requestChanges(id, request, auth); }

    @GetMapping("/briefs/{id}/versions")
    public VersionsView versions(@PathVariable UUID id, Authentication auth) { return service.versions(id, auth); }

    @PostMapping("/briefs/{id}/versions")
    public Brief recordVersion(@PathVariable UUID id, @RequestBody(required = false) RecordVersionRequest request, Authentication auth) { return service.recordVersion(id, request, auth); }
}
