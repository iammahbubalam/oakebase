package com.oakebase.customer.internal.service.command;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.PriceCategory;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code code}, {@code organizationId}, {@code stage} and {@code convertedAt} are absent: the
 * first two are immutable once set, the last two are reachable only through the stage-transition
 * commands (`qualify`/`convert`/`deactivate`/`reactivate`), never a field assignment.
 */
public record UpdateCustomerCommand(
        String name,
        String legalName,
        String bin,
        CustomerSource source,
        String externalReference,
        String category,
        String phone,
        PriceCategory priceCategory,
        UUID assignedTo,
        BigDecimal creditLimit,
        Integer paymentTermsDays,
        String notes) {
}
