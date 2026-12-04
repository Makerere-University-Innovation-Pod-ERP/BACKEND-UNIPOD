package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentVerifiedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.training.RegistrationStatus;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;

@ExtendWith(MockitoExtension.class)
class TrainingInvoicePaymentListenerTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    @Mock
    private TrainingParticipantRepository participants;

    @Test
    void financeVerifiedSessionInvoiceConfirmsOnlyItsLinkedParticipant() {
        UUID invoiceId = UUID.randomUUID();
        TrainingParticipant participant = new TrainingParticipant(
                UUID.randomUUID(), UUID.randomUUID(), "Amina", "R-1", "Engineering",
                "amina@example.test", AccountKind.STUDENT, 50_000, NOW);
        when(participants.findByInvoiceId(invoiceId)).thenReturn(Optional.of(participant));

        TrainingInvoicePaymentListener listener = new TrainingInvoicePaymentListener(
                participants, Clock.fixed(NOW, ZoneOffset.UTC));
        listener.onPaymentVerified(new InvoicePaymentVerifiedEvent(
                invoiceId, InvoiceSourceType.SESSION, participant.getId().toString()));

        assertEquals(RegistrationStatus.CONFIRMED, participant.getStatus());
        verify(participants).saveAndFlush(participant);
    }

    @Test
    void nonSessionInvoiceDoesNotConfirmTrainingParticipants() {
        UUID invoiceId = UUID.randomUUID();

        TrainingInvoicePaymentListener listener = new TrainingInvoicePaymentListener(
                participants, Clock.fixed(NOW, ZoneOffset.UTC));
        listener.onPaymentVerified(new InvoicePaymentVerifiedEvent(
                invoiceId, InvoiceSourceType.REQUEST, UUID.randomUUID().toString()));

        org.mockito.Mockito.verifyNoInteractions(participants);
    }
}
