package com.oakebase.accounting;

import com.oakebase.support.UniqueCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A small set of books written with raw SQL, so a test's fixture is not built by the code it tests: one organization with one
 * fiscal period that covers every date a test uses, the control and money accounts, and entries whose lines are given leg by leg.
 * Each entry goes in with one statement, so the deferred balance check passes.
 */
final class LedgerFixture {

    /** One line of an entry. A party tag fills the universal party reference through the database trigger. */
    record Leg(UUID account, String debit, String credit, UUID customer, UUID supplier, String dueOn) {

        static Leg debit(UUID account, String amount) {
            return new Leg(account, amount, "0", null, null, null);
        }

        static Leg credit(UUID account, String amount) {
            return new Leg(account, "0", amount, null, null, null);
        }

        Leg forCustomer(UUID customer) {
            return new Leg(account, debit, credit, customer, supplier, dueOn);
        }

        Leg forSupplier(UUID supplier) {
            return new Leg(account, debit, credit, customer, supplier, dueOn);
        }

        Leg dueOn(String isoDate) {
            return new Leg(account, debit, credit, customer, supplier, isoDate);
        }
    }

    final JdbcTemplate jdbc;
    final UUID organization;
    final UUID period;
    final UUID ar;
    final UUID ap;
    final UUID bank;
    final UUID revenue;
    final UUID expense;

    LedgerFixture(JdbcTemplate jdbc, String codePrefix) {
        this.jdbc = jdbc;
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Fixture Co') RETURNING id",
                UUID.class, UniqueCode.of(codePrefix));
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, 'all', DATE '2020-01-01', DATE '2099-12-31') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2020-01-01', DATE '2099-12-31') RETURNING id
                """, UUID.class, year);
        ar = account("1200", "AR Control", "ASSET", "DEBIT", "AR_CONTROL");
        ap = account("2000", "AP Control", "LIABILITY", "CREDIT", "AP_CONTROL");
        bank = account("1000", "Bank", "ASSET", "DEBIT", "BANK");
        revenue = account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        expense = account("5100", "Purchases", "EXPENSE", "DEBIT", null);
    }

    private UUID account(String code, String name, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, ?, ?, ?, ?, ?, true) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role);
    }

    /** One balanced entry for a document, in one statement. */
    UUID entry(String docType, UUID docId, Instant occurredAt, Leg... legs) {
        List<Object> args = new ArrayList<>(List.of(UniqueCode.of("JE"), organization, period, Timestamp.from(occurredAt), docType, docId));
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < legs.length; i++) {
            Leg leg = legs[i];
            values.append(i == 0 ? "" : ", ").append("(?::int, ?::uuid, ?::numeric, ?::numeric, ?::uuid, ?::uuid, ?::date)");
            args.add(i + 1);
            args.add(leg.account());
            args.add(new BigDecimal(leg.debit()));
            args.add(new BigDecimal(leg.credit()));
            args.add(leg.customer());
            args.add(leg.supplier());
            args.add(leg.dueOn() == null ? null : java.sql.Date.valueOf(leg.dueOn()));
        }
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id, supplier_id, due_on)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id, x.supplier_id, x.due_on
                    FROM e, (VALUES %s) AS x(line_no, account_id, debit, credit, customer_id, supplier_id, due_on)
                    RETURNING 1
                )
                SELECT id FROM e
                """.formatted(values), UUID.class, args.toArray());
    }

    /** A sales invoice: Dr receivable (the customer), Cr revenue. */
    UUID invoice(UUID docId, UUID customer, String amount, Instant when) {
        return entry("SALES_INVOICE", docId, when, Leg.debit(ar, amount).forCustomer(customer), Leg.credit(revenue, amount));
    }

    /** A receipt: Dr bank, Cr receivable (the customer). */
    UUID receipt(UUID docId, UUID customer, String amount, Instant when) {
        return entry("RECEIPT", docId, when, Leg.debit(bank, amount), Leg.credit(ar, amount).forCustomer(customer));
    }

    /** A supplier's bill: Dr purchases, Cr payable (the supplier). */
    UUID bill(UUID docId, UUID supplier, String amount, Instant when) {
        return entry("SUPPLIER_INVOICE", docId, when, Leg.debit(expense, amount), Leg.credit(ap, amount).forSupplier(supplier));
    }

    /** A payment to a supplier: Dr payable (the supplier), Cr bank. */
    UUID payment(UUID docId, UUID supplier, String amount, Instant when) {
        return entry("PAYMENT", docId, when, Leg.debit(ap, amount).forSupplier(supplier), Leg.credit(bank, amount));
    }

    /** The reversing mirror of an entry, with the lines' sides swapped - written as the posting code writes it. */
    UUID reverse(UUID entryId) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id, reversal_of_id)
                    SELECT ?, o.organization_id, o.fiscal_period_id, o.occurred_at, 'REVERSAL', o.source_doc_id, o.id
                    FROM accounting.journal_entry o WHERE o.id = ? RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id, supplier_id)
                    SELECT e.id, jl.line_no, jl.account_id, jl.credit, jl.debit, jl.customer_id, jl.supplier_id
                    FROM e, accounting.journal_line jl WHERE jl.journal_entry_id = ? RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, UniqueCode.of("RV"), entryId, entryId);
    }

    /**
     * Matches the party's debit item on one entry against its credit item on another, for an amount - raw SQL, so a read test
     * does not depend on the engine that writes matches. The first debit line and the first credit line on the party's control
     * account are used.
     */
    UUID match(UUID debitEntry, UUID creditEntry, String amount) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id, credit_line_id, amount)
                SELECT a.organization_id, d.party_type, d.party_id, d.account_id, d.id, c.id, ?::numeric
                FROM accounting.journal_line d
                JOIN accounting.journal_line c ON c.account_id = d.account_id AND c.party_id = d.party_id
                JOIN accounting.account a ON a.id = d.account_id
                WHERE d.journal_entry_id = ? AND c.journal_entry_id = ? AND d.debit > 0 AND c.credit > 0
                  AND a.role IN ('AR_CONTROL', 'AP_CONTROL')
                ORDER BY d.line_no, c.line_no LIMIT 1
                RETURNING id
                """, UUID.class, amount, debitEntry, creditEntry);
    }

    /** Takes a match back, as the engine does: a row that repeats it. */
    void undo(UUID allocationId) {
        jdbc.update("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id, credit_line_id,
                                                   amount, kind, unapply_of_id)
                SELECT organization_id, party_type, party_id, control_account_id, debit_line_id, credit_line_id, amount, 'UNAPPLY', id
                FROM accounting.allocation WHERE id = ?
                """, allocationId);
    }

    /** Sets an organization-wide setting directly, as the settings screen's save does. */
    void setting(String key, String jsonValue) {
        jdbc.update("""
                INSERT INTO platform.setting_value (organization_id, setting_key, scope_type, scope_id, value)
                VALUES (?, ?, 'ORGANIZATION', ?, ?::jsonb)
                """, organization, key, organization, jsonValue);
    }

    /** What a party's lines on an entry still have open, from the raw tables: carried minus the matches in force. */
    BigDecimal openOn(UUID entryId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(GREATEST(l.debit, l.credit)
                       - COALESCE((SELECT SUM(x.amount) FROM accounting.live_allocation x WHERE x.debit_line_id = l.id OR x.credit_line_id = l.id), 0)), 0)
                FROM accounting.journal_line l JOIN accounting.account a ON a.id = l.account_id
                WHERE l.journal_entry_id = ? AND a.role IN ('AR_CONTROL', 'AP_CONTROL')
                """, BigDecimal.class, entryId);
    }

    int allocationRows() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ?", Integer.class, organization);
    }

    int liveAllocations() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.live_allocation WHERE organization_id = ?", Integer.class, organization);
    }
}
