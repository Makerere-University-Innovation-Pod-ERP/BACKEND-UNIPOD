package org.unipod.unipoderpbackend.service.equipment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.unipod.unipoderpbackend.dto.equipment.UpdateEquipmentRepairRequest;
import org.unipod.unipoderpbackend.exception.equipment.EquipmentConflictException;
import org.unipod.unipoderpbackend.exception.equipment.EquipmentNotFoundException;
import org.unipod.unipoderpbackend.exception.equipment.InvalidEquipmentException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.equipment.EquipmentItem;
import org.unipod.unipoderpbackend.model.equipment.EquipmentState;
import org.unipod.unipoderpbackend.model.equipment.FaultReport;
import org.unipod.unipoderpbackend.model.equipment.FaultRepairStatus;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.equipment.EquipmentItemRepository;
import org.unipod.unipoderpbackend.repository.equipment.FaultReportRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;
import org.unipod.unipoderpbackend.service.operations.ManagerNotifier;

@ExtendWith(MockitoExtension.class)
class EquipmentServiceRepairTest {
    private static final Instant NOW = Instant.parse("2026-12-04T08:00:00Z");
    private static final DepartmentCode DEPARTMENT = DepartmentCode.MULTIMEDIA;

    @Mock
    private EquipmentItemRepository equipment;
    @Mock
    private org.unipod.unipoderpbackend.repository.equipment.EquipmentLoanRepository loans;
    @Mock
    private FaultReportRepository reports;
    @Mock
    private DepartmentAccess access;
    @Mock
    private AuditService audit;
    @Mock
    private ManagerNotifier notifier;
    @Mock
    private EntityManager entityManager;

    private EquipmentService service;

    @BeforeEach
    void createService() {
        service = new EquipmentService(
                equipment,
                loans,
                reports,
                access,
                audit,
                notifier,
                Clock.fixed(NOW, ZoneOffset.UTC),
                entityManager);
    }

    @Test
    void resolvingARepairWithoutAResolutionNoteIsRejectedBeforeAnythingIsSavedOrAudited() {
        EquipmentItem item = faultyEquipment();
        FaultReport report = reportOn(item);
        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", null, null, null, NOW);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(reports.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));

        assertThrows(InvalidEquipmentException.class, () -> service.updateRepair(
                actor(), DEPARTMENT, report.getId(), repairRequest(FaultRepairStatus.RESOLVED, " ", "Technician A")));

        assertEquals(FaultRepairStatus.IN_REPAIR, report.getRepairStatus());
        assertEquals(EquipmentState.FAULTY, item.getState());
        verify(reports, never()).saveAndFlush(any(FaultReport.class));
        verifyNoInteractions(audit);
    }

    @Test
    void resolvingTheLastOpenReportMarksTheEquipmentWorkingAndLogsBothAuditEvents() {
        EquipmentItem item = faultyEquipment();
        FaultReport report = reportOn(item);
        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", null, 0L, null, NOW);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(reports.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));
        when(reports.existsByEquipmentIdAndRepairStatusNot(item.getId(), FaultRepairStatus.RESOLVED))
                .thenReturn(false);

        service.updateRepair(actor(), DEPARTMENT, report.getId(),
                repairRequest(FaultRepairStatus.RESOLVED, "Replaced the ballast", "Technician A"));

        assertEquals(FaultRepairStatus.RESOLVED, report.getRepairStatus());
        assertEquals("Replaced the ballast", report.getResolutionNote());
        assertEquals(NOW, report.getResolvedAt());
        assertEquals(EquipmentState.AVAILABLE, item.getState());
        verify(reports).saveAndFlush(report);
        verify(entityManager).refresh(report, LockModeType.PESSIMISTIC_WRITE);
        verify(reports).existsByEquipmentIdAndRepairStatusNot(item.getId(), FaultRepairStatus.RESOLVED);

        ArgumentCaptor<AuditEvent> events = ArgumentCaptor.forClass(AuditEvent.class);
        verify(audit, times(2)).log(events.capture());
        List<AuditEvent> logged = events.getAllValues();

        AuditEvent repairEvent = logged.get(0);
        assertEquals("equipment.repair_updated", repairEvent.action());
        assertEquals("fault_report", repairEvent.entityType());
        assertEquals(report.getId(), repairEvent.entityId());
        assertEquals("EquipmentRepairAuditSnapshot", repairEvent.before().getClass().getSimpleName());
        assertEquals("EquipmentRepairAuditSnapshot", repairEvent.after().getClass().getSimpleName());
        assertTrue(repairEvent.before().toString().contains("status=IN_REPAIR"));
        assertTrue(repairEvent.before().toString().contains("assigned=true"));
        assertTrue(repairEvent.after().toString().contains("status=RESOLVED"));

        AuditEvent workingEvent = logged.get(1);
        assertEquals("equipment.marked_working", workingEvent.action());
        assertEquals("equipment_item", workingEvent.entityType());
        assertEquals(item.getId(), workingEvent.entityId());
        EquipmentAuditSnapshot workingBefore =
                assertInstanceOf(EquipmentAuditSnapshot.class, workingEvent.before());
        EquipmentAuditSnapshot workingAfter =
                assertInstanceOf(EquipmentAuditSnapshot.class, workingEvent.after());
        assertEquals("FAULTY", workingBefore.state());
        assertEquals("AVAILABLE", workingAfter.state());
        assertNull(workingAfter.reportId());
    }

    @Test
    void updatingAFaultForAnotherDepartmentIsRejectedAndNoRepairIsSaved() {
        EquipmentItem item = faultyEquipment();
        FaultReport report = reportOn(item);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.empty());

        assertThrows(EquipmentNotFoundException.class, () -> service.updateRepair(
                actor(), DEPARTMENT, report.getId(),
                repairRequest(FaultRepairStatus.RESOLVED, "Replaced the ballast", "Technician A")));

        verify(reports, never()).saveAndFlush(any(FaultReport.class));
        verifyNoInteractions(audit);
    }

    @Test
    void aBlankAssigneeCannotClearAnExistingRepairAssigneeAtServiceLevel() {
        EquipmentItem item = faultyEquipment();
        FaultReport report = reportOn(item);
        report.updateRepair(FaultRepairStatus.IN_REPAIR, "Technician A", null, null, null, NOW);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(reports.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));

        assertThrows(InvalidEquipmentException.class, () -> service.updateRepair(
                actor(), DEPARTMENT, report.getId(),
                repairRequest(FaultRepairStatus.IN_REPAIR, null, "  ")));

        assertEquals(FaultRepairStatus.IN_REPAIR, report.getRepairStatus());
        assertEquals("Technician A", report.getAssignedTo());
        verify(reports, never()).saveAndFlush(any(FaultReport.class));
        verifyNoInteractions(audit);
    }

    @Test
    void refusesToDeleteEquipmentWithLoanHistory() {
        EquipmentItem item = equipmentItem();
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(loans.existsByEquipmentId(item.getId())).thenReturn(true);

        assertThrows(EquipmentConflictException.class,
                () -> service.delete(actor(), DEPARTMENT, item.getId()));

        verify(equipment, never()).delete(any(EquipmentItem.class));
        verifyNoInteractions(audit);
    }

    @Test
    void refusesToDeleteEquipmentWithFaultHistory() {
        EquipmentItem item = equipmentItem();
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(loans.existsByEquipmentId(item.getId())).thenReturn(false);
        when(reports.existsByEquipmentId(item.getId())).thenReturn(true);

        assertThrows(EquipmentConflictException.class,
                () -> service.delete(actor(), DEPARTMENT, item.getId()));

        verify(equipment, never()).delete(any(EquipmentItem.class));
        verifyNoInteractions(audit);
    }

    @Test
    void deletesEquipmentWithoutLoanOrFaultHistoryAndRecordsIt() {
        EquipmentItem item = equipmentItem();
        when(equipment.findByIdForUpdate(item.getId())).thenReturn(Optional.of(item));
        when(loans.existsByEquipmentId(item.getId())).thenReturn(false);
        when(reports.existsByEquipmentId(item.getId())).thenReturn(false);

        service.delete(actor(), DEPARTMENT, item.getId());

        verify(equipment).delete(item);
        verify(equipment).flush();
        verify(audit).log(any());
    }

    private static EquipmentItem equipmentItem() {
        return new EquipmentItem(
                UUID.randomUUID(), DEPARTMENT, "Projector", "Display", "MM-001", 2, "Store", "", NOW);
    }

    private static EquipmentItem faultyEquipment() {
        EquipmentItem item = new EquipmentItem(
                UUID.randomUUID(), DEPARTMENT, "Projector", "Display", "MM-001", 2, "Store", "", NOW);
        item.reportFault("Ballast flickers", NOW);
        return item;
    }

    private static FaultReport reportOn(EquipmentItem item) {
        return FaultReport.forEquipment(item.getId(), "Ballast flickers", "reporter@example.com", NOW);
    }

    private static UpdateEquipmentRepairRequest repairRequest(
            FaultRepairStatus status, String resolutionNote, String assignedTo) {
        return new UpdateEquipmentRepairRequest(status, assignedTo, null, null, resolutionNote);
    }

    private static Actor actor() {
        return new Actor("manager@example.test", ApiUserRole.ADMINISTRATOR, Set.of());
    }
}
