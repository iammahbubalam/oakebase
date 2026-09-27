package com.oakebase.supplier.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;

import java.util.UUID;

public record SupplierView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        @Nullable String legalName,
        SupplierKind supplierKind,
        @Nullable String nationalId,
        @Nullable String bin,
        @Nullable String tin,
        @Nullable String tradeLicenseNo,
        @Nullable String category,
        @Nullable Integer paymentTermsDays,
        @Nullable Integer leadTimeDays,
        boolean preferred,
        @Nullable PreferredPaymentMethod preferredPaymentMethod,
        @Nullable String bankName,
        @Nullable String bankBranch,
        @Nullable String bankAccountNumber,
        @Nullable String bankRoutingNumber,
        @Nullable MobileBankingProvider mobileBankingProvider,
        @Nullable String mobileBankingNumber,
        @Nullable String website,
        @Nullable String notes,
        LifecycleStatus status,
        long version) {
}
