package org.unipod.unipoderpbackend.service.training;

import java.time.Clock;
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
        participants.findByInvoiceId(event.invoiceId()).ifPresent(participant -> {
            if (participant.getId().toString().equals(event.sourceId())
                    && participant.getFee() > 0
                    && participant.getStatus() == RegistrationStatus.PENDING_PAYMENT) {
                participant.confirmPayment(clock.instant());
                participants.saveAndFlush(participant);
            }
        });
    }
}
