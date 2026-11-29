package org.unipod.unipoderpbackend.repository.finance;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentProof;

public interface InvoicePaymentProofRepository extends JpaRepository<InvoicePaymentProof, UUID> {
    Optional<InvoicePaymentProof> findFirstByInvoiceIdOrderByUploadedAtDescIdDesc(UUID invoiceId);

    Optional<InvoicePaymentProof> findByIdAndInvoiceId(UUID id, UUID invoiceId);

    @Query("""
            select p from InvoicePaymentProof p
            where p.invoiceId in :invoiceIds
              and p.uploadedAt = (
                select max(p2.uploadedAt) from InvoicePaymentProof p2 where p2.invoiceId = p.invoiceId
              )
              and p.id = (
                select max(p3.id) from InvoicePaymentProof p3
                where p3.invoiceId = p.invoiceId and p3.uploadedAt = p.uploadedAt
              )
            """)
    List<InvoicePaymentProof> findLatestByInvoiceIds(@Param("invoiceIds") Collection<UUID> invoiceIds);
}
