package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param unitPrice the negotiated selling price per base unit, or {@code null} to bill from the order
 *                    line's own quote (plan 15) — never validated against the referenced delivery
 *                    line's own cost (unlike {@code purchasing}'s cost-match check; see
 *                    {@code SalesInvoice}'s own javadoc for why there is nothing to compare it to). */
public record SalesInvoiceLineCommand(UUID deliveryLineId, BigDecimal quantity, BigDecimal unitPrice) {
}
