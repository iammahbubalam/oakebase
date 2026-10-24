package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.internal.service.command.RecordSupplierInvoiceCommand;
import com.oakebase.purchasing.internal.service.command.SupplierInvoiceLineCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param dueDate       omit to derive it from the supplier's own payment terms
 * @param paymentTermId optional: an active payment term of this organization, to split the invoice into instalments; not together
 *                      with {@code dueDate}
 */
public record RecordSupplierInvoiceRequest(
        @NotNull UUID organizationId,
        @NotNull UUID supplierId,
        @NotBlank @Size(max = 50) String supplierInvoiceNo,
        @NotNull LocalDate invoiceDate,
        LocalDate dueDate,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty List<@Valid SupplierInvoiceLineItemRequest> lines,
        UUID paymentTermId) {

    public RecordSupplierInvoiceCommand toCommand() {
        List<SupplierInvoiceLineCommand> lineCommands = lines.stream()
                .map(line -> new SupplierInvoiceLineCommand(line.goodsReceiptLineId(),
                        line.quantity(), line.unitCost(), line.taxCodeId()))
                .toList();
        return new RecordSupplierInvoiceCommand(organizationId, supplierId,
                supplierInvoiceNo, invoiceDate, dueDate, occurredAt, memo, lineCommands, paymentTermId);
    }
}
