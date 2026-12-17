package org.unipod.unipoderpbackend.service.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentConfirmedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentProof;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentVerifiedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceReceipt;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoicePaymentProofRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoiceReceiptRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.storage.DocumentStorage;

/** Verifies that both payment-confirmation paths publish the single event media scheduling listens to. */
class InvoiceServicePaymentConfirmationTest {
    private static final Instant NOW = Instant.parse("2026-12-17T09:00:00Z");
    private static final UUID INVOICE_ID = UUID.randomUUID();
    private static final UUID PROOF_ID = UUID.randomUUID();
    private static final UUID MEDIA_REQUEST_ID = UUID.randomUUID();

    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoicePaymentProofRepository proofs = mock(InvoicePaymentProofRepository.class);
    private final InvoiceReceiptRepository receipts = mock(InvoiceReceiptRepository.class);
    private final ApiUserRepository users = mock(ApiUserRepository.class);
    private final DocumentStorage storage = mock(DocumentStorage.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AuditTrail auditTrail = mock(AuditTrail.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

    private final InvoiceService service = new InvoiceService(
            invoices, proofs, receipts, users, storage, notifications, auditTrail,
            Clock.fixed(NOW, ZoneOffset.UTC), mock(PlatformTransactionManager.class), events, 1_000_000L);

    @Test
    void verifyingProofPublishesConfirmationAsWellAsTheTrainingEvent() {
        Invoice invoice = awaitingCheck();
        when(invoices.findByIdForUpdate(INVOICE_ID)).thenReturn(Optional.of(invoice));
        when(proofs.findFirstByInvoiceIdOrderByUploadedAtDescIdDesc(INVOICE_ID))
                .thenReturn(Optional.of(proof()));

        service.verifyPayment(INVOICE_ID, PROOF_ID, "finance@test.local");

        assertTrue(hasEvent(InvoicePaymentVerifiedEvent.class));
        InvoicePaymentConfirmedEvent confirmed = event(InvoicePaymentConfirmedEvent.class);
        assertEquals(INVOICE_ID, confirmed.invoiceId());
        assertEquals(InvoiceSourceType.REQUEST, confirmed.sourceType());
        assertEquals(MEDIA_REQUEST_ID.toString(), confirmed.sourceId());
    }

    @Test
    void issuingReceiptPublishesTheSameConfirmationEvent() {
        Invoice invoice = awaitingCheck();
        invoice.paymentVerified(NOW);
        when(invoices.findByIdForUpdate(INVOICE_ID)).thenReturn(Optional.of(invoice));
        when(receipts.findByInvoiceId(INVOICE_ID)).thenReturn(Optional.empty());
        when(receipts.nextReceiptNumber()).thenReturn(5L);
        when(proofs.findFirstByInvoiceIdOrderByUploadedAtDescIdDesc(INVOICE_ID))
                .thenReturn(Optional.of(proof()));

        service.issueReceipt(INVOICE_ID, "finance@test.local");

        InvoicePaymentConfirmedEvent confirmed = event(InvoicePaymentConfirmedEvent.class);
        assertEquals(INVOICE_ID, confirmed.invoiceId());
        assertEquals(InvoiceSourceType.REQUEST, confirmed.sourceType());
        assertEquals(MEDIA_REQUEST_ID.toString(), confirmed.sourceId());
    }

    private InvoicePaymentConfirmedEvent event(Class<InvoicePaymentConfirmedEvent> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).publishEvent(captor.capture());
        return captor.getAllValues().stream()
                .filter(type::isInstance)
                .map(type::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + type.getSimpleName() + " was published"));
    }

    private boolean hasEvent(Class<?> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).publishEvent(captor.capture());
        return captor.getAllValues().stream().anyMatch(type::isInstance);
    }

    private static Invoice awaitingCheck() {
        Invoice invoice = new Invoice(
                INVOICE_ID, "INV-2026-001", "owner@example.test", null, "Multimedia",
                "Photography", 5_000L, InvoiceSourceType.REQUEST, MEDIA_REQUEST_ID.toString(),
                "finance@test.local", NOW.minusSeconds(3600));
        invoice.paymentProofUploaded(NOW.minusSeconds(60));
        return invoice;
    }

    private static InvoicePaymentProof proof() {
        return new InvoicePaymentProof(
                PROOF_ID, INVOICE_ID, "REF-1", 5_000L, LocalDate.of(2026, 12, 16),
                "proof-1", "application/pdf", 1024L, "proof.pdf", "owner@example.test", NOW.minusSeconds(60));
    }
}
