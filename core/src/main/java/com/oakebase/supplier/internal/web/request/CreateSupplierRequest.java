package com.oakebase.supplier.internal.web.request;

import com.oakebase.shared.Code;
import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateSupplierRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        SupplierKind supplierKind,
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

    public SupplierKind supplierKindOrDefault() {
        return supplierKind == null ? SupplierKind.COMPANY : supplierKind;
    }

    public boolean preferredOrDefault() {
        return Boolean.TRUE.equals(preferred);
    }
}
