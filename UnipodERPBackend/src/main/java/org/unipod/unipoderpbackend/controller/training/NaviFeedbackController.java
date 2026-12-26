package org.unipod.unipoderpbackend.controller.training;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackRequest;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackResponse;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.training.NaviFeedbackService;

@RestController
@RequestMapping("/operations/training/navi-feedback")
public class NaviFeedbackController {
    private final NaviFeedbackService feedback;
    private final CurrentActor currentActor;

    public NaviFeedbackController(NaviFeedbackService feedback, CurrentActor currentActor) {
        this.feedback = feedback;
        this.currentActor = currentActor;
    }

    /** Opt-in reports from the assistant. Accepted quietly: nothing here should ever interrupt the officer. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','DEPARTMENT_COORDINATOR','MULTIMEDIA_OFFICER')")
    public void report(@Valid @RequestBody NaviFeedbackRequest request, Authentication authentication) {
        feedback.record(request, currentActor.from(authentication));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public List<NaviFeedbackResponse> recent(@RequestParam(defaultValue = "200") int limit) {
        return feedback.recent(limit);
    }
}
