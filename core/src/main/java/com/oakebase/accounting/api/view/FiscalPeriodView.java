package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.accounting.api.type.FiscalStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One month of a fiscal year, as seen from outside the module. */
public record FiscalPeriodView(
        UUID id,
        UUID fiscalYearId,
        int periodNo,
        LocalDate startsOn,
        LocalDate endsOn,
        FiscalStatus status,
        /* {@code null} while the period is open. */
        @Nullable Instant closedAt,
        /* {@code null} while the period is open. */
        @Nullable UUID closedBy,
        long version) {
}
