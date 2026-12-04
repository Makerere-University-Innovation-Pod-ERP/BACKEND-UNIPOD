package org.unipod.unipoderpbackend.model.finance;

import java.util.UUID;

public record InvoicePaymentVerifiedEvent(
        UUID invoiceId,
        InvoiceSourceType sourceType,
        String sourceId
) {
}
