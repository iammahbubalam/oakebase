package com.oakebase.accounting.internal.web.request;

import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.internal.service.command.ManualJournalCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateJournalEntryRequest(
        @NotNull UUID organizationId,
        /* Where it happened; stamped on every line. Optional. */
        UUID locationId,
        /* Who answers for it; defaults to the location's org unit. Optional. */
        UUID orgUnitId,
        @NotNull Instant occurredAt,
        /* {@code MANUAL} when omitted. */
        ManualJournalType sourceDocType,
        @Size(max = 500) String memo,
        @NotEmpty List<@Valid JournalLineRequest> lines) {

    public ManualJournalCommand toCommand() {
        ManualJournalType type = sourceDocType == null ? ManualJournalType.MANUAL : sourceDocType;
        List<JournalLineCommand> lineCommands = lines.stream()
                .map(line -> new JournalLineCommand(
                        line.accountId(),
                        line.debit() == null ? BigDecimal.ZERO : line.debit(),
                        line.credit() == null ? BigDecimal.ZERO : line.credit(),
                        line.customerId(), line.supplierId(), line.projectId(),
                        line.dimensions(), line.description()))
                .toList();
        return new ManualJournalCommand(organizationId, locationId, orgUnitId, occurredAt, type.name(), memo,
                lineCommands);
    }
}
