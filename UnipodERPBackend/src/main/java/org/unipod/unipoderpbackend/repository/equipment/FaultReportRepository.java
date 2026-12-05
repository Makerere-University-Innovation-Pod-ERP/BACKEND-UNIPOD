package org.unipod.unipoderpbackend.repository.equipment;

import java.util.UUID;
import java.util.List;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.unipod.unipoderpbackend.model.equipment.FaultReport;
import org.unipod.unipoderpbackend.model.equipment.FaultRepairStatus;

public interface FaultReportRepository extends JpaRepository<FaultReport, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select report from FaultReport report where report.id = :id")
    java.util.Optional<FaultReport> findByIdForUpdate(@Param("id") UUID id);

    List<FaultReport> findByEquipmentIdOrderByReportedAtDesc(UUID equipmentId);
    boolean existsByEquipmentId(UUID equipmentId);
    boolean existsByEquipmentIdAndRepairStatusNot(UUID equipmentId, FaultRepairStatus status);
}
