package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.PrepareDraftsCommand;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Which due templates to prepare DRAFT orders for, for one delivery date (plan 16). */
public record PrepareDraftsRequest(
        @NotNull LocalDate date,
        @NotEmpty @Size(max = 200) List<@NotNull UUID> templateIds) {

    public PrepareDraftsCommand toCommand() {
        return new PrepareDraftsCommand(date, templateIds);
    }
}
