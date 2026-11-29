package org.unipod.unipoderpbackend.controller.reception;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.unipod.unipoderpbackend.dto.reception.frontend.*;
import org.unipod.unipoderpbackend.service.reception.ReceptionFrontendService;

@RestController
@Validated
@RequestMapping("/reception")
@PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','RECEPTIONIST','FACT_FINDING_OFFICER')")
public class ReceptionFrontendController {
    private final ReceptionFrontendService service;
    public ReceptionFrontendController(ReceptionFrontendService service) { this.service = service; }

    @GetMapping("/briefs")
    public ReceptionHomeResponse home(@RequestParam(required = false) String q, Authentication auth) { return service.home(q, auth); }

    @GetMapping("/missing-documents")
    public List<ReceptionBriefSummaryResponse> missing(@RequestParam(required = false) String q, Authentication auth) { return service.missingDocuments(q, auth); }

    @GetMapping("/briefs/{id}")
    public ReceptionBriefResponse get(@PathVariable UUID id, Authentication auth) { return service.get(id, auth); }

    @GetMapping("/departments")
    public List<ReceptionDepartmentResponse> departments() { return service.departments(); }

    @PostMapping("/briefs/{id}/comments")
    public ReceptionBriefResponse comment(@PathVariable UUID id, @Valid @RequestBody(required = false) ReceptionCommentRequest request, Authentication auth) { return service.comment(id, request, auth); }

    @PostMapping("/briefs/{id}/missing-info")
    public ReceptionBriefResponse missingInfo(@PathVariable UUID id, @Valid @RequestBody(required = false) ReceptionMissingInfoRequest request, Authentication auth) { return service.requestMissingInfo(id, request, auth); }

    @PostMapping("/briefs/{id}/forward")
    public ReceptionBriefResponse forward(@PathVariable UUID id, @RequestBody(required = false) ReceptionForwardRequest request, Authentication auth) { return service.forward(id, request, auth); }

    @PostMapping("/walk-in-accounts")
    public ReceptionWalkInAccountResponse walkIn(@Valid @RequestBody(required = false) ReceptionWalkInAccountRequest request) { return service.walkInAccount(request); }
}
