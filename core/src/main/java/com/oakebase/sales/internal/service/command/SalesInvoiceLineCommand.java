package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param unitPrice the negotiated selling price — never validated against the referenced delivery
 *                    line's own cost (unlike {@code purchasing}'s cost-match check; see
 *                    {@code SalesInvoice}'s own javadoc for why there is nothing to compare it to). */
public record SalesInvoiceLineCommand(UUID deliveryLineId, BigDecimal quantity, BigDecimal unitPrice) {
}
