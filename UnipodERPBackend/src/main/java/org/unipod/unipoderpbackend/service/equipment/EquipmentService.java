package org.unipod.unipoderpbackend.service.equipment;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.equipment.CreateEquipmentRequest;
import org.unipod.unipoderpbackend.dto.equipment.EquipmentFaultResponse;
import org.unipod.unipoderpbackend.dto.equipment.UpdateEquipmentRepairRequest;
import org.unipod.unipoderpbackend.dto.equipment.UpdateEquipmentRequest;
import org.unipod.unipoderpbackend.exception.equipment.EquipmentConflictException;
import org.unipod.unipoderpbackend.exception.equipment.EquipmentNotFoundException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.equipment.EquipmentItem;
import org.unipod.unipoderpbackend.model.equipment.EquipmentState;
import org.unipod.unipoderpbackend.model.equipment.FaultReport;
import org.unipod.unipoderpbackend.model.equipment.FaultRepairStatus;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.equipment.EquipmentItemRepository;
import org.unipod.unipoderpbackend.repository.equipment.EquipmentLoanRepository;
import org.unipod.unipoderpbackend.repository.equipment.FaultReportRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.operations.ConstraintViolations;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.operations.ManagerNotifier;

/** The equipment register of a department: list it, add to it, report a fault on an item. */
@Service
public class EquipmentService {
    static final String ENTITY = "equipment_item";

    private final EquipmentItemRepository equipment;
    private final EquipmentLoanRepository loans;
    private final FaultReportRepository reports;
    private final DepartmentAccess access;
    private final AuditService audit;
    private final ManagerNotifier notifier;
    private final Clock clock;
    private final EntityManager entityManager;

    public EquipmentService(EquipmentItemRepository equipment, EquipmentLoanRepository loans,
                            FaultReportRepository reports, DepartmentAccess access, AuditService audit,
                            ManagerNotifier notifier, Clock clock, EntityManager entityManager) {
        this.equipment = equipment;
        this.loans = loans;
        this.reports = reports;
        this.access = access;
        this.audit = audit;
        this.notifier = notifier;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<EquipmentItem> list(DepartmentCode department) {
        return equipment.findByDepartmentOrdered(department);
    }

    @Transactional(readOnly = true)
    public EquipmentItem get(DepartmentCode department, UUID equipmentId) {
        return equipment.findById(equipmentId)
                .filter(item -> item.getDepartment() == department)
                .orElseThrow(EquipmentNotFoundException::equipment);
    }

    @Transactional
    public EquipmentItem update(
            Actor actor, DepartmentCode department, UUID equipmentId, UpdateEquipmentRequest request) {
        access.require(actor, department);
        EquipmentItem item = lockInDepartment(equipmentId, department);
        if (equipment.existsByAssetTagIgnoringCaseAndIdNot(request.assetTag().trim(), equipmentId)) {
            throw tagTaken();
        }
        EquipmentAuditSnapshot before = EquipmentAuditSnapshot.of(item);
        item.updateDetails(request.name(), request.category(), request.assetTag(), request.totalQuantity(),
                request.location(), request.note(), clock.instant());
        try {
            equipment.saveAndFlush(item);
        } catch (DataIntegrityViolationException raced) {
            if (ConstraintViolations.named(raced, "uq_equipment_items_asset_tag")) {
                throw tagTaken();
            }
            throw raced;
        }
        audit.log(AuditEvent.changed(actor, "equipment.updated", ENTITY, item.getId(), before,
                EquipmentAuditSnapshot.of(item)));
        return item;
    }

    @Transactional
    public void delete(Actor actor, DepartmentCode department, UUID equipmentId) {
        access.require(actor, department);
        EquipmentItem item = lockInDepartment(equipmentId, department);
        if (loans.existsByEquipmentId(equipmentId)) {
            throw new EquipmentConflictException(
                    "This equipment has loan history and cannot be deleted. Mark it faulty or under maintenance instead.");
        }
        if (reports.existsByEquipmentId(equipmentId)) {
            throw new EquipmentConflictException(
                    "This equipment has fault reports and cannot be deleted. Mark it under maintenance instead.");
        }
        EquipmentAuditSnapshot before = EquipmentAuditSnapshot.of(item);
        equipment.delete(item);
        equipment.flush();
        audit.log(AuditEvent.changed(actor, "equipment.deleted", ENTITY, equipmentId, before, null));
    }

    @Transactional
    public EquipmentItem register(Actor actor, DepartmentCode department, CreateEquipmentRequest request) {
        access.require(actor, department);
        if (equipment.existsByAssetTagIgnoringCase(request.assetTag().trim())) {
            throw tagTaken();
        }
        EquipmentItem item = new EquipmentItem(UUID.randomUUID(), department, request.name(), request.category(),
                request.assetTag(), request.totalQuantity(), request.location(), request.note(), clock.instant());
        try {
            equipment.saveAndFlush(item);
        } catch (DataIntegrityViolationException raced) {
            // Two people registered the same tag at once and the unique index decided; any other failure is not a clash.
            if (ConstraintViolations.named(raced, "uq_equipment_items_asset_tag")) {
                throw tagTaken();
            }
            throw raced;
        }
        audit.log(AuditEvent.created(actor, "equipment.registered", ENTITY, item.getId(), EquipmentAuditSnapshot.of(item)));
        return item;
    }

    /** Flags the item faulty, keeps the report, tells the managers. The description never reaches the audit log. */
    @Transactional
    public EquipmentItem reportFault(Actor actor, DepartmentCode department, UUID equipmentId, String description) {
        access.require(actor, department);
        EquipmentItem item = lockInDepartment(equipmentId, department);
        EquipmentAuditSnapshot before = EquipmentAuditSnapshot.of(item);
        Instant now = clock.instant();

        item.reportFault(description, now);
        FaultReport report = FaultReport.forEquipment(item.getId(), description, actor.email(), now);
        reports.save(report);

        audit.log(AuditEvent.changed(actor, "equipment.fault_reported", ENTITY, item.getId(), before,
                EquipmentAuditSnapshot.of(item, report.getId())));
        notifier.notifyManagers(department, NotificationType.FAULT_REPORTED,
                "Fault reported: " + item.getName(),
                "A fault was reported on " + item.getName() + " (" + item.getAssetTag() + ").", ENTITY, item.getId());
        return item;
    }

    @Transactional
    public EquipmentItem markWorking(Actor actor, DepartmentCode department, UUID equipmentId, String note) {
        access.require(actor, department);
        EquipmentItem item = lockInDepartment(equipmentId, department);
        EquipmentAuditSnapshot before = EquipmentAuditSnapshot.of(item);
        Instant now = clock.instant();
        List<FaultReport> unresolvedReports = reports.findByEquipmentIdOrderByReportedAtDesc(item.getId()).stream()
                .filter(report -> report.getRepairStatus() != FaultRepairStatus.RESOLVED)
                .toList();
        if (!unresolvedReports.isEmpty() && (note == null || note.isBlank())) {
            throw new org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException(
                    "Add a resolution note before marking the equipment working.");
        }

        item.markWorking(note, now);
        for (FaultReport report : unresolvedReports) {
            EquipmentRepairAuditSnapshot beforeRepair = EquipmentRepairAuditSnapshot.from(report);
            report.updateRepair(FaultRepairStatus.RESOLVED, null, null, null, note, now);
            audit.log(AuditEvent.changed(
                    actor,
                    "equipment.repair_updated",
                    "fault_report",
                    report.getId(),
                    beforeRepair,
                    EquipmentRepairAuditSnapshot.from(report)));
        }

        audit.log(AuditEvent.changed(actor, "equipment.marked_working", ENTITY, item.getId(), before,
                EquipmentAuditSnapshot.of(item)));
        return item;
    }

    @Transactional(readOnly = true)
    public List<EquipmentFaultResponse> faultHistory(Actor actor, DepartmentCode department, UUID equipmentId) {
        access.require(actor, department);
        EquipmentItem item = equipment.findById(equipmentId)
                .filter(existing -> existing.getDepartment() == department)
                .orElseThrow(EquipmentNotFoundException::equipment);
        Instant now = clock.instant();
        return reports.findByEquipmentIdOrderByReportedAtDesc(item.getId()).stream()
                .map(report -> EquipmentFaultResponse.from(report, now))
                .toList();
    }

    @Transactional
    public EquipmentFaultResponse updateRepair(
            Actor actor,
            DepartmentCode department,
            UUID faultId,
            UpdateEquipmentRepairRequest request) {
        access.require(actor, department);
        FaultReport reportSnapshot = reports.findById(faultId)
                .filter(existing -> existing.getEquipmentId() != null)
                .orElseThrow(EquipmentNotFoundException::equipment);
        EquipmentItem item = lockInDepartment(reportSnapshot.getEquipmentId(), department);
        FaultReport report = reports.findByIdForUpdate(faultId)
                .filter(existing -> item.getId().equals(existing.getEquipmentId()))
                .orElseThrow(EquipmentNotFoundException::equipment);
        entityManager.refresh(report, LockModeType.PESSIMISTIC_WRITE);
        EquipmentRepairAuditSnapshot beforeRepair = EquipmentRepairAuditSnapshot.from(report);
        EquipmentAuditSnapshot beforeItem = EquipmentAuditSnapshot.of(item);
        Instant now = clock.instant();
        report.updateRepair(
                request.status(),
                request.assignedTo(),
                request.repairDueAt(),
                request.repairCostUgx(),
                request.resolutionNote(),
                now);
        reports.saveAndFlush(report);
        boolean equipmentCleared = false;
        if (report.getRepairStatus() == FaultRepairStatus.RESOLVED
                && !reports.existsByEquipmentIdAndRepairStatusNot(item.getId(), FaultRepairStatus.RESOLVED)
                && item.getState() == EquipmentState.FAULTY) {
            item.markWorking(request.resolutionNote(), now);
            equipmentCleared = true;
        }
        audit.log(AuditEvent.changed(
                actor,
                "equipment.repair_updated",
                "fault_report",
                report.getId(),
                beforeRepair,
                EquipmentRepairAuditSnapshot.from(report)));
        if (equipmentCleared) {
            audit.log(AuditEvent.changed(
                    actor,
                    "equipment.marked_working",
                    ENTITY,
                    item.getId(),
                    beforeItem,
                    EquipmentAuditSnapshot.of(item, null)));
        }
        return EquipmentFaultResponse.from(report, now);
    }

    /** Locks the row for the rest of the transaction; an item of another department is as good as missing. */
    EquipmentItem lockInDepartment(UUID equipmentId, DepartmentCode department) {
        return equipment.findByIdForUpdate(equipmentId)
                .filter(item -> item.getDepartment() == department)
                .orElseThrow(EquipmentNotFoundException::equipment);
    }

    private static EquipmentConflictException tagTaken() {
        return new EquipmentConflictException("That asset tag is already in the register.");
    }

    private record EquipmentRepairAuditSnapshot(
            FaultRepairStatus status,
            boolean assigned,
            Instant repairDueAt,
            Long repairCostUgx) {

        private static EquipmentRepairAuditSnapshot from(FaultReport report) {
            return new EquipmentRepairAuditSnapshot(
                    report.getRepairStatus(),
                    report.getAssignedTo() != null,
                    report.getRepairDueAt(),
                    report.getRepairCostUgx());
        }
    }
}
