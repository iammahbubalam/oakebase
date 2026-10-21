package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.OpenItemQuery;
import com.oakebase.accounting.api.type.OpenItemSide;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AgingRowView;
import com.oakebase.accounting.api.view.AgingView;
import com.oakebase.accounting.api.view.OpenItemView;
import com.oakebase.accounting.internal.settings.AccountingSettings;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.settings.Settings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The open-item reads (core plan 43, X3b): plain SQL over the journal and {@code live_allocation}, nothing stored (rule 1).
 * One statement per call - a page of a statement or an aging costs one read, not one per party.
 *
 * <p>"As of a date" is decided here, in one place: the cut-off is the start of the next day in the organization's zone; an
 * item counts when its document is before the cut-off, a match counts when both its documents are, a match that was undone
 * never does, and a reversed entry never shows.
 */
@Service
@Transactional(readOnly = true)
class OpenItemQueryImpl implements OpenItemQuery {

    /** "Now, with nothing cut off." */
    private static final Instant NO_CUTOFF = Instant.parse("9999-01-01T00:00:00Z");

    private final JdbcTemplate jdbc;
    private final OrganizationQuery organizations;
    private final Settings settings;

    OpenItemQueryImpl(JdbcTemplate jdbc, OrganizationQuery organizations, Settings settings) {
        this.jdbc = jdbc;
        this.organizations = organizations;
        this.settings = settings;
    }

    @Override
    public List<OpenItemView> itemsOf(UUID organizationId, PartyType partyType, UUID partyId, LocalDate asOf) {
        ZoneId zone = organizations.timezoneOf(organizationId);
        List<Object> args = new ArrayList<>();
        String items = itemsSql(organizationId, partyType, partyId, zone, cutoff(asOf, zone), args);
        return jdbc.query("SELECT * FROM (" + items + ") i WHERE i.open > 0 ORDER BY i.occurred_at, i.entry_id, i.line_no",
                (rs, _) -> new OpenItemView(rs.getObject("entry_id", UUID.class), rs.getString("entry_no"),
                        rs.getString("source_doc_type"), rs.getObject("source_doc_id", UUID.class),
                        rs.getTimestamp("occurred_at").toInstant(), rs.getObject("due_on", LocalDate.class),
                        OpenItemSide.valueOf(rs.getString("side")), rs.getBigDecimal("amount"), rs.getBigDecimal("open")),
                args.toArray());
    }

    @Override
    public AgingView aging(UUID organizationId, PartyType partyType, LocalDate asOf) {
        ZoneId zone = organizations.timezoneOf(organizationId);
        List<Integer> edges = settings.get(AccountingSettings.AGING_BUCKET_DAYS, ScopeRef.organization(organizationId))
                .stream().sorted().toList();
        LocalDate today = asOf != null ? asOf : LocalDate.now(zone);
        List<Object> args = new ArrayList<>();
        String items = itemsSql(organizationId, partyType, null, zone, cutoff(asOf, zone), args);

        // Grouped by day in the database, sliced into columns here: the edges are a setting, and the number of distinct due
        // dates is small whatever the number of lines.
        Map<UUID, BigDecimal[]> bills = new LinkedHashMap<>();
        Map<UUID, BigDecimal> unmatched = new LinkedHashMap<>();
        jdbc.query("""
                SELECT i.party_id, i.side, i.due_date, SUM(i.open) AS open
                FROM (%s) i WHERE i.open > 0 GROUP BY i.party_id, i.side, i.due_date
                """.formatted(items), rs -> {
            UUID party = rs.getObject("party_id", UUID.class);
            BigDecimal open = rs.getBigDecimal("open");
            if (OpenItemSide.valueOf(rs.getString("side")) == OpenItemSide.BILL) {
                long daysPast = ChronoUnit.DAYS.between(rs.getObject("due_date", LocalDate.class), today);
                BigDecimal[] columns = bills.computeIfAbsent(party, _ -> zeros(edges.size() + 2));
                int column = column(edges, daysPast);
                columns[column] = columns[column].add(open);
            } else {
                unmatched.merge(party, open, BigDecimal::add);
            }
        }, args.toArray());

        Map<UUID, AgingRowView> rows = new LinkedHashMap<>();
        for (UUID party : bills.keySet()) {
            rows.put(party, new AgingRowView(party, List.of(bills.get(party)), unmatched.getOrDefault(party, BigDecimal.ZERO)));
        }
        for (Map.Entry<UUID, BigDecimal> entry : unmatched.entrySet()) {
            rows.computeIfAbsent(entry.getKey(), party -> new AgingRowView(party, List.of(zeros(edges.size() + 2)), entry.getValue()));
        }
        List<AgingRowView> ordered = rows.values().stream()
                .sorted(Comparator.comparing(AgingRowView::billsOpen).reversed().thenComparing(AgingRowView::partyId))
                .toList();
        return new AgingView(edges, ordered);
    }

    /**
     * Column 0 is not yet due; then one per edge ("up to this many days past due"); then everything beyond the last - so
     * there are two more columns than edges.
     */
    static int column(List<Integer> edges, long daysPastDue) {
        if (daysPastDue <= 0) {
            return 0;
        }
        for (int i = 0; i < edges.size(); i++) {
            if (daysPastDue <= edges.get(i)) {
                return i + 1;
            }
        }
        return edges.size() + 1;
    }

    private static BigDecimal[] zeros(int size) {
        BigDecimal[] columns = new BigDecimal[size];
        java.util.Arrays.fill(columns, BigDecimal.ZERO);
        return columns;
    }

    private static Instant cutoff(LocalDate asOf, ZoneId zone) {
        return asOf == null ? NO_CUTOFF : asOf.plusDays(1).atStartOfDay(zone).toInstant();
    }

    /**
     * Both sides' open items as one {@code UNION ALL}, with the arguments appended to {@code args} in the order the
     * placeholders appear. Columns: party, entry, document, line, dates, {@code side}, {@code amount}, {@code open}.
     */
    private static String itemsSql(UUID organizationId, PartyType partyType, UUID partyId, ZoneId zone, Instant cutoff,
                                   List<Object> args) {
        boolean billIsDebit = partyType.billIsDebit();
        String bills = sideSql(billIsDebit, OpenItemSide.BILL, partyId != null);
        addArgs(args, organizationId, partyType, partyId, zone, cutoff);
        String money = sideSql(!billIsDebit, OpenItemSide.SETTLEMENT, partyId != null);
        addArgs(args, organizationId, partyType, partyId, zone, cutoff);
        return bills + " UNION ALL " + money;
    }

    private static void addArgs(List<Object> args, UUID organizationId, PartyType partyType, UUID partyId, ZoneId zone,
                                Instant cutoff) {
        args.add(zone.getId());
        args.add(Timestamp.from(cutoff));
        args.add(organizationId);
        args.add(partyType.controlRole().name());
        args.add(partyType.name());
        if (partyId != null) {
            args.add(partyId);
        }
        args.add(Timestamp.from(cutoff));
    }

    /** One side's items. The column and line names come from this method's own constants, never from a caller. */
    private static String sideSql(boolean debit, OpenItemSide side, boolean onePartyOnly) {
        String column = debit ? "debit" : "credit";
        String ownLine = debit ? "debit_line_id" : "credit_line_id";
        String otherLine = debit ? "credit_line_id" : "debit_line_id";
        return """
                SELECT l.party_id, e.id AS entry_id, e.entry_no, e.source_doc_type, e.source_doc_id, e.occurred_at, l.line_no,
                       l.due_on, COALESCE(l.due_on, (e.occurred_at AT TIME ZONE ?)::date) AS due_date,
                       '%1$s' AS side, l.%2$s AS amount,
                       l.%2$s - COALESCE((SELECT SUM(x.amount)
                                          FROM accounting.live_allocation x
                                          JOIN accounting.journal_line o ON o.id = x.%4$s
                                          JOIN accounting.journal_entry oe ON oe.id = o.journal_entry_id
                                          WHERE x.%3$s = l.id AND oe.occurred_at < ?), 0) AS open
                FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ? AND a.role = ? AND l.party_type = ? %5$s AND l.%2$s > 0
                  AND e.reversal_of_id IS NULL AND e.occurred_at < ?
                  AND NOT EXISTS (SELECT 1 FROM accounting.journal_entry r WHERE r.reversal_of_id = e.id)
                """.formatted(side.name(), column, ownLine, otherLine, onePartyOnly ? "AND l.party_id = ?" : "");
    }
}
