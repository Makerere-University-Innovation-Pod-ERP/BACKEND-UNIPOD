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

    @Query(value = """
            select distinct on (p.invoice_id) p.*
            from invoice_payment_proofs p
            where p.invoice_id in (:invoiceIds)
            order by p.invoice_id, p.uploaded_at desc, p.id desc
            """, nativeQuery = true)
    List<InvoicePaymentProof> findLatestByInvoiceIds(@Param("invoiceIds") Collection<UUID> invoiceIds);
}