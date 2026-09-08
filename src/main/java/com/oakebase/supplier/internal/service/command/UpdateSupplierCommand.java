package com.oakebase.supplier.internal.service.command;

import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;

/** {@code code} and {@code organizationId} are absent: immutable once set, per {@code LifecycleEntity}. */
public record UpdateSupplierCommand(
        String name,
        String legalName,
        SupplierKind supplierKind,
        String nationalId,
        String bin,
        String tin,
        String tradeLicenseNo,
        String category,
        Integer paymentTermsDays,
        Integer leadTimeDays,
        boolean preferred,
        PreferredPaymentMethod preferredPaymentMethod,
        String bankName,
        String bankBranch,
        String bankAccountNumber,
        String bankRoutingNumber,
        MobileBankingProvider mobileBankingProvider,
        String mobileBankingNumber,
        String website,
        String notes) {
}
