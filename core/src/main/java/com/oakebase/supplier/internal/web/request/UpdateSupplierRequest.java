package com.oakebase.supplier.internal.web.request;

import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * {@code code} and {@code organizationId} are absent: immutable once set, per
 * {@code LifecycleEntity}.
 *
 * <p>{@code supplierKind} is {@code @NotNull} here, unlike {@link CreateSupplierRequest} where it
 * may be omitted and defaults to {@code COMPANY}. A create with no opinion on kind defaulting is
 * reasonable; a PUT silently defaulting it would mean any partial update that forgot to repeat
 * {@code supplierKind} quietly reclassified an {@code INDIVIDUAL} supplier — a real farmer — as a
 * {@code COMPANY}. Found by the definition-of-done audit, 2026-09-08: measured end to end, a PUT
 * naming only {@code name} reset a stored {@code INDIVIDUAL} to {@code COMPANY} and nulled
 * {@code nationalId}/{@code category}/the settlement fields along with it. Requiring the caller to
 * state it explicitly on every full-replace PUT is the fix; the caller already has the current
 * value from the preceding {@code GET}.
 */
public record UpdateSupplierRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @NotNull SupplierKind supplierKind,
        @Size(max = 30) String nationalId,
        @Size(max = 20) String bin,
        @Size(max = 20) String tin,
        @Size(max = 50) String tradeLicenseNo,
        @Size(max = 50) String category,
        @PositiveOrZero Integer paymentTermsDays,
        @PositiveOrZero Integer leadTimeDays,
        Boolean preferred,
        PreferredPaymentMethod preferredPaymentMethod,
        @Size(max = 200) String bankName,
        @Size(max = 200) String bankBranch,
        @Size(max = 50) String bankAccountNumber,
        @Size(max = 20) String bankRoutingNumber,
        MobileBankingProvider mobileBankingProvider,
        @Size(max = 20) String mobileBankingNumber,
        @Size(max = 200) String website,
        String notes) {

    public boolean preferredOrDefault() {
        return Boolean.TRUE.equals(preferred);
    }
}
