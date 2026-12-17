package org.unipod.unipoderpbackend.controller.media;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.unipod.unipoderpbackend.dto.media.MediaStudio;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.media.MediaBoardRequest;
import org.unipod.unipoderpbackend.dto.media.UpdateMediaDetailsRequest;
import org.unipod.unipoderpbackend.dto.media.UpdateMediaStatusRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaDeliverRequest;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.media.MediaBoardService;

/** The media board's writes: moving a card forward and setting its studio, assignee, date and description. */
@RestController
@RequestMapping("/operations/media/requests")
@Validated
public class MediaBoardEditController {
    private static final String MANAGE_ROLES = "hasAnyRole('ADMINISTRATOR', 'DEPARTMENT_COORDINATOR', 'MULTIMEDIA_OFFICER')";

    private final MediaBoardService board;
    private final CurrentActor currentActor;

    public MediaBoardEditController(MediaBoardService board, CurrentActor currentActor) {
        this.board = board;
        this.currentActor = currentActor;
    }

    @GetMapping("/studios")
    @PreAuthorize(MANAGE_ROLES)
    public List<MediaStudio> studios(Authentication authentication) {
        return board.studios(currentActor.from(authentication));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize(MANAGE_ROLES)
    public MediaBoardRequest changeStatus(
            @PathVariable UUID id, @Valid @RequestBody UpdateMediaStatusRequest request, Authentication authentication) {
        return board.changeStatus(id, request.status(), currentActor.from(authentication));
    }

    @PostMapping("/{id}/deliver")
    @PreAuthorize(MANAGE_ROLES)
    public MediaBoardRequest deliver(
            @PathVariable UUID id,
            @Valid @RequestBody MediaDeliverRequest request,
            Authentication authentication) {
        return board.deliver(id, request, currentActor.from(authentication));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize(MANAGE_ROLES)
    public MediaBoardRequest complete(@PathVariable UUID id, Authentication authentication) {
        return board.complete(id, currentActor.from(authentication));
    }

    @PatchMapping("/{id}/details")
    @PreAuthorize(MANAGE_ROLES)
    public MediaBoardRequest updateDetails(
            @PathVariable UUID id, @Valid @RequestBody UpdateMediaDetailsRequest request, Authentication authentication) {
        return board.updateDetails(id, request, currentActor.from(authentication));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE_ROLES)
    public void cancel(@PathVariable UUID id, Authentication authentication) {
        board.cancel(id, currentActor.from(authentication));
    }
}
