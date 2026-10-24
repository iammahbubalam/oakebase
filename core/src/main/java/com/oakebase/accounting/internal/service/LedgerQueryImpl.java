package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.CustomerStatementLine;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.PaidDocumentView;
import com.oakebase.accounting.api.view.SettledDocumentView;
import com.oakebase.accounting.api.view.SupplierStatementLine;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.shared.Code;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;


/**
 * The read side of the general ledger — trial balance, per-account balance, document traceability,
 * role lookup, and the AR/AP exposure figures. Every number is derived from {@code journal_line}
 * live; nothing is stored. No authorization here (see the interfaces); {@link LedgerReadService}
 * is the checked HTTP boundary.
 */
@Service
@Transactional(readOnly = true)
public class LedgerQueryImpl implements LedgerQuery, CustomerExposureQuery, SupplierExposureQuery {

    private static final String TRIAL_BALANCE_SQL = """
            SELECT a.id, a.code, a.name, a.account_type, a.normal_balance,
                   COALESCE(SUM(jl.debit), 0)  AS debit_total,
                   COALESCE(SUM(jl.credit), 0) AS credit_total
            FROM accounting.account a
            JOIN accounting.journal_line jl   ON jl.account_id = a.id
            JOIN accounting.journal_entry je  ON je.id = jl.journal_entry_id
            JOIN accounting.fiscal_period fp  ON fp.id = je.fiscal_period_id
            WHERE a.organization_id = ?
              AND fp.fiscal_year_id = ?
              AND (CAST(? AS timestamptz) IS NULL OR je.occurred_at <= CAST(? AS timestamptz))
            GROUP BY a.id, a.code, a.name, a.account_type, a.normal_balance
            ORDER BY a.code
            """;

    private static final String ACCOUNT_BALANCE_SQL = """
            SELECT COALESCE(SUM(jl.debit - jl.credit), 0)
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je ON je.id = jl.journal_entry_id
            WHERE jl.account_id = ?
              AND (CAST(? AS timestamptz) IS NULL OR je.occurred_at <= CAST(? AS timestamptz))
            """;

    private static final String RECEIVABLE_SQL = """
            SELECT COALESCE(SUM(jl.debit - jl.credit), 0)
            FROM accounting.journal_line jl
            JOIN accounting.account a ON a.id = jl.account_id
            WHERE a.organization_id = ? AND a.role = 'AR_CONTROL' AND jl.customer_id = ?
            """;

    private static final String PAYABLE_SQL = """
            SELECT COALESCE(SUM(jl.credit - jl.debit), 0)
            FROM accounting.journal_line jl
            JOIN accounting.account a ON a.id = jl.account_id
            WHERE a.organization_id = ? AND a.role = 'AP_CONTROL' AND jl.supplier_id = ?
            """;

    /**
     * Plan 13's supplier statement: purchase rows (AP_CONTROL credits — a SupplierInvoice or
     * DirectPurchase creating debt) union payment rows (AP_CONTROL debits — a SupplierPayment),
     * for one supplier, oldest first. {@code CAST(NULL AS ...)} on the columns each branch doesn't
     * have keeps both sides of the UNION the same shape, the same idiom {@code MOVEMENTS_PAGE_SQL}
     * already uses for its optional-filter casts.
     */
    private static final String SUPPLIER_STATEMENT_SQL = """
            SELECT s.* FROM (
            SELECT u.*, SUM(CASE WHEN u.document_type IN ('%3$s', '%4$s') THEN -u.amount ELSE u.amount END)
                       OVER (ORDER BY u.occurred_at, u.reference ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)
                       AS running_balance
            FROM (
            SELECT je.occurred_at, je.source_doc_type AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.credit AS amount,
                   jl.credit - COALESCE(alloc.paid, 0) AS amount_outstanding,
                   CAST(NULL AS varchar) AS settled_document_type,
                   CAST(NULL AS uuid) AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je ON je.id = jl.journal_entry_id
            JOIN accounting.account a        ON a.id = jl.account_id
            LEFT JOIN LATERAL (
                SELECT SUM(x.amount) AS paid FROM accounting.live_allocation x WHERE x.credit_line_id = jl.id
            ) alloc ON true
            WHERE a.organization_id = ? AND a.role = 'AP_CONTROL' AND jl.supplier_id = ? AND jl.credit > 0
              AND je.source_doc_type IN ('%1$s', '%2$s')

            UNION ALL

            SELECT je.occurred_at, '%3$s' AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.debit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   settled.source_doc_type AS settled_document_type,
                   settled.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je                  ON je.id = jl.journal_entry_id
            JOIN accounting.account a                         ON a.id = jl.account_id
            LEFT JOIN LATERAL (
                -- The document this payment settled. A payment may now settle several (core plan 43, X3); the statement's
                -- row carries one, the earliest match, until the statement itself is redesigned for it.
                SELECT ie.source_doc_type, ie.source_doc_id
                FROM accounting.live_allocation x
                JOIN accounting.journal_line il  ON il.id = x.credit_line_id
                JOIN accounting.journal_entry ie ON ie.id = il.journal_entry_id
                WHERE x.debit_line_id = jl.id
                ORDER BY x.allocated_at, x.id
                LIMIT 1
            ) settled ON true
            WHERE a.organization_id = ? AND a.role = 'AP_CONTROL' AND jl.supplier_id = ? AND jl.debit > 0
              AND je.source_doc_type = '%3$s'

            
            UNION ALL

            SELECT je.occurred_at, '%4$s' AS document_type, je.id AS document_id,
                   je.entry_no AS reference, jl.debit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   original.source_doc_type AS settled_document_type,
                   original.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je       ON je.id = jl.journal_entry_id
            JOIN accounting.account a              ON a.id = jl.account_id
            JOIN accounting.journal_entry original ON original.id = je.reversal_of_id
            WHERE a.organization_id = ? AND a.role = 'AP_CONTROL' AND jl.supplier_id = ? AND jl.debit > 0
              AND je.source_doc_type = '%4$s'
            ) u
            ) s
            WHERE (CAST(? AS timestamptz) IS NULL OR s.occurred_at >= CAST(? AS timestamptz))
              AND (CAST(? AS timestamptz) IS NULL OR s.occurred_at <= CAST(? AS timestamptz))
            ORDER BY s.occurred_at ASC, s.reference ASC
""".formatted(SourceDocType.SUPPLIER_INVOICE, SourceDocType.DIRECT_PURCHASE,
                    SourceDocType.PAYMENT, SourceDocType.REVERSAL); // compile-time constants, never caller input

    private static final RowMapper<SupplierStatementLine> SUPPLIER_STATEMENT_ROW = (rs, _) ->
            new SupplierStatementLine(
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("document_type"),
                    rs.getObject("document_id", UUID.class),
                    rs.getString("reference"),
                    rs.getBigDecimal("amount"),
                    rs.getBigDecimal("amount_outstanding"),
                    rs.getString("settled_document_type"),
                    rs.getObject("settled_document_id", UUID.class),
                    rs.getBigDecimal("running_balance"));

    /**
     * Plan 14's customer statement — the mirror image of {@link #SUPPLIER_STATEMENT_SQL}: sale rows
     * (AR_CONTROL debits — a SalesInvoice creating receivable) union receipt rows (AR_CONTROL
     * credits — a CustomerReceipt), for one customer, oldest first. {@code source_doc_type =
     * 'RECEIPT'}, not {@code 'PAYMENT'} — {@code sales.CustomerReceipt} posts under that name
     * deliberately, to stay unambiguous from {@code purchasing.SupplierPayment}'s identical-shaped
     * posting inside this one shared table (plan 14's own choice).
     */
    private static final String CUSTOMER_STATEMENT_SQL = """
            SELECT s.* FROM (
            SELECT u.*, SUM(CASE WHEN u.document_type IN ('%2$s', '%3$s') THEN -u.amount ELSE u.amount END)
                       OVER (ORDER BY u.occurred_at, u.reference ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)
                       AS running_balance
            FROM (
            SELECT je.occurred_at, je.source_doc_type AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.debit AS amount,
                   jl.debit - COALESCE(alloc.paid, 0) AS amount_outstanding,
                   CAST(NULL AS varchar) AS settled_document_type,
                   CAST(NULL AS uuid) AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je ON je.id = jl.journal_entry_id
            JOIN accounting.account a        ON a.id = jl.account_id
            LEFT JOIN LATERAL (
                SELECT SUM(x.amount) AS paid FROM accounting.live_allocation x WHERE x.debit_line_id = jl.id
            ) alloc ON true
            WHERE a.organization_id = ? AND a.role = 'AR_CONTROL' AND jl.customer_id = ? AND jl.debit > 0
              AND je.source_doc_type = '%1$s'

            UNION ALL

            SELECT je.occurred_at, '%2$s' AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.credit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   settled.source_doc_type AS settled_document_type,
                   settled.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je                  ON je.id = jl.journal_entry_id
            JOIN accounting.account a                         ON a.id = jl.account_id
            LEFT JOIN LATERAL (
                -- The document this receipt settled. A receipt may now settle several (core plan 43, X3); the statement's
                -- row carries one, the earliest match, until the statement itself is redesigned for it.
                SELECT ie.source_doc_type, ie.source_doc_id
                FROM accounting.live_allocation x
                JOIN accounting.journal_line il  ON il.id = x.debit_line_id
                JOIN accounting.journal_entry ie ON ie.id = il.journal_entry_id
                WHERE x.credit_line_id = jl.id
                ORDER BY x.allocated_at, x.id
                LIMIT 1
            ) settled ON true
            WHERE a.organization_id = ? AND a.role = 'AR_CONTROL' AND jl.customer_id = ? AND jl.credit > 0
              AND je.source_doc_type = '%2$s'

            
            UNION ALL

            SELECT je.occurred_at, '%3$s' AS document_type, je.id AS document_id,
                   je.entry_no AS reference, jl.credit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   original.source_doc_type AS settled_document_type,
                   original.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je       ON je.id = jl.journal_entry_id
            JOIN accounting.account a              ON a.id = jl.account_id
            JOIN accounting.journal_entry original ON original.id = je.reversal_of_id
            WHERE a.organization_id = ? AND a.role = 'AR_CONTROL' AND jl.customer_id = ? AND jl.credit > 0
              AND je.source_doc_type = '%3$s'
            ) u
            ) s
            WHERE (CAST(? AS timestamptz) IS NULL OR s.occurred_at >= CAST(? AS timestamptz))
              AND (CAST(? AS timestamptz) IS NULL OR s.occurred_at <= CAST(? AS timestamptz))
            ORDER BY s.occurred_at ASC, s.reference ASC
""".formatted(SourceDocType.SALES_INVOICE, SourceDocType.RECEIPT, SourceDocType.REVERSAL); // constants, never input

    private static final RowMapper<CustomerStatementLine> CUSTOMER_STATEMENT_ROW = (rs, _) ->
            new CustomerStatementLine(
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("document_type"),
                    rs.getObject("document_id", UUID.class),
                    rs.getString("reference"),
                    rs.getBigDecimal("amount"),
                    rs.getBigDecimal("amount_outstanding"),
                    rs.getString("settled_document_type"),
                    rs.getObject("settled_document_id", UUID.class),
                    rs.getBigDecimal("running_balance"));

    private static final RowMapper<TrialBalanceRow> TRIAL_BALANCE_ROW = (rs, _) -> {
        BigDecimal debit = rs.getBigDecimal("debit_total");
        BigDecimal credit = rs.getBigDecimal("credit_total");
        return new TrialBalanceRow(
                rs.getObject("id", UUID.class),
                Code.of(rs.getString("code")),
                rs.getString("name"),
                AccountType.valueOf(rs.getString("account_type")),
                NormalBalance.valueOf(rs.getString("normal_balance")),
                debit, credit, debit.subtract(credit));
    };

    private final JdbcTemplate jdbc;
    private final JournalViews views;
    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository entries;

    LedgerQueryImpl(JdbcTemplate jdbc, LedgerAccountRepository accounts,
                    JournalEntryRepository entries,
                    JournalViews views) {
        this.views = views;
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.entries = entries;
    }

    @Override
    public List<TrialBalanceRow> trialBalance(UUID organizationId, UUID fiscalYearId, Instant asOf) {
        Timestamp cutoff = asOf == null ? null : Timestamp.from(asOf);
        return jdbc.query(TRIAL_BALANCE_SQL, TRIAL_BALANCE_ROW,
                organizationId, fiscalYearId, cutoff, cutoff);
    }

    @Override
    public BigDecimal accountBalance(UUID accountId, Instant asOf) {
        Timestamp cutoff = asOf == null ? null : Timestamp.from(asOf);
        return jdbc.queryForObject(ACCOUNT_BALANCE_SQL, BigDecimal.class, accountId, cutoff, cutoff);
    }

    @Override
    public List<JournalEntryView> entriesForDocument(String sourceDocType, UUID sourceDocId) {
        return views.of(entries.findBySourceDocTypeAndSourceDocIdOrderByOccurredAtAsc(sourceDocType, sourceDocId));
    }

    @Override
    public BigDecimal outstandingReceivable(UUID organizationId, UUID customerId) {
        return jdbc.queryForObject(RECEIVABLE_SQL, BigDecimal.class, organizationId, customerId);
    }

    @Override
    public List<CustomerStatementLine> customerStatementFor(UUID organizationId, UUID customerId,
                                                             Instant from, Instant to) {
        Timestamp fromTs = from == null ? null : Timestamp.from(from);
        Timestamp toTs = to == null ? null : Timestamp.from(to);
        return jdbc.query(CUSTOMER_STATEMENT_SQL, CUSTOMER_STATEMENT_ROW,
                organizationId, customerId, organizationId, customerId, organizationId, customerId,
                fromTs, fromTs, toTs, toTs);
    }

    @Override
    public BigDecimal outstandingPayable(UUID organizationId, UUID supplierId) {
        return jdbc.queryForObject(PAYABLE_SQL, BigDecimal.class, organizationId, supplierId);
    }

    @Override
    public List<SupplierStatementLine> statementFor(UUID organizationId, UUID supplierId,
                                                     Instant from, Instant to) {
        Timestamp fromTs = from == null ? null : Timestamp.from(from);
        Timestamp toTs = to == null ? null : Timestamp.from(to);
        return jdbc.query(SUPPLIER_STATEMENT_SQL, SUPPLIER_STATEMENT_ROW,
                organizationId, supplierId, organizationId, supplierId, organizationId, supplierId,
                fromTs, fromTs, toTs, toTs);
    }

    /**
     * The allocations in force that touch the lines of one entry, each with the entry of the bill it settles and the entry
     * of the money that settles it. Starts from the given entry's own lines and probes the allocation indexes from there,
     * so the cost follows the entry, not the size of the table (the first version filtered on a CASE over joined columns
     * and scanned everything). A bill is the debit side for a customer (an invoice debits the receivable) and the credit side
     * for a supplier, so each of the two party kinds is its own branch.
     *
     * @param ownIsInvoice true when the given entry is the bill's, false when it is the money's
     */
    private static String allocationRowsSql(boolean ownIsInvoice) {
        // Which column of the allocation holds the given entry's line: a customer's bill is the debit line, a supplier's the credit.
        String ownOfCustomer = ownIsInvoice ? "debit_line_id" : "credit_line_id";
        String ownOfSupplier = ownIsInvoice ? "credit_line_id" : "debit_line_id";
        return """
                SELECT x.id, x.amount, x.allocated_at, pe.id AS payment_entry_id, ie.id AS invoice_entry_id
                FROM accounting.journal_line ol
                JOIN accounting.live_allocation x ON x.party_type = 'CUSTOMER' AND x.%1$s = ol.id
                JOIN accounting.journal_line il ON il.id = x.debit_line_id
                JOIN accounting.journal_line pl ON pl.id = x.credit_line_id
                JOIN accounting.journal_entry ie ON ie.id = il.journal_entry_id
                JOIN accounting.journal_entry pe ON pe.id = pl.journal_entry_id
                WHERE ol.journal_entry_id = ?
                UNION ALL
                SELECT x.id, x.amount, x.allocated_at, pe.id, ie.id
                FROM accounting.journal_line ol
                JOIN accounting.live_allocation x ON x.party_type = 'SUPPLIER' AND x.%2$s = ol.id
                JOIN accounting.journal_line il ON il.id = x.credit_line_id
                JOIN accounting.journal_line pl ON pl.id = x.debit_line_id
                JOIN accounting.journal_entry ie ON ie.id = il.journal_entry_id
                JOIN accounting.journal_entry pe ON pe.id = pl.journal_entry_id
                WHERE ol.journal_entry_id = ?
                ORDER BY allocated_at, id
                """.formatted(ownOfCustomer, ownOfSupplier);
    }

    private static final String ALLOCATIONS_OF_INVOICE_SQL = allocationRowsSql(true);
    private static final String ALLOCATIONS_OF_PAYMENT_SQL = allocationRowsSql(false);

    private static final RowMapper<AllocationView> ALLOCATION_ROW = (rs, _) -> new AllocationView(
            rs.getObject("id", UUID.class), rs.getObject("payment_entry_id", UUID.class),
            rs.getObject("invoice_entry_id", UUID.class), rs.getBigDecimal("amount"),
            rs.getTimestamp("allocated_at").toInstant());

    @Override
    public List<AllocationView> allocationsFor(UUID invoiceJournalEntryId) {
        return jdbc.query(ALLOCATIONS_OF_INVOICE_SQL, ALLOCATION_ROW, invoiceJournalEntryId, invoiceJournalEntryId);
    }

    @Override
    public Optional<JournalEntryView> entryForPayment(UUID paymentJournalEntryId) {
        return jdbc.query(ALLOCATIONS_OF_PAYMENT_SQL, ALLOCATION_ROW, paymentJournalEntryId, paymentJournalEntryId).stream()
                .findFirst()
                .flatMap(a -> entries.findById(a.invoiceJournalEntryId()))
                .map(views::of);
    }

    /** Allocations in force on the lines of the named documents' entries, either side - the type filter picks the bill side. */
    private static final String AMOUNTS_PAID_SQL = """
            SELECT t.source_doc_id, SUM(t.amount) AS paid FROM (
                SELECT je.source_doc_id, x.amount
                FROM accounting.journal_entry je
                JOIN accounting.journal_line l ON l.journal_entry_id = je.id
                JOIN accounting.live_allocation x ON x.debit_line_id = l.id
                WHERE je.source_doc_type = :type AND je.source_doc_id IN (:ids)
                UNION ALL
                SELECT je.source_doc_id, x.amount
                FROM accounting.journal_entry je
                JOIN accounting.journal_line l ON l.journal_entry_id = je.id
                JOIN accounting.live_allocation x ON x.credit_line_id = l.id
                WHERE je.source_doc_type = :type AND je.source_doc_id IN (:ids)
            ) t
            GROUP BY t.source_doc_id
            """;

    /** For each payment document, the document its allocation in force settles (the earliest, if it settles several). */
    private static final String PAID_DOCUMENTS_SQL = """
            SELECT t.payment_doc_id, t.source_doc_type, t.source_doc_id FROM (
                SELECT pe.source_doc_id AS payment_doc_id, ie.source_doc_type, ie.source_doc_id, x.allocated_at, x.id
                FROM accounting.journal_entry pe
                JOIN accounting.journal_line pl      ON pl.journal_entry_id = pe.id
                JOIN accounting.live_allocation x    ON x.debit_line_id = pl.id
                JOIN accounting.journal_line il      ON il.id = x.credit_line_id
                JOIN accounting.journal_entry ie     ON ie.id = il.journal_entry_id
                WHERE pe.source_doc_type = :type AND pe.source_doc_id IN (:ids)
                UNION ALL
                SELECT pe.source_doc_id, ie.source_doc_type, ie.source_doc_id, x.allocated_at, x.id
                FROM accounting.journal_entry pe
                JOIN accounting.journal_line pl      ON pl.journal_entry_id = pe.id
                JOIN accounting.live_allocation x    ON x.credit_line_id = pl.id
                JOIN accounting.journal_line il      ON il.id = x.debit_line_id
                JOIN accounting.journal_entry ie     ON ie.id = il.journal_entry_id
                WHERE pe.source_doc_type = :type AND pe.source_doc_id IN (:ids)
            ) t
            ORDER BY t.allocated_at DESC, t.id DESC
            """;

    /** The due dates of a document's own ledger lines, same-day lines added up. */
    private static final String INSTALMENTS_SQL = """
            SELECT e.source_doc_id, l.due_on, SUM(l.debit + l.credit) AS amount
            FROM accounting.journal_entry e
            JOIN accounting.journal_line l ON l.journal_entry_id = e.id
            WHERE e.source_doc_type = :type AND e.source_doc_id IN (:ids) AND l.due_on IS NOT NULL AND e.reversal_of_id IS NULL
            GROUP BY e.source_doc_id, l.due_on
            ORDER BY e.source_doc_id, l.due_on
            """;

    @Override
    public Map<UUID, List<InstalmentView>> instalments(String sourceDocType, Collection<UUID> sourceDocIds) {
        if (sourceDocIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<InstalmentView>> out = new HashMap<>();
        new NamedParameterJdbcTemplate(jdbc).query(INSTALMENTS_SQL,
                Map.of("type", sourceDocType, "ids", Set.copyOf(sourceDocIds)),
                rs -> {
                    out.computeIfAbsent(rs.getObject("source_doc_id", UUID.class), _ -> new ArrayList<>())
                            .add(new InstalmentView(rs.getObject("due_on", java.time.LocalDate.class), rs.getBigDecimal("amount")));
                });
        return out;
    }

    /** Every match in force on the payment documents' lines, either side - the bill is the entry on the other end. */
    private static final String SETTLEMENTS_SQL = """
            SELECT t.payment_doc_id, t.allocation_id, t.source_doc_type, t.source_doc_id, t.amount, t.allocated_at FROM (
                SELECT pe.source_doc_id AS payment_doc_id, x.id AS allocation_id, ie.source_doc_type, ie.source_doc_id, x.amount, x.allocated_at
                FROM accounting.journal_entry pe
                JOIN accounting.journal_line pl      ON pl.journal_entry_id = pe.id
                JOIN accounting.live_allocation x    ON x.debit_line_id = pl.id
                JOIN accounting.journal_line il      ON il.id = x.credit_line_id
                JOIN accounting.journal_entry ie     ON ie.id = il.journal_entry_id
                WHERE pe.source_doc_type = :type AND pe.source_doc_id IN (:ids)
                UNION ALL
                SELECT pe.source_doc_id, x.id, ie.source_doc_type, ie.source_doc_id, x.amount, x.allocated_at
                FROM accounting.journal_entry pe
                JOIN accounting.journal_line pl      ON pl.journal_entry_id = pe.id
                JOIN accounting.live_allocation x    ON x.credit_line_id = pl.id
                JOIN accounting.journal_line il      ON il.id = x.debit_line_id
                JOIN accounting.journal_entry ie     ON ie.id = il.journal_entry_id
                WHERE pe.source_doc_type = :type AND pe.source_doc_id IN (:ids)
            ) t
            ORDER BY t.allocated_at, t.allocation_id
            """;

    @Override
    public Map<UUID, List<SettledDocumentView>> settlements(String paymentSourceDocType, Collection<UUID> paymentDocIds) {
        if (paymentDocIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<SettledDocumentView>> settled = new HashMap<>();
        new NamedParameterJdbcTemplate(jdbc).query(SETTLEMENTS_SQL,
                Map.of("type", paymentSourceDocType, "ids", Set.copyOf(paymentDocIds)),
                rs -> {
                    settled.computeIfAbsent(rs.getObject("payment_doc_id", UUID.class), _ -> new ArrayList<>())
                            .add(new SettledDocumentView(rs.getObject("allocation_id", UUID.class),
                                    rs.getString("source_doc_type"), rs.getObject("source_doc_id", UUID.class),
                                    rs.getBigDecimal("amount"), rs.getTimestamp("allocated_at").toInstant()));
                });
        return settled;
    }

    @Override
    public Map<UUID, BigDecimal> amountsPaid(String sourceDocType, Collection<UUID> sourceDocIds) {
        if (sourceDocIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, BigDecimal> paid = new HashMap<>();
        new NamedParameterJdbcTemplate(jdbc).query(AMOUNTS_PAID_SQL,
                Map.of("type", sourceDocType, "ids", Set.copyOf(sourceDocIds)),
                rs -> {
                    paid.put(rs.getObject("source_doc_id", UUID.class), rs.getBigDecimal("paid"));
                });
        return paid;
    }

    @Override
    public Map<UUID, PaidDocumentView> paidDocuments(String paymentSourceDocType, Collection<UUID> paymentDocIds) {
        if (paymentDocIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, PaidDocumentView> paid = new HashMap<>();
        new NamedParameterJdbcTemplate(jdbc).query(PAID_DOCUMENTS_SQL,
                Map.of("type", paymentSourceDocType, "ids", Set.copyOf(paymentDocIds)),
                rs -> {
                    paid.put(rs.getObject("payment_doc_id", UUID.class), new PaidDocumentView(
                            rs.getString("source_doc_type"), rs.getObject("source_doc_id", UUID.class)));
                });
        return paid;
    }

}
