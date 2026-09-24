package com.oakebase.customer.internal.service.command;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateCustomerCommand(
        UUID organizationId,
        Code code,
        String name,
        String legalName,
        String bin,
        CustomerStage stage,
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
