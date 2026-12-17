package org.unipod.unipoderpbackend.repository.operations;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.operations.MediaContractDocument;

public interface MediaContractDocumentRepository extends JpaRepository<MediaContractDocument, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select document from MediaContractDocument document where document.id = :id")
    Optional<MediaContractDocument> findByIdForUpdate(@Param("id") UUID id);
}
