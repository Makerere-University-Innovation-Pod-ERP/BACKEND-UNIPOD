package org.unipod.unipoderpbackend.service.media;

import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.finance.InvoiceStatus;
import org.unipod.unipoderpbackend.model.operations.DepartmentOrder;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;

@Service
public class MediaPaymentStatusResolver {
    private final InvoiceRepository invoices;
    private final DepartmentOrderRepository orders;

    public MediaPaymentStatusResolver(InvoiceRepository invoices, DepartmentOrderRepository orders) {
        this.invoices = invoices;
        this.orders = orders;
    }

    public String status(MediaRequest request) {
        return linkedInvoice(request)
                .map(invoice -> switch (invoice.getStatus()) {
                    case WAITING_FOR_PROOF -> "AWAITING_PROOF";
                    case WAITING_FOR_CHECK -> "PROOF_SUBMITTED";
                    case PAID, RECEIPTED -> "CONFIRMED";
                })
                .orElse("NOT_REQUESTED");
    }

    public boolean isConfirmed(MediaRequest request) {
        return linkedInvoice(request)
                .map(invoice -> invoice.getStatus() == InvoiceStatus.PAID
                        || invoice.getStatus() == InvoiceStatus.RECEIPTED)
                .orElse(false);
    }

    private Optional<Invoice> linkedInvoice(MediaRequest request) {
        if (request.getDepartmentOrderId() != null) {
            Optional<Invoice> orderInvoice = orders.findById(request.getDepartmentOrderId())
                    .map(DepartmentOrder::getInvoiceId)
                    .filter(Objects::nonNull)
                    .flatMap(invoices::findById);
            if (orderInvoice.isPresent()) {
                return orderInvoice;
            }
        }
        return invoices.findFirstBySourceTypeAndSourceIdOrderByCreatedAtDesc(
                InvoiceSourceType.REQUEST, request.getId().toString());
    }
}
