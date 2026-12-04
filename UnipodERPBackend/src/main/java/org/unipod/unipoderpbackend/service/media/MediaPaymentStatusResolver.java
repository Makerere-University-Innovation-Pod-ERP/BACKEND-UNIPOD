package org.unipod.unipoderpbackend.service.media;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentProof;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.finance.InvoiceStatus;
import org.unipod.unipoderpbackend.model.finance.PaymentProofStatus;
import org.unipod.unipoderpbackend.model.operations.DepartmentOrder;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.repository.finance.InvoicePaymentProofRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;

@Service
public class MediaPaymentStatusResolver {
    private final InvoiceRepository invoices;
    private final InvoicePaymentProofRepository proofs;
    private final DepartmentOrderRepository orders;

    public MediaPaymentStatusResolver(
            InvoiceRepository invoices,
            InvoicePaymentProofRepository proofs,
            DepartmentOrderRepository orders) {
        this.invoices = invoices;
        this.proofs = proofs;
        this.orders = orders;
    }

    public String status(MediaRequest request) {
        return statuses(List.of(request)).get(request.getId());
    }

    /** Resolves a board in a fixed number of queries instead of looking up payment state per card. */
    public Map<UUID, String> statuses(Collection<MediaRequest> requests) {
        Map<UUID, String> statuses = new LinkedHashMap<>();
        Set<UUID> invoiceIds = new LinkedHashSet<>();
        Set<UUID> orderIds = new LinkedHashSet<>();
        Set<String> sourceIds = new LinkedHashSet<>();
        Map<UUID, MediaRequest> requestsById = new LinkedHashMap<>();

        for (MediaRequest request : requests) {
            requestsById.put(request.getId(), request);
            if (request.isPaymentExempt()) {
                statuses.put(request.getId(), "FREE");
                continue;
            }
            if (request.getInvoiceId() != null) {
                invoiceIds.add(request.getInvoiceId());
            }
            if (request.getDepartmentOrderId() != null) {
                orderIds.add(request.getDepartmentOrderId());
            }
            sourceIds.add(request.getId().toString());
        }

        Map<UUID, UUID> invoiceIdByOrderId = new HashMap<>();
        if (!orderIds.isEmpty()) {
            for (DepartmentOrder order : orders.findAllById(orderIds)) {
                if (order.getInvoiceId() != null) {
                    invoiceIdByOrderId.put(order.getId(), order.getInvoiceId());
                    invoiceIds.add(order.getInvoiceId());
                }
            }
        }

        Map<UUID, Invoice> invoiceById = invoices.findAllById(invoiceIds).stream()
                .collect(Collectors.toMap(Invoice::getId, Function.identity()));
        Map<String, Invoice> invoiceBySource = new HashMap<>();
        if (!sourceIds.isEmpty()) {
            for (Invoice invoice : invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                    InvoiceSourceType.REQUEST, sourceIds)) {
                invoiceBySource.putIfAbsent(invoice.getSourceId(), invoice);
            }
        }

        Map<UUID, Invoice> invoiceByRequestId = new HashMap<>();
        for (MediaRequest request : requestsById.values()) {
            if (request.isPaymentExempt()) {
                continue;
            }
            Invoice invoice = request.getInvoiceId() == null ? null : invoiceById.get(request.getInvoiceId());
            if (invoice == null && request.getDepartmentOrderId() != null) {
                UUID orderInvoiceId = invoiceIdByOrderId.get(request.getDepartmentOrderId());
                invoice = orderInvoiceId == null ? null : invoiceById.get(orderInvoiceId);
            }
            if (invoice == null) {
                invoice = invoiceBySource.get(request.getId().toString());
            }
            if (invoice != null) {
                invoiceByRequestId.put(request.getId(), invoice);
                invoiceIds.add(invoice.getId());
            }
        }

        Map<UUID, PaymentProofStatus> latestProofStatus = new HashMap<>();
        if (!invoiceIds.isEmpty()) {
            for (InvoicePaymentProof proof : proofs.findLatestByInvoiceIds(invoiceIds)) {
                latestProofStatus.put(proof.getInvoiceId(), proof.getStatus());
            }
        }
        for (MediaRequest request : requestsById.values()) {
            if (statuses.containsKey(request.getId())) {
                continue;
            }
            Invoice invoice = invoiceByRequestId.get(request.getId());
            statuses.put(request.getId(), invoice == null
                    ? "NOT_REQUESTED"
                    : status(invoice, latestProofStatus.get(invoice.getId())));
        }
        return statuses;
    }

    public boolean isConfirmed(MediaRequest request) {
        if (request.isPaymentExempt()) {
            return true;
        }
        return linkedInvoice(request)
                .map(invoice -> invoice.getStatus() == InvoiceStatus.PAID
                        || invoice.getStatus() == InvoiceStatus.RECEIPTED)
                .orElse(false);
    }

    private Optional<Invoice> linkedInvoice(MediaRequest request) {
        if (request.getInvoiceId() != null) {
            Optional<Invoice> linked = invoices.findById(request.getInvoiceId());
            if (linked.isPresent()) {
                return linked;
            }
        }
        if (request.getDepartmentOrderId() != null) {
            Optional<Invoice> orderInvoice = orders.findById(request.getDepartmentOrderId())
                    .map(DepartmentOrder::getInvoiceId)
                    .filter(Objects::nonNull)
                    .flatMap(invoices::findById);
            if (orderInvoice.isPresent()) {
                return orderInvoice;
            }
        }
        return invoices.findFirstBySourceTypeAndSourceIdOrderByCreatedAtDescIdDesc(
                InvoiceSourceType.REQUEST, request.getId().toString());
    }

    private static String status(Invoice invoice, PaymentProofStatus latestProofStatus) {
        return switch (invoice.getStatus()) {
            case WAITING_FOR_PROOF -> latestProofStatus == PaymentProofStatus.REJECTED
                    ? "REJECTED"
                    : "AWAITING_PROOF";
            case WAITING_FOR_CHECK -> "PROOF_SUBMITTED";
            case PAID, RECEIPTED -> "CONFIRMED";
        };
    }
}
