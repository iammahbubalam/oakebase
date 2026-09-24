package com.oakebase.sales.internal.service.command;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Staff's choice of which due templates to turn into DRAFT orders for {@code date} (plan 16). */
public record PrepareDraftsCommand(LocalDate date, List<UUID> templateIds) {
}
