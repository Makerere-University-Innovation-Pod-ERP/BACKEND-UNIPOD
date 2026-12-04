package org.unipod.unipoderpbackend.repository.training;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.unipod.unipoderpbackend.model.training.TrainingInstructorAvailability;

public interface TrainingInstructorAvailabilityRepository
        extends JpaRepository<TrainingInstructorAvailability, UUID> {
    List<TrainingInstructorAvailability> findByDepartmentIdOrderByFacilitatorAscDayOfWeekAscStartsAtAsc(
            UUID departmentId);

    List<TrainingInstructorAvailability> findByDepartmentIdAndFacilitatorIgnoreCaseAndActiveTrue(
            UUID departmentId, String facilitator);
}
