package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.training.TrainingTrack;

/**
 * Edits an existing session. The department cannot move: that would break its participants, invoices and
 * department scoping. A missing value keeps what the session already has.
 */
public record UpdateSessionRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 200) String facilitator,
        @NotNull OffsetDateTime date,
        OffsetDateTime endsAt,
        @NotNull @Min(1) Integer capacity,
        @NotBlank @Size(max = 200) String venue,
        @Size(max = 2000) String description,
        @Min(0) Integer fee,
        Boolean safetyCourse,
        Boolean publish,
        @Min(0) Integer studentFee,
        @Min(0) Integer publicFee,
        TrainingTrack track,
        @Size(max = 2000) String modules,
        @Size(max = 200) String certificateTitle,
        UUID facilityId) {
}
