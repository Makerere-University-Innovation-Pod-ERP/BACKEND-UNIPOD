package org.unipod.unipoderpbackend.model.equipment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A report that something is wrong with a piece of equipment or a machine. The description is free text: it is
 * kept here for the people who fix things and is deliberately never copied into the audit log.
 */
@Entity
@Table(name = "fault_reports")
public class FaultReport {
    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private FaultKind kind;

    @Column(name = "equipment_id")
    private UUID equipmentId;

    @Column(name = "machine_id")
    private UUID machineId;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(name = "photo_name", length = 255)
    private String photoName;

    @Column(name = "reported_by", nullable = false, length = 254)
    private String reportedBy;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "repair_status", nullable = false, length = 16)
    private FaultRepairStatus repairStatus = FaultRepairStatus.OPEN;

    @Column(name = "assigned_to", length = 254)
    private String assignedTo;

    @Column(name = "repair_due_at")
    private Instant repairDueAt;

    @Column(name = "repair_cost_ugx")
    private Long repairCostUgx;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolution_note", length = 2000)
    private String resolutionNote;

    protected FaultReport() {
    }

    private FaultReport(UUID id, FaultKind kind, UUID equipmentId, UUID machineId, String description,
                        String photoName, String reportedBy, Instant reportedAt) {
        this.id = id;
        this.kind = kind;
        this.equipmentId = equipmentId;
        this.machineId = machineId;
        this.description = description.trim();
        this.photoName = photoName;
        this.reportedBy = reportedBy;
        this.reportedAt = reportedAt;
    }

    public static FaultReport forEquipment(UUID equipmentId, String description, String reportedBy, Instant now) {
        return new FaultReport(UUID.randomUUID(), FaultKind.FAULT, equipmentId, null, description, null, reportedBy, now);
    }

    public static FaultReport forMachine(UUID machineId, FaultKind kind, String description, String photoName,
                                         String reportedBy, Instant now) {
        return new FaultReport(UUID.randomUUID(), kind, null, machineId, description, photoName, reportedBy, now);
    }

    public void updateRepair(FaultRepairStatus target, String assignedTo, Instant dueAt, Long costUgx,
                             String resolutionNote, Instant now) {
        boolean validTransition = switch (repairStatus) {
            case OPEN -> target == FaultRepairStatus.OPEN
                    || target == FaultRepairStatus.IN_REPAIR
                    || target == FaultRepairStatus.RESOLVED;
            case IN_REPAIR -> target == FaultRepairStatus.IN_REPAIR || target == FaultRepairStatus.RESOLVED;
            case RESOLVED -> false;
        };
        if (!validTransition) {
            throw new org.unipod.unipoderpbackend.exception.equipment.EquipmentConflictException(
                    "A resolved fault report cannot be changed.");
        }
        String cleanedAssignee = clean(assignedTo);
        String cleanedResolution = clean(resolutionNote);
        String nextAssignee = assignedTo != null ? cleanedAssignee : this.assignedTo;
        if (target == FaultRepairStatus.IN_REPAIR && nextAssignee == null) {
            throw new org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException(
                    "Assign a technician before starting the repair.");
        }
        if (target == FaultRepairStatus.RESOLVED && cleanedResolution == null) {
            throw new org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException(
                    "A resolution note is required to close the repair.");
        }
        if (costUgx != null && costUgx < 0) {
            throw new org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException(
                    "Repair cost cannot be negative.");
        }
        if (assignedTo != null) {
            this.assignedTo = cleanedAssignee;
        }
        if (dueAt != null) {
            this.repairDueAt = dueAt;
        }
        if (costUgx != null) {
            this.repairCostUgx = costUgx;
        }
        if (target == FaultRepairStatus.RESOLVED) {
            this.resolutionNote = cleanedResolution;
            this.resolvedAt = now;
        }
        this.repairStatus = target;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public UUID getId() { return id; }
    public FaultKind getKind() { return kind; }
    public UUID getEquipmentId() { return equipmentId; }
    public UUID getMachineId() { return machineId; }
    public String getDescription() { return description; }
    public String getPhotoName() { return photoName; }
    public String getReportedBy() { return reportedBy; }
    public Instant getReportedAt() { return reportedAt; }
    public FaultRepairStatus getRepairStatus() { return repairStatus; }
    public String getAssignedTo() { return assignedTo; }
    public Instant getRepairDueAt() { return repairDueAt; }
    public Long getRepairCostUgx() { return repairCostUgx; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolutionNote() { return resolutionNote; }
}
