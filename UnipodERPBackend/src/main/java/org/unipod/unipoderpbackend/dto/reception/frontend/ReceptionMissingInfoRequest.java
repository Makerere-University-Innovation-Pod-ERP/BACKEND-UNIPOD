package org.unipod.unipoderpbackend.dto.reception.frontend;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.unipod.unipoderpbackend.dto.operations.NoNullCharacters;

public record ReceptionMissingInfoRequest(
        @Size(max = 50) List<@NotBlank @Size(max = 255) @NoNullCharacters String> items,
        @Size(max = 2000) @NoNullCharacters String note,
        @Size(max = 64) String dueDate
) {}
