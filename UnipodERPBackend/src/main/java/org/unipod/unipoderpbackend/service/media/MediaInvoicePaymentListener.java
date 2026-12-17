package org.unipod.unipoderpbackend.service.media;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentConfirmedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;

/**
 * Schedules media work once Finance confirms the payment for a quoted media request (A-BE6). The
 * listener runs after the invoice transaction commits, in its own transaction, so the scheduler sees
 * the confirmed invoice and any failure is isolated from the payment itself.
 */
@Component
public class MediaInvoicePaymentListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(MediaInvoicePaymentListener.class);

    private final MediaPaymentSchedulingService scheduling;

    public MediaInvoicePaymentListener(MediaPaymentSchedulingService scheduling) {
        this.scheduling = scheduling;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentConfirmed(InvoicePaymentConfirmedEvent event) {
        if (event == null || event.sourceType() != InvoiceSourceType.REQUEST || event.sourceId() == null) {
            return;
        }
        UUID requestId;
        try {
            requestId = UUID.fromString(event.sourceId());
        } catch (IllegalArgumentException ex) {
            LOGGER.debug("Invoice {} source {} is not a media request id", event.invoiceId(), event.sourceId());
            return;
        }
        scheduling.scheduleConfirmedRequest(requestId, event.invoiceId());
    }
}
