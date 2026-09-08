package com.oakebase.customer.internal.web.request;

import com.oakebase.customer.api.type.CustomerSource;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code code}, {@code organizationId}, {@code stage} and {@code convertedAt} are absent — see
 * {@code UpdateCustomerCommand}'s javadoc.
 */
public record UpdateCustomerRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @Size(max = 20) String bin,
        CustomerSource source,
        @Size(max = 100) String externalReference,
        @Size(max = 50) String category,
        UUID assignedTo,
        @PositiveOrZero BigDecimal creditLimit,
        @PositiveOrZero Integer paymentTermsDays,
        String notes) {

    public CustomerSource sourceOrDefault() {
        return source == null ? CustomerSource.MANUAL : source;
    }
}
