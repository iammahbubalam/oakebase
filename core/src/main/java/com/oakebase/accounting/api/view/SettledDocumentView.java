package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One match in force, seen from a payment (core plan 43, X3c): this much of the payment settled that document.
 *
 * @param allocationId  the match - what {@code SettlementService.unapply} takes
 * @param sourceDocType the settled document's type, as its module names it
 * @param sourceDocId   the settled document
 * @param amount        how much of the payment went to it
 * @param allocatedAt   when the match was made
 */
public record SettledDocumentView(UUID allocationId, String sourceDocType, UUID sourceDocId, BigDecimal amount,
                                  Instant allocatedAt) {
}
