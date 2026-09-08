package com.oakebase.customer.api.view;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        String legalName,
        String bin,
        CustomerStage stage,
        Instant convertedAt,
        CustomerSource source,
        String externalReference,
        String category,
        UUID assignedTo,
        BigDecimal creditLimit,
        Integer paymentTermsDays,
        String notes,
        LifecycleStatus status,
        long version) {
}
