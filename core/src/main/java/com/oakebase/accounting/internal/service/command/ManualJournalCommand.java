package com.oakebase.accounting.internal.service.command;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An accountant's manual journal entry, from the HTTP endpoint. {@code sourceDocType} is limited
 * to {@code "MANUAL"} or {@code "OPENING_BALANCE"} (the request layer enforces the set) — a client
 * cannot forge a {@code "SALES_INVOICE"}. There is no {@code sourceDocId}; a manual entry records
 * no document.
 */
public record ManualJournalCommand(
        UUID organizationId,
        UUID locationId,
        UUID orgUnitId,
        Instant occurredAt,
        String sourceDocType,
        String memo,
        List<JournalLineCommand> lines) {

    public JournalCommand toJournalCommand() {
        return new JournalCommand(organizationId, locationId, orgUnitId, occurredAt, sourceDocType, null, memo,
                lines);
    }
}
