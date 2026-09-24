package com.oakebase.customer.internal.web.request;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateCustomerRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @Size(max = 20) String bin,
        CustomerStage stage,
        CustomerSource source,
        @Size(max = 100) String externalReference,
        @Size(max = 50) String category,
        @Size(max = 30) String phone,
        PriceCategory priceCategory,
        UUID assignedTo,
        @PositiveOrZero BigDecimal creditLimit,
        @PositiveOrZero Integer paymentTermsDays,
        String notes) {

    public CustomerStage stageOrDefault() {
        return stage == null ? CustomerStage.LEAD : stage;
    }

    public CustomerSource sourceOrDefault() {
        return source == null ? CustomerSource.MANUAL : source;
    }
}
