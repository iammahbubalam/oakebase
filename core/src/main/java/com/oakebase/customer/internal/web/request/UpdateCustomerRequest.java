package com.oakebase.customer.internal.web.request;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.PriceCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code code}, {@code organizationId}, {@code stage} and {@code convertedAt} are absent — see
 * {@code UpdateCustomerCommand}'s javadoc.
 *
 * <p>{@code source} is {@code @NotNull} here, unlike {@link CreateCustomerRequest} where it may be
 * omitted and defaults to {@code MANUAL}. {@code source} plus {@code externalReference} are the
 * idempotent-upsert key a future e-commerce sync depends on (plan 07's "Why") — a PUT that silently
 * defaulted an omitted {@code source} back to {@code MANUAL} would rewrite an {@code ECOMMERCE}
 * customer's provenance on any ordinary edit that forgot to repeat it, and the next sync run would
 * no longer match the row and would create a duplicate customer. Found by the definition-of-done
 * audit, 2026-09-08, same defect class as {@code UpdateSupplierRequest.supplierKind} — measured
 * end to end: a PUT naming only {@code name} reset a stored {@code ECOMMERCE} customer's source to
 * {@code MANUAL} and nulled its {@code externalReference} along with it.
 */
public record UpdateCustomerRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @Size(max = 20) String bin,
        @NotNull CustomerSource source,
        @Size(max = 100) String externalReference,
        @Size(max = 50) String category,
        @Size(max = 30) String phone,
        PriceCategory priceCategory,
        UUID assignedTo,
        @PositiveOrZero BigDecimal creditLimit,
        @PositiveOrZero Integer paymentTermsDays,
        String notes) {
}
