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
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;

@Component
public class TrainingInvoicePaymentListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(TrainingInvoicePaymentListener.class);

    private final TrainingParticipantRepository participants;
    private final Clock clock;

    public TrainingInvoicePaymentListener(TrainingParticipantRepository participants, Clock clock) {
        this.participants = participants;
        this.clock = clock;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentVerified(InvoicePaymentVerifiedEvent event) {
        if (event.sourceType() != InvoiceSourceType.SESSION || event.sourceId() == null) {
            return;
        }
        var participant = participants.findByInvoiceId(event.invoiceId())
                .or(() -> findLegacyParticipant(event.sourceId()));
        participant.ifPresent(registration -> {
            if (!registration.getId().toString().equalsIgnoreCase(event.sourceId())
                    || registration.getFee() <= 0
                    || (registration.getInvoiceId() != null
                            && !registration.getInvoiceId().equals(event.invoiceId()))) {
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
                registration.attachInvoice(event.invoiceId());
            }
            registration.confirmPayment(clock.instant());
            participants.saveAndFlush(registration);
        });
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
