package com.oakebase.sales.internal.persistence;

import java.util.UUID;

/**
 * What {@code SalesInvoiceService} must know about a delivery before billing its lines: whose it
 * is, where it shipped from (for the warehouse-scoped {@code SELL} check), and whether it is a
 * reversal mirror ({@code reversalOfId} non-null). One row per delivery, read in one query for the
 * whole invoice (module-auditor, seventh pass: this was four single-row queries per line).
 */
public record DeliveryBillingFacts(UUID id, UUID customerId, UUID warehouseId, UUID reversalOfId) {
}
