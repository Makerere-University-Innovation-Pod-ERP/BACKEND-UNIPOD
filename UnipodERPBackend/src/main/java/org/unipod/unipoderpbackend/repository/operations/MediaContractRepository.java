package org.unipod.unipoderpbackend.repository.operations;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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

    @Query(value = "select nextval('media_contract_code_seq')", nativeQuery = true)
    long nextCodeSeq();
}
