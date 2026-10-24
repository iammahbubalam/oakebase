package com.oakebase.sales.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bill delivered goods. {@code paymentTermId} (optional) says how the invoice falls due - a split into instalments; without
 * it the customer's own net days apply, and without those no due date (core plan 43, X3e).
 */
public record RecordSalesInvoiceCommand(
        UUID organizationId, UUID locationId, UUID customerId, Instant occurredAt, String memo,
        List<SalesInvoiceLineCommand> lines, UUID paymentTermId) {

    /** An invoice with no payment term named - a quick sale, which is paid at the counter. */
    public RecordSalesInvoiceCommand(UUID organizationId, UUID locationId, UUID customerId, Instant occurredAt, String memo,
                                     List<SalesInvoiceLineCommand> lines) {
        this(organizationId, locationId, customerId, occurredAt, memo, lines, null);
    }
}
