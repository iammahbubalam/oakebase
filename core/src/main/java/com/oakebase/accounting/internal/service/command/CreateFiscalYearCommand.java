package com.oakebase.accounting.internal.service.command;

import java.time.LocalDate;
import java.util.UUID;

/**
 * @param startsOn {@code null} to take the organization's configured fiscal-year start month, for
 *                 the year that currently contains today; a value is honoured as given.
 */
public record CreateFiscalYearCommand(UUID organizationId, LocalDate startsOn) {
}
