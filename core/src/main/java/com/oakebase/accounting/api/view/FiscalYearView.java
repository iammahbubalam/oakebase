package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.FiscalStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A fiscal year and its twelve periods, as seen from outside the module. */
public record FiscalYearView(
        UUID id,
        UUID organizationId,
        String label,
        LocalDate startsOn,
        LocalDate endsOn,
        FiscalStatus status,
        long version,
        List<FiscalPeriodView> periods) {
}
