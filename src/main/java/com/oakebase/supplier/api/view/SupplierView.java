package com.oakebase.supplier.api.view;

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
        String notes,
        LifecycleStatus status,
        long version) {
}
