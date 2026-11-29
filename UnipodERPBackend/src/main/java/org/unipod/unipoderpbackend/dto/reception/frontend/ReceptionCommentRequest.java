package org.unipod.unipoderpbackend.dto.reception.frontend;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.unipod.unipoderpbackend.dto.operations.NoNullCharacters;

public record ReceptionCommentRequest(@NotBlank @Size(max = 2000) @NoNullCharacters String note) {}
