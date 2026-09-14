package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    private static final RowMapper<TrialBalanceRow> TRIAL_BALANCE_ROW = (rs, n) -> {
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
    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository entries;

    LedgerQueryImpl(JdbcTemplate jdbc, LedgerAccountRepository accounts,
                    JournalEntryRepository entries) {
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
        return entries.findBySourceDocTypeAndSourceDocIdOrderByOccurredAtAsc(sourceDocType, sourceDocId)
                .stream()
                .map(PostingServiceImpl::toView)
                .toList();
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
    public BigDecimal outstandingPayable(UUID organizationId, UUID supplierId) {
        return jdbc.queryForObject(PAYABLE_SQL, BigDecimal.class, organizationId, supplierId);
    }
}
