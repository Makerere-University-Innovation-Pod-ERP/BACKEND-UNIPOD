package org.unipod.unipoderpbackend.service.media;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.model.finance.InvoicePaymentConfirmedEvent;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;

class MediaInvoicePaymentListenerTest {
    private static final UUID INVOICE_ID = UUID.randomUUID();
    private static final UUID REQUEST_ID = UUID.randomUUID();

    private final MediaPaymentSchedulingService scheduling = mock(MediaPaymentSchedulingService.class);
    private final MediaInvoicePaymentListener listener = new MediaInvoicePaymentListener(scheduling);

    @Test
    void schedulesTheMediaRequestNamedByARequestInvoice() {
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(
                INVOICE_ID, InvoiceSourceType.REQUEST, REQUEST_ID.toString()));

        verify(scheduling).scheduleConfirmedRequest(REQUEST_ID, INVOICE_ID);
    }

    @Test
    void ignoresInvoicesFromOtherDomains() {
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(
                INVOICE_ID, InvoiceSourceType.SESSION, REQUEST_ID.toString()));
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(
                INVOICE_ID, InvoiceSourceType.BOOKING, REQUEST_ID.toString()));
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(
                INVOICE_ID, InvoiceSourceType.JOB, REQUEST_ID.toString()));

        verify(scheduling, never()).scheduleConfirmedRequest(any(), any());
    }

    @Test
    void ignoresRequestInvoicesWhoseSourceIsNotAMediaRequestId() {
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(INVOICE_ID, InvoiceSourceType.REQUEST, null));
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(INVOICE_ID, InvoiceSourceType.REQUEST, "ORDER-7"));
        listener.onPaymentConfirmed(new InvoicePaymentConfirmedEvent(INVOICE_ID, InvoiceSourceType.REQUEST, ""));

        verify(scheduling, never()).scheduleConfirmedRequest(any(), any());
    }
}
