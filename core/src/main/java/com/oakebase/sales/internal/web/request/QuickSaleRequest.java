package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.sales.internal.service.command.QuickSaleCommand;
import com.oakebase.sales.internal.service.command.QuickSaleLineCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param customerId    the buyer, by id — or omit it and send {@code newCustomer} (plan 16)
 *  @param newCustomer   a buyer named at the counter: used if the phone number is already a
 *                        customer's, otherwise registered with the sale. Exactly one of the two.
 *  @param amountPaidNow omit, or send zero, to leave the sale unpaid — settled later by an ordinary
 *                        {@code CustomerReceipt}. {@code paymentMethod} is required when this is
 *                        given and positive. */
public record QuickSaleRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID warehouseId,
        UUID customerId,
        @Valid NewCustomerRequest newCustomer,
        UUID sourceTemplateId,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = DocumentLimits.MAX_LINES) @Valid List<QuickSaleLineItemRequest> lines,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal amountPaidNow,
        PaymentMethod paymentMethod,
        @Size(max = 100) String reference) {

    public QuickSaleCommand toCommand() {
        List<QuickSaleLineCommand> lineCommands = lines.stream()
                .map(line -> new QuickSaleLineCommand(line.productId(), line.uomId(), line.quantity(),
                        line.unitPrice()))
                .toList();
        return new QuickSaleCommand(organizationId, branchId, warehouseId, customerId,
                newCustomer == null ? null : newCustomer.toCommand(), sourceTemplateId, occurredAt, memo, lineCommands, amountPaidNow, paymentMethod,
                reference);
    }
}
