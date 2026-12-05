package org.unipod.unipoderpbackend.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentProof;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.repository.finance.InvoicePaymentProofRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentOrderRepository;

class MediaPaymentStatusResolverTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoicePaymentProofRepository proofs = mock(InvoicePaymentProofRepository.class);
    private final DepartmentOrderRepository orders = mock(DepartmentOrderRepository.class);
    private final MediaPaymentStatusResolver resolver =
            new MediaPaymentStatusResolver(invoices, proofs, orders);

    @Test
    void reportsTheLatestRejectedProofAsRejected() {
        UUID invoiceId = UUID.randomUUID();
        MediaRequest request = request(invoiceId);
        Invoice invoice = invoice(invoiceId, request.getId().toString());
        InvoicePaymentProof proof = new InvoicePaymentProof(
                UUID.randomUUID(), invoiceId, "REF-1", 100, LocalDate.now(),
                "proof.pdf", "application/pdf", 10, "proof.pdf", "owner@example.test", NOW);
        proof.reject("finance@example.test", "Not verified", NOW);
        when(invoices.findAllById(Set.of(invoiceId))).thenReturn(List.of(invoice));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                InvoiceSourceType.REQUEST, Set.of(request.getId().toString()))).thenReturn(List.of(invoice));
        when(proofs.findLatestByInvoiceIds(anyCollection())).thenReturn(List.of(proof));

        assertEquals("REJECTED", resolver.status(request));
    }

    @Test
    void resolvesManyCardsWithBatchedInvoiceAndProofLookups() {
        UUID firstInvoiceId = UUID.randomUUID();
        UUID secondInvoiceId = UUID.randomUUID();
        MediaRequest first = request(firstInvoiceId);
        MediaRequest second = request(secondInvoiceId);
        Invoice firstInvoice = invoice(firstInvoiceId, first.getId().toString());
        Invoice secondInvoice = invoice(secondInvoiceId, second.getId().toString());
        when(invoices.findAllById(anyCollection())).thenReturn(List.of(firstInvoice, secondInvoice));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                org.mockito.ArgumentMatchers.eq(InvoiceSourceType.REQUEST), anyCollection()))
                .thenReturn(List.of(firstInvoice, secondInvoice));
        when(proofs.findLatestByInvoiceIds(anyCollection())).thenReturn(List.of());

        var statuses = resolver.statuses(List.of(first, second));

        assertEquals("AWAITING_PROOF", statuses.get(first.getId()));
        assertEquals("AWAITING_PROOF", statuses.get(second.getId()));
        verify(invoices).findAllById(anyCollection());
        verify(invoices).findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                org.mockito.ArgumentMatchers.eq(InvoiceSourceType.REQUEST), anyCollection());
        verify(proofs).findLatestByInvoiceIds(anyCollection());
    }

    @Test
    void sourceLinkedInvoiceFallbackUsesDeterministicCreatedAtAndIdOrdering() {
        MediaRequest request = new MediaRequest(
                UUID.randomUUID(), "MRQ-2026-000001", null, null, "owner@example.test", "Photography", NOW);
        Invoice invoice = invoice(UUID.randomUUID(), request.getId().toString());
        when(invoices.findAllById(anyCollection())).thenReturn(List.of());
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                eq(InvoiceSourceType.REQUEST), eq(Set.of(request.getId().toString()))))
                .thenReturn(List.of(invoice));
        when(proofs.findLatestByInvoiceIds(anyCollection())).thenReturn(List.of());

        assertEquals("AWAITING_PROOF", resolver.status(request));

        verify(invoices).findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                eq(InvoiceSourceType.REQUEST), eq(Set.of(request.getId().toString())));
    }

    @Test
    void schedulingFallbackUsesLatestInvoiceWithAnIdTieBreak() {
        MediaRequest request = new MediaRequest(
                UUID.randomUUID(), "MRQ-2026-000001", null, null, "owner@example.test", "Photography", NOW);
        Invoice invoice = invoice(UUID.randomUUID(), request.getId().toString());
        when(invoices.findFirstBySourceTypeAndSourceIdOrderByCreatedAtDescIdDesc(
                InvoiceSourceType.REQUEST, request.getId().toString())).thenReturn(java.util.Optional.of(invoice));

        assertFalse(resolver.isConfirmed(request));

        verify(invoices).findFirstBySourceTypeAndSourceIdOrderByCreatedAtDescIdDesc(
                InvoiceSourceType.REQUEST, request.getId().toString());
    }

    private static MediaRequest request(UUID invoiceId) {
        MediaRequest request = new MediaRequest(
                UUID.randomUUID(), "MRQ-2026-000001", null, null, "owner@example.test", "Photography", NOW);
        request.quote(UUID.randomUUID(), 100, invoiceId, NOW);
        return request;
    }

    private static Invoice invoice(UUID id, String sourceId) {
        return new Invoice(id, "INV-2026-0001", "owner@example.test", "Owner",
                "MULTIMEDIA", "Photography", 100, InvoiceSourceType.REQUEST,
                sourceId, "finance@example.test", NOW);
    }
}
