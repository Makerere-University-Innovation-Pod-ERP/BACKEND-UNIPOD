package org.unipod.unipoderpbackend.repository.operations;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.operations.MediaContract;

public interface MediaContractRepository extends JpaRepository<MediaContract, UUID> {
    List<MediaContract> findAllByOrderByEventDateDescCreatedAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select contract from MediaContract contract where contract.id = :id")
    Optional<MediaContract> findByIdForUpdate(@Param("id") UUID id);

    /** Signed or running contracts: the only ones whose milestones can still fall due. */
    @Query("""
            select contract.id from MediaContract contract
            where contract.status in ('SIGNED', 'IN_PROGRESS')
            order by contract.eventDate asc, contract.id asc
            """)
    List<UUID> findOpenIds(Limit limit);

    @Query(value = "select nextval('media_contract_code_seq')", nativeQuery = true)
    long nextCodeSeq();
}
