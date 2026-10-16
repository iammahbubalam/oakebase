package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.CustomerStatementLine;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.PaidDocumentView;
import com.oakebase.accounting.api.view.SupplierStatementLine;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.domain.PaymentAllocation;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.persistence.PaymentAllocationRepository;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ROLE_NOT_MAPPED;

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
            LEFT JOIN (
                SELECT invoice_journal_entry_id, SUM(amount) AS paid
                FROM accounting.payment_allocation
                GROUP BY invoice_journal_entry_id
            ) alloc ON alloc.invoice_journal_entry_id = je.id
            WHERE a.organization_id = ? AND a.role = 'AP_CONTROL' AND jl.supplier_id = ? AND jl.credit > 0
              AND je.source_doc_type IN ('%1$s', '%2$s')

            UNION ALL

            SELECT je.occurred_at, '%3$s' AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.debit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   invoice_entry.source_doc_type AS settled_document_type,
                   invoice_entry.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je                  ON je.id = jl.journal_entry_id
            JOIN accounting.account a                         ON a.id = jl.account_id
            LEFT JOIN accounting.payment_allocation pa        ON pa.payment_journal_entry_id = je.id
            LEFT JOIN accounting.journal_entry invoice_entry  ON invoice_entry.id = pa.invoice_journal_entry_id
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
            LEFT JOIN (
                SELECT invoice_journal_entry_id, SUM(amount) AS paid
                FROM accounting.payment_allocation
                GROUP BY invoice_journal_entry_id
            ) alloc ON alloc.invoice_journal_entry_id = je.id
            WHERE a.organization_id = ? AND a.role = 'AR_CONTROL' AND jl.customer_id = ? AND jl.debit > 0
              AND je.source_doc_type = '%1$s'

            UNION ALL

            SELECT je.occurred_at, '%2$s' AS document_type, je.source_doc_id AS document_id,
                   je.entry_no AS reference, jl.credit AS amount,
                   CAST(NULL AS numeric) AS amount_outstanding,
                   invoice_entry.source_doc_type AS settled_document_type,
                   invoice_entry.source_doc_id AS settled_document_id
            FROM accounting.journal_line jl
            JOIN accounting.journal_entry je                  ON je.id = jl.journal_entry_id
            JOIN accounting.account a                         ON a.id = jl.account_id
            LEFT JOIN accounting.payment_allocation pa        ON pa.payment_journal_entry_id = je.id
            LEFT JOIN accounting.journal_entry invoice_entry  ON invoice_entry.id = pa.invoice_journal_entry_id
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
    private final PaymentAllocationRepository allocations;

    LedgerQueryImpl(JdbcTemplate jdbc, LedgerAccountRepository accounts,
                    JournalEntryRepository entries, PaymentAllocationRepository allocations,
                    JournalViews views) {
        this.views = views;
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.entries = entries;
        this.allocations = allocations;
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
    public UUID requireAccountFor(UUID organizationId, AccountRole role) {
        return accountFor(organizationId, role).orElseThrow(() -> new DomainException(ACCOUNT_ROLE_NOT_MAPPED,
                "organization " + organizationId + " has no active, postable account mapped to role " + role,
                Map.of("role", role.name())));
    }

    @Override
    public Optional<UUID> accountFor(UUID organizationId, AccountRole role) {
        // Archiving an account never clears its role (account_role_unique would then block
        // remapping it to a replacement while the archived one still holds it) — so without this
        // filter a caller resolving "the AR control account" can get back an archived or
        // non-postable account, then have JournalEntry.post reject the whole document at the very
        // last step with ACCOUNT_NOT_POSTABLE. Fail here, at resolution time, instead.
        return accounts.findByOrganizationIdAndRole(organizationId, role)
                .filter(a -> a.getStatus() == LifecycleStatus.ACTIVE && a.isPostable())
                .map(a -> a.getId());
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

    @Override
    public List<AllocationView> allocationsFor(UUID invoiceJournalEntryId) {
        return allocations.findByInvoiceJournalEntryIdOrderByAllocatedAtAsc(invoiceJournalEntryId).stream()
                .map(LedgerQueryImpl::toView)
                .toList();
    }

    @Override
    public Optional<JournalEntryView> entryForPayment(UUID paymentJournalEntryId) {
        return allocations.findByPaymentJournalEntryId(paymentJournalEntryId)
                .flatMap(a -> entries.findById(a.getInvoiceJournalEntryId()))
                .map(views::of);
    }

    private static final String AMOUNTS_PAID_SQL = """
            SELECT je.source_doc_id, SUM(pa.amount) AS paid
            FROM accounting.journal_entry je
            JOIN accounting.payment_allocation pa ON pa.invoice_journal_entry_id = je.id
            WHERE je.source_doc_type = :type AND je.source_doc_id IN (:ids)
            GROUP BY je.source_doc_id
            """;

    private static final String PAID_DOCUMENTS_SQL = """
            SELECT pe.source_doc_id AS payment_doc_id, ie.source_doc_type, ie.source_doc_id
            FROM accounting.journal_entry pe
            JOIN accounting.payment_allocation pa ON pa.payment_journal_entry_id = pe.id
            JOIN accounting.journal_entry ie      ON ie.id = pa.invoice_journal_entry_id
            WHERE pe.source_doc_type = :type AND pe.source_doc_id IN (:ids)
            """;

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

    private static AllocationView toView(PaymentAllocation allocation) {
        return new AllocationView(allocation.getId(), allocation.getPaymentJournalEntryId(),
                allocation.getInvoiceJournalEntryId(), allocation.getAmount(), allocation.getAllocatedAt());
    }
}
