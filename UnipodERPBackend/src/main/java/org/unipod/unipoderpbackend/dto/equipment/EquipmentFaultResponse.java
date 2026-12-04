package org.unipod.unipoderpbackend.dto.equipment;

import java.time.Instant;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.equipment.FaultReport;
import org.unipod.unipoderpbackend.model.equipment.FaultRepairStatus;

public record EquipmentFaultResponse(
        UUID id,
        UUID equipmentId,
        String description,
        String reportedBy,
        Instant reportedAt,
        String repairStatus,
        String assignedTo,
        Instant repairDueAt,
        Long repairCostUgx,
        Instant resolvedAt,
        String resolutionNote,
        boolean slaBreached) {

    public static EquipmentFaultResponse from(FaultReport report, Instant now) {
        return new EquipmentFaultResponse(
                report.getId(),
                report.getEquipmentId(),
                report.getDescription(),
                report.getReportedBy(),
                report.getReportedAt(),
                report.getRepairStatus().name(),
                report.getAssignedTo(),
                report.getRepairDueAt(),
                report.getRepairCostUgx(),
                report.getResolvedAt(),
                report.getResolutionNote(),
                report.getRepairDueAt() != null
                        && (report.getRepairStatus() == FaultRepairStatus.RESOLVED
                                ? report.getResolvedAt() != null && report.getResolvedAt().isAfter(report.getRepairDueAt())
                                : now.isAfter(report.getRepairDueAt())));
    }
}
