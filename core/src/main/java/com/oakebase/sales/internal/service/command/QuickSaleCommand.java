package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One call, one transaction: create → confirm → deliver (full quantity) → invoice, and — when
 * {@code amountPaidNow} is given and positive — a {@code CustomerReceipt} against the invoice just
 * created, all through the same services the staged flow uses (plan 14's own "Why": no parallel
 * "instant sale" document type).
 *
 * @param amountPaidNow {@code null} or non-positive means the sale is left unpaid, settled later by
 *                       an ordinary {@code CustomerReceipt} — same as any staged sale.
 * @param paymentMethod  required only when {@code amountPaidNow} is given.
 * @param newCustomer    set instead of {@code customerId} for a buyer named at the counter (plan 16).
 */
public record QuickSaleCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        NewCustomerCommand newCustomer, UUID sourceTemplateId,
        Instant occurredAt, String memo, List<QuickSaleLineCommand> lines,
        BigDecimal amountPaidNow, PaymentMethod paymentMethod, String reference) {
}
