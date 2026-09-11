package com.oakebase.accounting.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;

public record CreateFiscalYearRequest(
        @NotNull UUID organizationId,
        /** Omit to take the organization's fiscal-year start month for the current year. */
        LocalDate startsOn) {
}
