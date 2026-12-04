package org.unipod.unipoderpbackend.model.equipment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.equipment.EquipmentFaultResponse;
import org.unipod.unipoderpbackend.exception.equipment.EquipmentConflictException;
import org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException;

class FaultReportRepairTest {
    private static final Instant REPORTED_AT = Instant.parse("2026-11-10T09:00:00Z");
    private static final Instant DUE_AT = Instant.parse("2026-11-12T09:00:00Z");
    private static final Instant RESOLVED_AT = Instant.parse("2026-11-13T09:00:00Z");

    @Test
    void requiresAnAssigneeBeforeStartingRepairAndTracksCostAndTargetDate() {
        FaultReport report = report();

        assertThrows(InvalidEquipmentException.class, () -> report.updateRepair(
                FaultRepairStatus.IN_REPAIR, null, DUE_AT, null, null, RESOLVED_AT));
        assertEquals(FaultRepairStatus.OPEN, report.getRepairStatus());

        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", DUE_AT, 125_000L, null, RESOLVED_AT);

        assertEquals(FaultRepairStatus.IN_REPAIR, report.getRepairStatus());
        assertEquals("Technician A", report.getAssignedTo());
        assertEquals(DUE_AT, report.getRepairDueAt());
        assertEquals(125_000L, report.getRepairCostUgx());
        assertTrue(EquipmentFaultResponse.from(report, RESOLVED_AT).slaBreached());
    }

    @Test
    void resolutionRequiresANoteAndResolvedReportsCannotBeReopened() {
        FaultReport report = report();
        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", null, 0L, null, RESOLVED_AT);

        assertThrows(InvalidEquipmentException.class, () -> report.updateRepair(
                FaultRepairStatus.RESOLVED, null, null, null, " ", RESOLVED_AT));
        report.updateRepair(FaultRepairStatus.RESOLVED, null, null, null, "Replaced the ballast", RESOLVED_AT);

        assertEquals(FaultRepairStatus.RESOLVED, report.getRepairStatus());
        assertEquals(RESOLVED_AT, report.getResolvedAt());
        assertEquals("Replaced the ballast", report.getResolutionNote());
        assertFalse(EquipmentFaultResponse.from(report, RESOLVED_AT.plusSeconds(60)).slaBreached());
        assertThrows(EquipmentConflictException.class, () -> report.updateRepair(
                FaultRepairStatus.OPEN, null, null, null, null, RESOLVED_AT));
    }

    @Test
    void aBlankAssigneeCannotClearAnExistingRepairAssignee() {
        FaultReport report = report();
        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", null, null, null, RESOLVED_AT);

        assertThrows(InvalidEquipmentException.class, () -> report.updateRepair(
                FaultRepairStatus.IN_REPAIR, "  ", null, null, null, RESOLVED_AT));

        assertEquals(FaultRepairStatus.IN_REPAIR, report.getRepairStatus());
        assertEquals("Technician A", report.getAssignedTo());
    }

    @Test
    void rejectsNegativeRepairCosts() {
        FaultReport report = report();

        assertThrows(InvalidEquipmentException.class, () -> report.updateRepair(
                FaultRepairStatus.OPEN, null, null, -1L, null, RESOLVED_AT));
    }

    private static FaultReport report() {
        return FaultReport.forEquipment(UUID.randomUUID(), "Ballast flickers", "reporter@example.com", REPORTED_AT);
    }
}
