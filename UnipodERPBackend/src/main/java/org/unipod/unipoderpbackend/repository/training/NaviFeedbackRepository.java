package org.unipod.unipoderpbackend.repository.training;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.training.NaviFeedback;

public interface NaviFeedbackRepository extends JpaRepository<NaviFeedback, UUID> {
    List<NaviFeedback> findAllByOrderByCreatedAtDesc(Limit limit);

    @Modifying
    @Query("delete from NaviFeedback f where f.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
