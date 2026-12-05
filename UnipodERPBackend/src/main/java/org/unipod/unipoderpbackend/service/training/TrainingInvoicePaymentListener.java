package org.unipod.unipoderpbackend.service.training;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentVerifiedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.training.RegistrationStatus;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;

@Component
public class TrainingInvoicePaymentListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(TrainingInvoicePaymentListener.class);

    private final TrainingParticipantRepository participants;
    private final InvoiceRepository invoices;
    private final Clock clock;

    public TrainingInvoicePaymentListener(
            TrainingParticipantRepository participants,
            InvoiceRepository invoices,
            Clock clock) {
        this.participants = participants;
        this.invoices = invoices;
        this.clock = clock;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentVerified(InvoicePaymentVerifiedEvent event) {
        if (event.sourceType() != InvoiceSourceType.SESSION || event.sourceId() == null) {
            return;
        }
        var direct = participants.findByInvoiceId(event.invoiceId());
        if (direct.isPresent()) {
            confirmIfEligible(direct.get(), event, false);
            return;
        }
        findLegacyParticipant(event.sourceId()).ifPresent(registration -> confirmIfEligible(registration, event, true));
    }

    private void confirmIfEligible(
            org.unipod.unipoderpbackend.model.training.TrainingParticipant registration,
            InvoicePaymentVerifiedEvent event,
            boolean legacy) {
        if (!registration.getId().toString().equalsIgnoreCase(event.sourceId())
                || registration.getFee() <= 0) {
            return;
        }
        if (registration.getInvoiceId() != null
                && !registration.getInvoiceId().equals(event.invoiceId())) {
            LOGGER.warn(
                    "Verified invoice {} does not match training participant {} linked invoice {}; seat remains unchanged",
                    event.invoiceId(),
                    registration.getId(),
                    registration.getInvoiceId());
            return;
        }
        if (registration.getStatus() == RegistrationStatus.CANCELLED) {
            LOGGER.warn(
                    "Verified invoice {} belongs to cancelled training participant {}; seat remains cancelled",
                    event.invoiceId(),
                    registration.getId());
            return;
        }
        if (registration.getStatus() != RegistrationStatus.PENDING_PAYMENT) {
            return;
        }
        if (registration.getInvoiceId() == null) {
            if (legacy && hasAmbiguousLegacyInvoices(event.sourceId())) {
                LOGGER.warn(
                        "Verified invoice {} matches training participant {} with multiple legacy session invoices; seat remains pending",
                        event.invoiceId(),
                        registration.getId());
                return;
            }
            registration.attachInvoice(event.invoiceId());
        }
        registration.confirmPayment(clock.instant());
        participants.saveAndFlush(registration);
    }

    private boolean hasAmbiguousLegacyInvoices(String sourceId) {
        if (sourceId == null) {
            return false;
        }
        return invoices.findAllBySourceTypeAndSourceIdInOrderByCreatedAtDescIdDesc(
                InvoiceSourceType.SESSION, java.util.List.of(sourceId)).size() != 1;
    }

    private java.util.Optional<org.unipod.unipoderpbackend.model.training.TrainingParticipant> findLegacyParticipant(
            String sourceId) {
        if (sourceId == null) {
            return java.util.Optional.empty();
        }
        try {
            return participants.findById(java.util.UUID.fromString(sourceId));
        } catch (IllegalArgumentException malformedSourceId) {
            return java.util.Optional.empty();
        }
    }
}
