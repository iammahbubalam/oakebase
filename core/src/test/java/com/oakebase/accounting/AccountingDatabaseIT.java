package com.oakebase.accounting;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The database twins of the {@code JournalEntry} invariants, exercised by raw SQL that bypasses the
 * aggregate — <strong>test 7</strong> (append-only) plus the deferred balance trigger, the
 * debit-xor-credit and one-partner CHECKs, and reverse-once.
 */
@DisplayName("accounting database constraints")
class AccountingDatabaseIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;

    private UUID organization;
    private UUID account;
    private UUID period;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'DB Co') RETURNING id
                """, UUID.class, unique("DB"));
        account = jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, is_postable)
                VALUES (?, '1000', 'Bank', 'ASSET', 'DEBIT', true) RETURNING id
                """, UUID.class, organization);
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, year);
    }

    /** A balanced entry with two lines, inserted in one statement so the deferred trigger passes. */
    private UUID insertBalancedEntry(String entryNo) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES (?, ?, ?, now(), 'MANUAL') RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, v.line_no, ?::uuid, v.debit, v.credit
                    FROM e, (VALUES (1, 100::numeric, 0::numeric), (2, 0::numeric, 100::numeric))
                             AS v(line_no, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, entryNo, organization, period, account);
    }

    /** A reversal entry with two balanced lines mirroring {@code insertBalancedEntry} — a real
     *  reversal always has lines; a header-only one would (correctly, now) never survive commit. */
    private UUID insertReversalEntry(String entryNo, UUID reversalOfId) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, reversal_of_id)
                    VALUES (?, ?, ?, now(), 'REVERSAL', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, v.line_no, ?::uuid, v.debit, v.credit
                    FROM e, (VALUES (1, 0::numeric, 100::numeric), (2, 100::numeric, 0::numeric))
                             AS v(line_no, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, entryNo, organization, period, reversalOfId, account);
    }

    @Test
    @DisplayName("test 7 — journal_entry and journal_line reject UPDATE and DELETE")
    void ledgerIsAppendOnly() {
        UUID entryId = insertBalancedEntry("X-1");
        UUID lineId = jdbc.queryForObject(
                "SELECT id FROM accounting.journal_line WHERE journal_entry_id = ? ORDER BY line_no LIMIT 1",
                UUID.class, entryId);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE accounting.journal_entry SET memo = 'tampered' WHERE id = ?", entryId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM accounting.journal_entry WHERE id = ?", entryId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE accounting.journal_line SET debit = 999 WHERE id = ?", lineId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM accounting.journal_line WHERE id = ?", lineId))
                .hasMessageContaining("append-only");

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM accounting.journal_entry WHERE id = ?", Long.class, entryId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("the deferred trigger fails at COMMIT when an entry has only one line")
    void deferredTriggerRejectsTooFewLines() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            UUID entryId = jdbc.queryForObject("""
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('X-2', ?, ?, now(), 'MANUAL') RETURNING id
                    """, UUID.class, organization, period);
            jdbc.update("""
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    VALUES (?, 1, ?, 100, 0)
                    """, entryId, account);
        })).hasMessageContaining("at least 2");
    }

    @Test
    @DisplayName("the deferred trigger fails at COMMIT when debits and credits differ")
    void deferredTriggerRejectsUnbalanced() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            UUID entryId = jdbc.queryForObject("""
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('X-3', ?, ?, now(), 'MANUAL') RETURNING id
                    """, UUID.class, organization, period);
            jdbc.update("""
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    VALUES (?, 1, ?, 100, 0), (?, 2, ?, 0, 90)
                    """, entryId, account, entryId, account);
        })).hasMessageContaining("unbalanced");
    }

    @Test
    @DisplayName("a line with both a debit and a credit is refused by CHECK")
    void debitXorCreditCheck() {
        // Both statements share one explicit transaction: the immediate CHECK violation on the
        // second aborts it before COMMIT, so the entry header (which alone has zero lines) never
        // reaches the deferred journal_entry_has_lines trigger at all.
        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            UUID entryId = jdbc.queryForObject("""
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('X-4', ?, ?, now(), 'MANUAL') RETURNING id
                    """, UUID.class, organization, period);
            jdbc.update("""
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    VALUES (?, 1, ?, 100, 100)
                    """, entryId, account);
        })).hasMessageContaining("journal_line_debit_xor_credit");
    }

    @Test
    @DisplayName("a line tagged with both a customer and a supplier is refused by CHECK")
    void onePartnerCheck() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            UUID entryId = jdbc.queryForObject("""
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('X-5', ?, ?, now(), 'MANUAL') RETURNING id
                    """, UUID.class, organization, period);
            jdbc.update("""
                    INSERT INTO accounting.journal_line
                        (journal_entry_id, line_no, account_id, debit, credit, customer_id, supplier_id)
                    VALUES (?, 1, ?, 100, 0, gen_random_uuid(), gen_random_uuid())
                    """, entryId, account);
        })).hasMessageContaining("journal_line_one_partner");
    }

    @Test
    @DisplayName("an entry can be reversed at most once — the unique index enforces it")
    void reverseOnce() {
        UUID original = insertBalancedEntry("X-6");
        insertReversalEntry("X-6R", original);

        assertThatThrownBy(() -> insertReversalEntry("X-6R2", original))
                .hasMessageContaining("journal_entry_reversal_once_idx");
    }

    @Test
    @DisplayName("a fiscal period number outside 1-12 is refused by CHECK")
    void fiscalPeriodNoValid() {
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2027-2028', DATE '2027-07-01', DATE '2028-06-30') RETURNING id
                """, UUID.class, organization);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 13, DATE '2027-07-01', DATE '2027-07-31')
                """, year))
                .hasMessageContaining("fiscal_period_no_valid");
    }

    @Test
    @DisplayName("a role already mapped to another account in the same organization is refused by CHECK")
    void accountRoleUnique() {
        jdbc.update("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, '1200', 'AR', 'ASSET', 'DEBIT', 'AR_CONTROL', true)
                """, organization);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, '1201', 'AR 2', 'ASSET', 'DEBIT', 'AR_CONTROL', true)
                """, organization))
                .hasMessageContaining("account_role_unique");
    }

    @Test
    @DisplayName("test 8's database twin — two fiscal years covering the same date cannot both exist")
    void fiscalYearNoOverlap() {
        // seed() already created 2026-07-01..2027-06-30 for this organization; a differently
        // labelled year overlapping it must still be rejected, by the exclusion constraint rather
        // than the (label-only) unique constraint.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2027', DATE '2027-01-01', DATE '2027-12-31')
                """, organization))
                .hasMessageContaining("fiscal_year_no_overlap");
    }

    @Test
    @DisplayName("plan 13 — payment_allocation rejects UPDATE and DELETE")
    void paymentAllocationIsAppendOnly() {
        UUID paymentEntry = insertBalancedEntry("X-8P");
        UUID invoiceEntry = insertBalancedEntry("X-8I");
        UUID allocationId = jdbc.queryForObject("""
                INSERT INTO accounting.payment_allocation
                    (payment_journal_entry_id, invoice_journal_entry_id, amount, currency_code)
                VALUES (?, ?, 100, 'BDT') RETURNING id
                """, UUID.class, paymentEntry, invoiceEntry);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE accounting.payment_allocation SET amount = 1 WHERE id = ?", allocationId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM accounting.payment_allocation WHERE id = ?", allocationId))
                .hasMessageContaining("append-only");

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM accounting.payment_allocation WHERE id = ?", Long.class, allocationId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("the deferred trigger fails at COMMIT when an entry has zero lines at all")
    void deferredTriggerRejectsZeroLines() {
        // assert_entry_balanced() fires per journal_line insert and structurally cannot see this
        // case; assert_entry_has_lines() (fired per journal_entry insert) is the twin that does.
        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO accounting.journal_entry
                    (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                VALUES ('X-7', ?, ?, now(), 'MANUAL')
                """, organization, period)))
                .hasMessageContaining("at least 2");
    }
}
