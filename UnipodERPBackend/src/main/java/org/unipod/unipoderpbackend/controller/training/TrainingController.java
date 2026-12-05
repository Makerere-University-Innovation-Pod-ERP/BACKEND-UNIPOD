package org.unipod.unipoderpbackend.controller.training;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.operations.BulkAttendancePassRequest;
import org.unipod.unipoderpbackend.dto.operations.BulkAttendancePassResponse;
import org.unipod.unipoderpbackend.dto.training.AttendanceRequest;
import org.unipod.unipoderpbackend.dto.training.CreateFollowUpRequest;
import org.unipod.unipoderpbackend.dto.training.CreateSessionRequest;
import org.unipod.unipoderpbackend.dto.training.FollowUpResponse;
import org.unipod.unipoderpbackend.dto.training.RegisterParticipantRequest;
import org.unipod.unipoderpbackend.dto.training.SessionResponse;
import org.unipod.unipoderpbackend.dto.training.TrainingOverviewResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateFollowUpRequest;
import org.unipod.unipoderpbackend.dto.training.UpdateSessionRequest;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.training.MentorshipService;
import org.unipod.unipoderpbackend.service.training.TrainingParticipantService;
import org.unipod.unipoderpbackend.service.training.TrainingQueryService;
import org.unipod.unipoderpbackend.service.training.TrainingSessionService;

@RestController
@RequestMapping("/operations/training")
@Validated
public class TrainingController {
    // Every role except SUBMITTER may read operations data (D-011); OBSERVER is read-only.
    private static final String READ_ROLES = "hasAnyRole('ADMINISTRATOR', 'DEPARTMENT_COORDINATOR', "
            + "'INNOVATION_COORDINATOR', 'RECEPTIONIST', 'FACT_FINDING_OFFICER', 'REVIEWER', "
            + "'SECTOR_OFFICER', 'IP_LIAISON', 'FINANCE_OFFICER', 'OBSERVER', 'MULTIMEDIA_OFFICER')";
    private static final String MANAGE_ROLES = "hasAnyRole('ADMINISTRATOR', 'DEPARTMENT_COORDINATOR', 'MULTIMEDIA_OFFICER')";

    private final TrainingQueryService queries;
    private final TrainingSessionService sessions;
    private final TrainingParticipantService participants;
    private final MentorshipService mentorship;
    private final CurrentActor currentActor;
    private final DepartmentAccess departmentAccess;

    public TrainingController(
            TrainingQueryService queries,
            TrainingSessionService sessions,
            TrainingParticipantService participants,
            MentorshipService mentorship,
            CurrentActor currentActor,
            DepartmentAccess departmentAccess) {
        this.queries = queries;
        this.sessions = sessions;
        this.participants = participants;
        this.mentorship = mentorship;
        this.currentActor = currentActor;
        this.departmentAccess = departmentAccess;
    }

    @GetMapping("/overview")
    @PreAuthorize(READ_ROLES)
    public TrainingOverviewResponse overview(
            @RequestParam(required = false) UUID departmentId, Authentication authentication) {
        Actor actor = currentActor.from(authentication);
        if (actor.role() == ApiUserRole.MULTIMEDIA_OFFICER) {
            UUID multimediaDepartment = departmentAccess.requireSector(DepartmentCode.MULTIMEDIA);
            if (departmentId != null && !departmentId.equals(multimediaDepartment)) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "The Multimedia Officer can only access the Multimedia department.");
            }
            departmentId = multimediaDepartment;
        }
        return queries.overview(departmentId, actor);
    }

    @GetMapping("/sessions/{id}")
    @PreAuthorize(READ_ROLES)
    public SessionResponse session(@PathVariable UUID id, Authentication authentication) {
        Actor actor = currentActor.from(authentication);
        return queries.session(id, actor);
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse createSession(
            @Valid @RequestBody CreateSessionRequest request, Authentication authentication) {
        return sessions.create(request, currentActor.from(authentication));
    }

    @PutMapping("/sessions/{id}")
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse updateSession(
            @PathVariable UUID id, @Valid @RequestBody UpdateSessionRequest request, Authentication authentication) {
        return sessions.update(id, request, currentActor.from(authentication));
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE_ROLES)
    public void deleteSession(@PathVariable UUID id, Authentication authentication) {
        sessions.delete(id, currentActor.from(authentication));
    }

    @PostMapping("/sessions/{id}/participants")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse registerParticipant(
            @PathVariable UUID id,
            @Valid @RequestBody RegisterParticipantRequest request,
            Authentication authentication) {
        return sessions.registerParticipant(id, request, currentActor.from(authentication));
    }

    @DeleteMapping("/sessions/{id}/participants/{participantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE_ROLES)
    public void removeParticipant(
            @PathVariable UUID id, @PathVariable UUID participantId, Authentication authentication) {
        participants.remove(id, participantId, currentActor.from(authentication));
    }

    @PatchMapping("/sessions/{id}/attendance")
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse recordAttendance(
            @PathVariable UUID id, @Valid @RequestBody AttendanceRequest request, Authentication authentication) {
        return participants.recordAttendance(id, request, currentActor.from(authentication));
    }

    @PostMapping("/sessions/{id}/participants/{participantId}/confirm-payment")
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse confirmPayment(
            @PathVariable UUID id, @PathVariable UUID participantId, Authentication authentication) {
        return participants.confirmPayment(id, participantId, currentActor.from(authentication));
    }

    @PostMapping("/sessions/{id}/participants/{participantId}/pass")
    @PreAuthorize(MANAGE_ROLES)
    public SessionResponse markPassed(
            @PathVariable UUID id, @PathVariable UUID participantId, Authentication authentication) {
        return participants.markPassed(id, participantId, currentActor.from(authentication));
    }

    @PostMapping("/sessions/{id}/attendance/pass")
    @PreAuthorize(MANAGE_ROLES)
    public BulkAttendancePassResponse bulkPass(
            @PathVariable UUID id, @Valid @RequestBody BulkAttendancePassRequest request, Authentication authentication) {
        return participants.bulkPass(id, request.userIds(), currentActor.from(authentication));
    }

    @PostMapping("/mentorship")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MANAGE_ROLES)
    public FollowUpResponse createFollowUp(
            @Valid @RequestBody CreateFollowUpRequest request, Authentication authentication) {
        return mentorship.create(request, currentActor.from(authentication));
    }

    @PatchMapping("/mentorship/{id}")
    @PreAuthorize(MANAGE_ROLES)
    public FollowUpResponse updateFollowUp(
            @PathVariable UUID id, @Valid @RequestBody UpdateFollowUpRequest request, Authentication authentication) {
        return mentorship.update(id, request, currentActor.from(authentication));
    }

    @DeleteMapping("/mentorship/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE_ROLES)
    public void deleteFollowUp(@PathVariable UUID id, Authentication authentication) {
        mentorship.delete(id, currentActor.from(authentication));
    }
}
