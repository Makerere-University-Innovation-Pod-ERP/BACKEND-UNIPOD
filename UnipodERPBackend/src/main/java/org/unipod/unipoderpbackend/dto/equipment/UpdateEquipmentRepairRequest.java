package org.unipod.unipoderpbackend.dto.equipment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.unipod.unipoderpbackend.dto.operations.NoNullCharacters;
import org.unipod.unipoderpbackend.model.equipment.FaultRepairStatus;

public record UpdateEquipmentRepairRequest(
        @NotNull FaultRepairStatus status,
        @Size(max = 254) @NoNullCharacters String assignedTo,
        Instant repairDueAt,
        @PositiveOrZero Long repairCostUgx,
        @Size(max = 2000) @NoNullCharacters String resolutionNote) {
}
