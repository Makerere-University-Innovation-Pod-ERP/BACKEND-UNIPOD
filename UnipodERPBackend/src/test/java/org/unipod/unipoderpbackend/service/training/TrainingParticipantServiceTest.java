package org.unipod.unipoderpbackend.service.training;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.model.training.TrainingSession;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.MachineBookingEligibilityRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.operations.DepartmentAccess;

@ExtendWith(MockitoExtension.class)
class TrainingParticipantServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T06:00:00Z");
    private static final Instant START = NOW.plusSeconds(86400);

    @Mock
    private TrainingSessionRepository sessions;
    @Mock
    private TrainingParticipantRepository participants;
    @Mock
    private MachineBookingEligibilityRepository eligibilities;
    @Mock
    private AuditService audit;
    @Mock
    private InvoiceRepository invoices;
    @Mock
    private DepartmentAccess departmentAccess;

    private TrainingParticipantService service;

    @BeforeEach
    void createService() {
        service = new TrainingParticipantService(
                sessions,
                participants,
                eligibilities,
                audit,
                Clock.fixed(NOW, ZoneOffset.UTC),
                invoices,
                departmentAccess);
    }

    @Test
    void checksRegistrationStateBeforeLookingUpAnInvoice() {
        UUID sessionId = UUID.randomUUID();
        UUID participantId = UUID.randomUUID();
        TrainingParticipant alreadyConfirmed = participant(sessionId, participantId);
        alreadyConfirmed.confirmPayment(NOW);
        when(sessions.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session(sessionId)));
        when(participants.findActive(sessionId, participantId)).thenReturn(Optional.of(alreadyConfirmed));

        assertThrows(TrainingConflictException.class,
                () -> service.confirmPayment(sessionId, participantId, administrator()));

        verifyNoInteractions(invoices);
    }

    @Test
    void reconcilesAndConfirmsALegacyPaidInvoiceByItsParticipantSourceId() {
        UUID sessionId = UUID.randomUUID();
        UUID participantId = UUID.randomUUID();
        TrainingSession session = session(sessionId);
        TrainingParticipant participant = participant(sessionId, participantId);
        Invoice invoice = invoice("INV-TRAINING-1", participantId);
        invoice.paymentProofUploaded(NOW.plusSeconds(1));
        invoice.paymentVerified(NOW.plusSeconds(2));
        when(sessions.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(participants.findActive(sessionId, participantId)).thenReturn(Optional.of(participant));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                        InvoiceSourceType.SESSION, List.of(participantId.toString())))
                .thenReturn(List.of(invoice));
        when(participants.findActiveBySessionIds(List.of(sessionId))).thenReturn(List.of(participant));

        service.confirmPayment(sessionId, participantId, administrator());

        assertEquals(invoice.getId(), participant.getInvoiceId());
        assertEquals(org.unipod.unipoderpbackend.model.training.RegistrationStatus.CONFIRMED, participant.getStatus());
        verify(participants).saveAndFlush(participant);
    }

    @Test
    void refusesToConfirmALegacyInvoiceThatFinanceHasNotVerified() {
        UUID sessionId = UUID.randomUUID();
        UUID participantId = UUID.randomUUID();
        TrainingSession session = session(sessionId);
        TrainingParticipant participant = participant(sessionId, participantId);
        Invoice invoice = invoice("INV-TRAINING-UNPAID", participantId);
        invoice.paymentProofUploaded(NOW.plusSeconds(1));
        when(sessions.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(participants.findActive(sessionId, participantId)).thenReturn(Optional.of(participant));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                        InvoiceSourceType.SESSION, List.of(participantId.toString())))
                .thenReturn(List.of(invoice));

        assertThrows(TrainingConflictException.class,
                () -> service.confirmPayment(sessionId, participantId, administrator()));

        assertNull(participant.getInvoiceId());
        assertEquals(org.unipod.unipoderpbackend.model.training.RegistrationStatus.PENDING_PAYMENT,
                participant.getStatus());
        verify(participants, never()).saveAndFlush(participant);
    }

    @Test
    void refusesToConfirmWhenMultipleLegacySessionInvoicesMatchTheParticipant() {
        UUID sessionId = UUID.randomUUID();
        UUID participantId = UUID.randomUUID();
        TrainingSession session = session(sessionId);
        TrainingParticipant participant = participant(sessionId, participantId);
        when(sessions.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(participants.findActive(sessionId, participantId)).thenReturn(Optional.of(participant));
        when(invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                        InvoiceSourceType.SESSION, List.of(participantId.toString())))
                .thenReturn(List.of(
                        invoice("INV-TRAINING-LEGACY-1", participantId),
                        invoice("INV-TRAINING-LEGACY-2", participantId)));

        assertThrows(TrainingConflictException.class,
                () -> service.confirmPayment(sessionId, participantId, administrator()));

        assertNull(participant.getInvoiceId());
        assertEquals(org.unipod.unipoderpbackend.model.training.RegistrationStatus.PENDING_PAYMENT,
                participant.getStatus());
        verify(participants, never()).saveAndFlush(participant);
    }

    private static Invoice invoice(String number, UUID participantId) {
        return new Invoice(
                UUID.randomUUID(), number, "student@example.test", "Student", "Multimedia",
                "Training registration", 50_000, InvoiceSourceType.SESSION, participantId.toString(),
                "finance@example.test", NOW);
    }

    private static TrainingSession session(UUID id) {
        return new TrainingSession(
                id,
                UUID.randomUUID(),
                "Workshop",
                "Facilitator",
                START,
                START.plusSeconds(7200),
                5,
                "Studio",
                "",
                50_000,
                false,
                true,
                NOW);
    }

    private static TrainingParticipant participant(UUID sessionId, UUID id) {
        return new TrainingParticipant(
                id, sessionId, "Student", "R-1", "Engineering", "student@example.test", 50_000, NOW);
    }

    private static Actor administrator() {
        return new Actor("admin@example.test", ApiUserRole.ADMINISTRATOR, Set.of());
    }
}
