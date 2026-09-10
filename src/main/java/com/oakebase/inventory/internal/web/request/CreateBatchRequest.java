package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

public record CreateBatchRequest(
        @NotNull UUID productId,
        @NotBlank @Size(max = 50) String batchNo,
        LocalDate manufacturedOn,
        LocalDate expiresOn) {
}
