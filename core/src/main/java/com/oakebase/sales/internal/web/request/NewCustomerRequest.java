package com.oakebase.sales.internal.web.request;

import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.sales.internal.service.command.NewCustomerCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NewCustomerRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 30) String phone,
        PriceCategory priceCategory) {

    public NewCustomerCommand toCommand() {
        return new NewCustomerCommand(name, phone, priceCategory);
    }
}
