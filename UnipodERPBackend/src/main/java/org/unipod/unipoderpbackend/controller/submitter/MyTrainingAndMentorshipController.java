package org.unipod.unipoderpbackend.controller.submitter;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.submitter.MyTrainingAndMentorshipResponse;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.submitter.MyTrainingAndMentorshipService;

@RestController
@RequestMapping("/me/training-and-mentorship")
public class MyTrainingAndMentorshipController {
    private final MyTrainingAndMentorshipService service;
    private final CurrentActor currentActor;

    public MyTrainingAndMentorshipController(MyTrainingAndMentorshipService service, CurrentActor currentActor) {
        this.service = service;
        this.currentActor = currentActor;
    }

    @GetMapping
    @PreAuthorize("hasRole('SUBMITTER')")
    public MyTrainingAndMentorshipResponse mine(Authentication authentication) {
        return service.forSubmitter(currentActor.from(authentication).email());
    }
}
