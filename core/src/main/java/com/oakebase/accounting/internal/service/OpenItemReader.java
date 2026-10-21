package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.internal.domain.OpenItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Reads open items (core plan 43, X3): journal lines on a receivable or payable control account that name a party, with
 * what each still has open after the allocations in force. Plain SQL over {@code live_allocation} - the figures are
 * never stored (rule 1). Joins the caller's transaction; it opens none of its own.
 *
 * <p>Locking and reading are two statements on purpose. {@code SELECT ... FOR NO KEY UPDATE} re-checks only the locked rows
 * when it has had to wait, so a sum read in the same statement would be stale; the second statement starts with a fresh
 * snapshot and sees everything the other writer committed while this one waited. The mode is the one the database's own
 * commit-time check takes ({@code assert_allocation_sound}), and not {@code FOR UPDATE}: that would conflict with the key-share
 * locks the allocation's foreign keys take, and racing writers would deadlock.
 */
@Component
class OpenItemReader {

    private final JdbcTemplate jdbc;

    OpenItemReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The conditions that make a journal line an open item of a party, in SQL: it sits on the party kind's control account,
     * names the party, is on the wanted side with something on it, and its entry is neither reversed nor itself a reversal
     * - a reversed entry's lines and its mirror's net out and are not open items (core plan 43, X3). The column name comes
     * from this class's own two constants, never from a caller.
     */
    private static String itemFilter(boolean debit) {
        String column = debit ? "debit" : "credit";
        return """
                l.journal_entry_id = ? AND a.role = ? AND l.party_type = ? AND l.party_id = ? AND l.%s > 0
                  AND NOT EXISTS (SELECT 1 FROM accounting.journal_entry r WHERE r.reversal_of_id = l.journal_entry_id)
                  AND NOT EXISTS (SELECT 1 FROM accounting.journal_entry m WHERE m.id = l.journal_entry_id AND m.reversal_of_id IS NOT NULL)
                """.formatted(column);
    }

    /**
     * The open items one journal entry carries for one party, in line order: lines on the party kind's control account that
     * name the party, on the debit side when {@code debit} else the credit side, with something on them. An entry that has
     * been reversed, and a reversal, carry none.
     */
    List<OpenItem> itemsOfEntry(UUID entryId, PartyType partyType, UUID partyId, boolean debit) {
        String column = debit ? "debit" : "credit";
        String allocatedOn = debit ? "debit_line_id" : "credit_line_id";
        String sql = """
                SELECT l.id, l.journal_entry_id, a.organization_id, l.account_id, l.%1$s AS amount,
                       l.%1$s - COALESCE((SELECT SUM(x.amount) FROM accounting.live_allocation x WHERE x.%2$s = l.id), 0) AS open
                FROM accounting.journal_line l
                JOIN accounting.account a ON a.id = l.account_id
                WHERE %3$s
                ORDER BY l.line_no
                """.formatted(column, allocatedOn, itemFilter(debit));
        return jdbc.query(sql, (rs, _) -> new OpenItem(
                rs.getObject("id", UUID.class), rs.getObject("journal_entry_id", UUID.class),
                rs.getObject("organization_id", UUID.class), rs.getObject("account_id", UUID.class),
                partyType, partyId, debit, rs.getBigDecimal("amount"), rs.getBigDecimal("open")),
                entryId, partyType.controlRole().name(), partyType.name(), partyId);
    }

    /**
     * Takes the row locks that serialize writers on the open items of one entry for one party - the same lines
     * {@link #itemsOfEntry} will then read - in id order, so two writers cannot deadlock on each other. Call it before the
     * read: the figures must include what a writer we waited for has committed.
     */
    void lockItemsOfEntry(UUID entryId, PartyType partyType, UUID partyId, boolean debit) {
        jdbc.query("""
                SELECT l.id FROM accounting.journal_line l JOIN accounting.account a ON a.id = l.account_id
                WHERE %s ORDER BY l.id FOR NO KEY UPDATE OF l
                """.formatted(itemFilter(debit)), rs -> {
        }, entryId, partyType.controlRole().name(), partyType.name(), partyId);
    }

    /** Whether any line of this entry is matched by an allocation in force - an entry that is cannot be reversed. */
    boolean entryHasLiveAllocations(UUID entryId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM accounting.live_allocation x
                    JOIN accounting.journal_line l ON l.id = x.debit_line_id OR l.id = x.credit_line_id
                    WHERE l.journal_entry_id = ?)
                """, Boolean.class, entryId));
    }

    /** What is open across a list of items - their {@code open} added up. */
    static BigDecimal totalOpen(List<OpenItem> items) {
        return items.stream().map(OpenItem::open).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
