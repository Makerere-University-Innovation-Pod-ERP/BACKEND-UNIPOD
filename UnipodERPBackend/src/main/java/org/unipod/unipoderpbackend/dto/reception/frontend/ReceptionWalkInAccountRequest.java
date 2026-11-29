package org.unipod.unipoderpbackend.dto.reception.frontend;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.unipod.unipoderpbackend.dto.operations.NoNullCharacters;

public record ReceptionWalkInAccountRequest(
        @Pattern(regexp = "(?i)^(student|public|organisation)$", message = "type must be student, public, or organisation") String type,
        @Size(max = 200) @NoNullCharacters String fullName,
        @NotBlank @Email @Size(max = 254) String email
) {}
