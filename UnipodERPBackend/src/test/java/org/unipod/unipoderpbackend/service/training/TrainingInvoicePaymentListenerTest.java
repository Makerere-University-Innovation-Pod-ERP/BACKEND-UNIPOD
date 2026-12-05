package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentVerifiedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.training.RegistrationStatus;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;

@ExtendWith(MockitoExtension.class)
class TrainingInvoicePaymentListenerTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    @Mock
    private TrainingParticipantRepository participants;

    @Mock
    private InvoiceRepository invoices;

    @Test
    void financeVerifiedSessionInvoiceConfirmsOnlyItsLinkedParticipant() {
        UUID invoiceId = UUID.randomUUID();
        TrainingParticipant participant = participant("R-1", "Amina");
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.of(participant));

        listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));

        assertEquals(RegistrationStatus.CONFIRMED, participant.getStatus());
        verify(participants).saveAndFlush(participant);
    }

    @Test
    void nonSessionInvoiceDoesNotConfirmTrainingParticipants() {
        UUID invoiceId = UUID.randomUUID();

        listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                invoiceId, InvoiceSourceType.REQUEST, UUID.randomUUID().toString()));

        verifyNoInteractions(participants, invoices);
    }

    @Test
    void aVerifiedInvoiceForACancelledParticipantWarnsButDoesNotRestoreTheSeat() {
        UUID invoiceId = UUID.randomUUID();
        TrainingParticipant participant = participant("R-2", "Amina");
        participant.cancel(NOW.plusSeconds(5));
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.of(participant));
        ListAppender<ILoggingEvent> appender = attachAppender();

        try {
            listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                    invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));
        } finally {
            detachAppender(appender);
        }

        assertEquals(RegistrationStatus.CANCELLED, participant.getStatus());
        verify(participants, never()).saveAndFlush(participant);
        assertWarning(appender, "belongs to cancelled training participant", invoiceId.toString());
    }

    @Test
    void aVerifiedInvoiceCanReconcileALegacyParticipantWithoutAnInvoiceLink() {
        UUID invoiceId = UUID.randomUUID();
        TrainingParticipant participant = participant("R-3", "Amina");
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.empty());
        when(participants.findById(participant.getId())).thenReturn(Optional.of(participant));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                        InvoiceSourceType.SESSION, List.of(participant.getId().toString())))
                .thenReturn(List.of(mock(Invoice.class)));

        listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));

        assertEquals(invoiceId, participant.getInvoiceId());
        assertEquals(RegistrationStatus.CONFIRMED, participant.getStatus());
        verify(participants).saveAndFlush(participant);
    }

    @Test
    void aVerifiedInvoiceForADifferentLinkedInvoiceWarnsAndLeavesTheSeatUnchanged() {
        UUID invoiceId = UUID.randomUUID();
        UUID linkedInvoiceId = UUID.randomUUID();
        TrainingParticipant participant = participant("R-4", "Amina");
        participant.attachInvoice(linkedInvoiceId);
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.empty());
        when(participants.findById(participant.getId())).thenReturn(Optional.of(participant));
        ListAppender<ILoggingEvent> appender = attachAppender();

        try {
            listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                    invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));
        } finally {
            detachAppender(appender);
        }

        assertEquals(linkedInvoiceId, participant.getInvoiceId());
        assertEquals(RegistrationStatus.PENDING_PAYMENT, participant.getStatus());
        verify(participants, never()).saveAndFlush(participant);
        verifyNoInteractions(invoices);
        assertWarning(
                appender, "does not match training participant", invoiceId.toString(), linkedInvoiceId.toString());
    }

    @Test
    void aVerifiedInvoiceForAmbiguousLegacyInvoicesWarnsAndLeavesTheSeatPending() {
        UUID invoiceId = UUID.randomUUID();
        TrainingParticipant participant = participant("R-5", "Amina");
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.empty());
        when(participants.findById(participant.getId())).thenReturn(Optional.of(participant));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                        InvoiceSourceType.SESSION, List.of(participant.getId().toString())))
                .thenReturn(List.of(mock(Invoice.class), mock(Invoice.class)));
        ListAppender<ILoggingEvent> appender = attachAppender();

        try {
            listener().onPaymentVerified(new InvoicePaymentVerifiedEvent(
                    invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));
        } finally {
            detachAppender(appender);
        }

        assertNull(participant.getInvoiceId());
        assertEquals(RegistrationStatus.PENDING_PAYMENT, participant.getStatus());
        verify(participants, never()).saveAndFlush(participant);
        assertWarning(
                appender, "multiple legacy session invoices", invoiceId.toString(),
                participant.getId().toString());
    }

    private TrainingInvoicePaymentListener listener() {
        return new TrainingInvoicePaymentListener(participants, invoices, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TrainingParticipant participant(String regNumber, String name) {
        return new TrainingParticipant(
                UUID.randomUUID(), UUID.randomUUID(), name, regNumber, "Engineering",
                "amina@example.test", AccountKind.STUDENT, 50_000, NOW);
    }

    private static ListAppender<ILoggingEvent> attachAppender() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger().addAppender(appender);
        return appender;
    }

    private static void detachAppender(ListAppender<ILoggingEvent> appender) {
        logger().detachAppender(appender);
        appender.stop();
    }

    private static Logger logger() {
        return (Logger) LoggerFactory.getLogger(TrainingInvoicePaymentListener.class);
    }

    private static void assertWarning(ListAppender<ILoggingEvent> appender, String... fragments) {
        assertTrue(appender.list.stream().anyMatch(event -> {
            if (event.getLevel() != Level.WARN) {
                return false;
            }
            String message = event.getFormattedMessage();
            for (String fragment : fragments) {
                if (!message.contains(fragment)) {
                    return false;
                }
            }
            return true;
        }), () -> "Expected a warning containing " + List.of(fragments)
                + " but got " + appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
    }
}
