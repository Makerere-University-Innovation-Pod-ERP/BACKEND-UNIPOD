package org.unipod.unipoderpbackend.model.finance;

import java.util.UUID;

/**
 * Published once Finance confirms an invoice, whether by verifying a payment proof or by issuing a
 * receipt. Keeping a single confirmation event lets downstream modules react to either path without
 * duplicating their own verify/receipt checks (A-BE6).
 */
public record InvoicePaymentConfirmedEvent(
        UUID invoiceId,
        InvoiceSourceType sourceType,
        String sourceId) {
}
