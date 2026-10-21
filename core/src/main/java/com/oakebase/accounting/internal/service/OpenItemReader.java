package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.internal.domain.OpenItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
     * Where to look for a party's open items: one journal entry, or every entry a business document produced in an
     * organization. A document is how {@code sales} and {@code purchasing} name what they want settled - they hold an invoice's
     * id, not its journal lines.
     */
    record Source(UUID entryId, UUID organizationId, String documentType, UUID documentId) {

        static Source ofEntry(UUID entryId) {
            return new Source(Objects.requireNonNull(entryId, "entryId"), null, null, null);
        }

        static Source ofDocument(UUID organizationId, String documentType, UUID documentId) {
            return new Source(null, Objects.requireNonNull(organizationId, "organizationId"),
                    Objects.requireNonNull(documentType, "documentType"), Objects.requireNonNull(documentId, "documentId"));
        }

        /** The SQL condition on the entry alias {@code e}. */
        private String condition() {
            return entryId != null ? "e.id = ?" : "e.organization_id = ? AND e.source_doc_type = ? AND e.source_doc_id = ?";
        }

        private void addArgs(List<Object> args) {
            if (entryId != null) {
                args.add(entryId);
            } else {
                args.add(organizationId);
                args.add(documentType);
                args.add(documentId);
            }
        }
    }

    /**
     * The conditions that make a journal line an open item of a party, in SQL: it is in the source, sits on the party kind's
     * control account, names the party, is on the wanted side with something on it, and its entry is neither reversed nor
     * itself a reversal - a reversed entry's lines and its mirror's net out and are not open items (core plan 43, X3). The
     * column name comes from this class's own two constants, never from a caller.
     */
    private static String itemFilter(Source source, boolean debit) {
        String column = debit ? "debit" : "credit";
        return """
                %s AND a.role = ? AND l.party_type = ? AND l.party_id = ? AND l.%s > 0
                  AND e.reversal_of_id IS NULL
                  AND NOT EXISTS (SELECT 1 FROM accounting.journal_entry r WHERE r.reversal_of_id = e.id)
                """.formatted(source.condition(), column);
    }

    private static Object[] itemArgs(Source source, PartyType partyType, UUID partyId) {
        List<Object> args = new ArrayList<>();
        source.addArgs(args);
        args.add(partyType.controlRole().name());
        args.add(partyType.name());
        args.add(partyId);
        return args.toArray();
    }

    /**
     * The open items a source carries for one party, oldest first and in line order: lines on the party kind's control
     * account that name the party, on the debit side when {@code debit} else the credit side, with something on them. A
     * reversed entry, and a reversal, carry none.
     */
    List<OpenItem> itemsOf(Source source, PartyType partyType, UUID partyId, boolean debit) {
        String column = debit ? "debit" : "credit";
        String allocatedOn = debit ? "debit_line_id" : "credit_line_id";
        String sql = """
                SELECT l.id, l.journal_entry_id, a.organization_id, l.account_id, l.%1$s AS amount,
                       l.%1$s - COALESCE((SELECT SUM(x.amount) FROM accounting.live_allocation x WHERE x.%2$s = l.id), 0) AS open
                FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE %3$s
                ORDER BY e.occurred_at, e.id, l.line_no
                """.formatted(column, allocatedOn, itemFilter(source, debit));
        return jdbc.query(sql, (rs, _) -> new OpenItem(
                rs.getObject("id", UUID.class), rs.getObject("journal_entry_id", UUID.class),
                rs.getObject("organization_id", UUID.class), rs.getObject("account_id", UUID.class),
                partyType, partyId, debit, rs.getBigDecimal("amount"), rs.getBigDecimal("open")),
                itemArgs(source, partyType, partyId));
    }

    /**
     * Takes the row locks that serialize writers on the open items of several sources for one party - the same lines
     * {@link #itemsOf} will then read - in id order, so two writers cannot deadlock on each other. Call it before the read:
     * the figures must include what a writer we waited for has committed.
     *
     * <p>Callers lock the <em>bill</em> side of everything involved first and the settling side second, always in that
     * order, so a call that settles and a call that undoes a match (which locks its two lines the same way) cannot wait for
     * each other.
     */
    void lockItems(Collection<Source> sources, PartyType partyType, UUID partyId, boolean debit) {
        if (sources.isEmpty()) {
            return;
        }
        // One statement for every source, so the rows are locked in one global id order whatever the sources are.
        List<Object> args = new ArrayList<>();
        List<String> conditions = new ArrayList<>();
        for (Source source : sources) {
            conditions.add("(" + itemFilter(source, debit) + ")");
            args.addAll(List.of(itemArgs(source, partyType, partyId)));
        }
        jdbc.query("""
                SELECT l.id FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE %s ORDER BY l.id FOR NO KEY UPDATE OF l
                """.formatted(String.join(" OR ", conditions)), rs -> {
        }, args.toArray());
    }

    /** The journal entries a document produced in an organization, in id order - none if it has not been posted. */
    List<UUID> entryIdsOfDocument(UUID organizationId, String documentType, UUID documentId) {
        return jdbc.queryForList("""
                SELECT id FROM accounting.journal_entry
                WHERE organization_id = ? AND source_doc_type = ? AND source_doc_id = ? AND reversal_of_id IS NULL
                ORDER BY id
                """, UUID.class, organizationId, documentType, documentId);
    }

    /**
     * Locks the entries ({@code FOR UPDATE}, in id order) so a reversal of one of them cannot run while it is being settled -
     * the reversal takes the same lock before it looks for allocations.
     *
     * @return the ids that were found and locked
     */
    List<UUID> lockEntries(Collection<UUID> entryIds) {
        if (entryIds.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("SELECT id FROM accounting.journal_entry WHERE id = ANY (?) ORDER BY id FOR UPDATE",
                UUID.class, (Object) entryIds.toArray(UUID[]::new));
    }

    /** Locks one journal line ({@code FOR NO KEY UPDATE}) - the lock a match takes on each of its two lines. */
    void lockLine(UUID lineId) {
        jdbc.query("SELECT id FROM accounting.journal_line WHERE id = ? FOR NO KEY UPDATE", rs -> {
        }, lineId);
    }

    /** The entries the two lines of a match sit in. */
    record EntryPair(UUID debitEntryId, UUID creditEntryId) {
    }

    EntryPair entriesOf(UUID debitLineId, UUID creditLineId) {
        return jdbc.queryForObject("""
                SELECT d.journal_entry_id AS debit_entry, c.journal_entry_id AS credit_entry
                FROM accounting.journal_line d, accounting.journal_line c WHERE d.id = ? AND c.id = ?
                """, (rs, _) -> new EntryPair(rs.getObject("debit_entry", UUID.class), rs.getObject("credit_entry", UUID.class)),
                debitLineId, creditLineId);
    }

    /** The first of these entries that has been reversed, if any. */
    Optional<UUID> firstReversed(Collection<UUID> entryIds) {
        if (entryIds.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.queryForList("SELECT reversal_of_id FROM accounting.journal_entry WHERE reversal_of_id = ANY (?) ORDER BY reversal_of_id LIMIT 1",
                UUID.class, (Object) entryIds.toArray(UUID[]::new)).stream().findFirst();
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
