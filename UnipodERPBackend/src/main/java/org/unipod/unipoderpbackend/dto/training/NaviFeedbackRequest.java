package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record NaviFeedbackRequest(
        @NotEmpty @Size(max = 20) List<@Valid @NotNull Entry> entries) {

    public record Entry(
            @NotBlank @Size(max = 300) String phrase,
            @NotBlank String outcome,
            @NotBlank String mode,
            @Size(max = 40) String expecting,
            @Size(max = 40) String phase,
            @Size(max = 300) String correction) {
    }
}
