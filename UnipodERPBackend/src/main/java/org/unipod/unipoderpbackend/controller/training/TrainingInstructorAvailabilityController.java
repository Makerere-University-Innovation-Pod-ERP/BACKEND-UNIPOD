package org.unipod.unipoderpbackend.controller.training;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.training.CreateInstructorAvailabilityRequest;
import org.unipod.unipoderpbackend.dto.training.InstructorAvailabilityResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateInstructorAvailabilityRequest;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.training.TrainingInstructorAvailabilityService;

@RestController
@RequestMapping("/operations/training/instructor-availability")
public class TrainingInstructorAvailabilityController {
    private static final String MANAGE_ROLES =
            "hasAnyRole('ADMINISTRATOR','DEPARTMENT_COORDINATOR','MULTIMEDIA_OFFICER')";

    private final TrainingInstructorAvailabilityService availability;
    private final CurrentActor currentActor;

    public TrainingInstructorAvailabilityController(
            TrainingInstructorAvailabilityService availability,
            CurrentActor currentActor) {
        this.availability = availability;
        this.currentActor = currentActor;
    }

    @GetMapping
    @PreAuthorize(MANAGE_ROLES)
    public List<InstructorAvailabilityResponse> list(Authentication authentication) {
        return availability.list(currentActor.from(authentication));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MANAGE_ROLES)
    public InstructorAvailabilityResponse create(
            @Valid @RequestBody CreateInstructorAvailabilityRequest request,
            Authentication authentication) {
        Actor actor = currentActor.from(authentication);
        return availability.create(request, actor);
    }

    @PutMapping("/{id}")
    @PreAuthorize(MANAGE_ROLES)
    public InstructorAvailabilityResponse update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateInstructorAvailabilityRequest request,
            Authentication authentication) {
        return availability.update(id, request, currentActor.from(authentication));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE_ROLES)
    public void delete(@PathVariable UUID id, Authentication authentication) {
        availability.delete(id, currentActor.from(authentication));
    }
}
