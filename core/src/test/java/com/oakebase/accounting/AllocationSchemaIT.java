package com.oakebase.accounting;

import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code accounting.allocation} as the database enforces it (core plan 43, X3), by raw SQL that bypasses every service: it is
 * append-only, an allocation must match a debit item against a credit item of one party on its control account, no line is
 * ever matched for more than it carries - proved with two real transactions racing at COMMIT - and an undo must repeat the
 * match in full and happens once. The service checks all of this first; this is the guarantee behind it.
 */
@DisplayName("allocation table")
class AllocationSchemaIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private javax.sql.DataSource dataSource;

    private final AtomicInteger counter = new AtomicInteger();
    private UUID organization;
    private UUID ar;
    private UUID bank;
    private UUID period;
    private UUID customer;
    private UUID otherCustomer;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Alloc Co') RETURNING id",
                UUID.class, UniqueCode.of("AL"));
        ar = account("1200", "AR_CONTROL");
        bank = account("1000", "BANK");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, year);
        customer = UUID.randomUUID();
        otherCustomer = UUID.randomUUID();
    }

    private UUID account(String code, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, 'Account', 'ASSET', 'DEBIT', ?) RETURNING id
                """, UUID.class, organization, code, role);
    }

    /** The two lines of a balanced entry, inserted in one statement so the deferred balance trigger passes. */
    private record Entry(UUID debitLine, UUID creditLine) {
    }

    /** Dr {@code dr} / Cr {@code cr} for {@code amount}; the receivable side names {@code customerId}. */
    private Entry entry(UUID dr, UUID cr, String amount, UUID customerOnDebit, UUID customerOnCredit) {
        Map<String, Object> row = jdbc.queryForMap("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES (?, ?, ?, now(), 'MANUAL') RETURNING id
                ), d AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, 1, ?::uuid, ?::numeric, 0, ?::uuid FROM e RETURNING id
                ), c AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, 2, ?::uuid, 0, ?::numeric, ?::uuid FROM e RETURNING id
                )
                SELECT d.id AS debit_line, c.id AS credit_line FROM d, c
                """, "A-" + counter.incrementAndGet(), organization, period, dr, amount, customerOnDebit, cr, amount, customerOnCredit);
        return new Entry((UUID) row.get("debit_line"), (UUID) row.get("credit_line"));
    }

    /** An invoice (Dr AR customer / Cr bank) of {@code amount}: its debit line is the open item. */
    private UUID invoice(String amount, UUID forCustomer) {
        return entry(ar, bank, amount, forCustomer, null).debitLine();
    }

    /** A receipt (Dr bank / Cr AR customer) of {@code amount}: its credit line is the open item. */
    private UUID receipt(String amount, UUID forCustomer) {
        return entry(bank, ar, amount, null, forCustomer).creditLine();
    }

    private UUID allocate(String kind, UUID unapplyOf, UUID debitLine, UUID creditLine, String amount, UUID party, UUID account) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id,
                                                   credit_line_id, amount, kind, unapply_of_id)
                VALUES (?, 'CUSTOMER', ?, ?, ?, ?, ?::numeric, ?, ?) RETURNING id
                """, UUID.class, organization, party, account, debitLine, creditLine, amount, kind, unapplyOf);
    }

    private UUID apply(UUID invoiceLine, UUID receiptLine, String amount) {
        return allocate("APPLY", null, invoiceLine, receiptLine, amount, customer, ar);
    }

    private int live() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.live_allocation WHERE organization_id = ?", Integer.class, organization);
    }

    // ---------------------------------------------------------------- append-only, live view

    @Test
    @DisplayName("the ledger of matches is append-only: no UPDATE and no DELETE reaches it (rule 3)")
    void appendOnly() {
        UUID id = apply(invoice("1000", customer), receipt("400", customer), "400");

        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.allocation SET amount = 1 WHERE id = ?", id)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM accounting.allocation WHERE id = ?", id)).hasMessageContaining("append-only");
        assertThat(jdbc.queryForObject("SELECT amount FROM accounting.allocation WHERE id = ?", java.math.BigDecimal.class, id))
                .isEqualByComparingTo("400");
    }

    @Test
    @DisplayName("a match is live until it is undone; an undo repeats it in full, happens once, and frees the items to be matched again")
    void applyAndUnapply() {
        UUID invoice = invoice("1000", customer);
        UUID receipt = receipt("400", customer);
        UUID first = apply(invoice, receipt, "400");
        assertThat(live()).isEqualTo(1);

        assertThatThrownBy(() -> allocate("UNAPPLY", first, invoice, receipt, "300", customer, ar))
                .as("an undo must repeat the match in full").hasMessageContaining("repeat, in full");
        assertThatThrownBy(() -> allocate("UNAPPLY", first, receipt, invoice, "400", customer, ar))
                .as("and on the same lines").hasMessageContaining("debit item must be a debit line");
        UUID undo = allocate("UNAPPLY", first, invoice, receipt, "400", customer, ar);
        assertThat(undo).isNotNull();
        assertThat(live()).as("neither the match nor its undo is live").isZero();

        assertThatThrownBy(() -> allocate("UNAPPLY", first, invoice, receipt, "400", customer, ar))
                .as("an undo happens once").hasMessageContaining("allocation_unapply_once_idx");
    }

    @Test
    @DisplayName("an undo of an undo is refused; after an undo the same items match again")
    void undoOfUndoAndRematch() {
        UUID invoice = invoice("1000", customer);
        UUID receipt = receipt("400", customer);
        UUID first = apply(invoice, receipt, "400");
        UUID undo = allocate("UNAPPLY", first, invoice, receipt, "400", customer, ar);

        // origin.kind must be APPLY: repeating the undo's own row is not a valid undo (the trigger names it)
        assertThatThrownBy(() -> allocate("UNAPPLY", undo, invoice, receipt, "400", customer, ar))
                .hasMessageContaining("repeat, in full");
        apply(invoice, receipt, "400");
        assertThat(live()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- what may be matched

    @Test
    @DisplayName("a debit item must be a debit line and a credit item a credit line")
    void sidesMustAgree() {
        UUID invoice = invoice("1000", customer);
        UUID receipt = receipt("400", customer);

        assertThatThrownBy(() -> apply(receipt, invoice, "100")).hasMessageContaining("debit item must be a debit line");
        assertThat(live()).isZero();
    }

    @Test
    @DisplayName("both items must be on the named control account, and both must name the named party")
    void accountAndPartyMustAgree() {
        UUID invoice = invoice("1000", customer);
        UUID receiptOfOther = receipt("400", otherCustomer);
        UUID ordinaryDebit = entry(bank, ar, "50", null, customer).debitLine();   // a bank line, not a receivable

        assertThatThrownBy(() -> apply(invoice, receiptOfOther, "100")).hasMessageContaining("must name the party");
        assertThatThrownBy(() -> allocate("APPLY", null, ordinaryDebit, receipt("50", customer), "10", customer, ar))
                .hasMessageContaining("must be on the control account");
        assertThatThrownBy(() -> allocate("APPLY", null, invoice, receipt("50", customer), "10", otherCustomer, ar))
                .hasMessageContaining("must name the party");
        assertThat(live()).isZero();
    }

    @Test
    @DisplayName("the control account must belong to the allocation's organization")
    void organizationMustAgree() {
        UUID elsewhere = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Other') RETURNING id",
                UUID.class, UniqueCode.of("AO"));
        UUID invoice = invoice("1000", customer);
        UUID receipt = receipt("400", customer);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id, credit_line_id, amount)
                VALUES (?, 'CUSTOMER', ?, ?, ?, ?, 100)
                """, elsewhere, customer, ar, invoice, receipt)).hasMessageContaining("another organization");
    }

    @Test
    @DisplayName("the plain constraints: a positive amount, two different lines, a known kind and party type, kind and undo agree")
    void plainConstraints() {
        UUID invoice = invoice("1000", customer);
        UUID receipt = receipt("400", customer);

        assertThatThrownBy(() -> apply(invoice, receipt, "0")).hasMessageContaining("allocation_amount_positive");
        assertThatThrownBy(() -> apply(invoice, receipt, "-5")).hasMessageContaining("allocation_amount_positive");
        assertThatThrownBy(() -> apply(invoice, invoice, "5")).hasMessageContaining("allocation_distinct_lines");
        assertThatThrownBy(() -> allocate("MAYBE", null, invoice, receipt, "5", customer, ar)).hasMessageContaining("allocation_kind_valid");
        assertThatThrownBy(() -> allocate("UNAPPLY", null, invoice, receipt, "5", customer, ar)).hasMessageContaining("allocation_unapply_pair");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id, credit_line_id, amount)
                VALUES (?, 'EMPLOYEE', ?, ?, ?, ?, 5)
                """, organization, customer, ar, invoice, receipt)).hasMessageContaining("allocation_party_type_valid");
    }

    // ---------------------------------------------------------------- never more than a line carries

    @Test
    @DisplayName("a line is never matched for more than it carries - across several matches, on either side")
    void neverMoreThanALineCarries() {
        UUID invoice = invoice("1000", customer);
        UUID r1 = receipt("600", customer);
        UUID r2 = receipt("600", customer);
        UUID r3 = receipt("200", customer);
        apply(invoice, r1, "600");

        assertThatThrownBy(() -> apply(invoice, r2, "500")).as("the invoice has 400 left").hasMessageContaining("more than it carries");
        apply(invoice, r2, "400");
        assertThatThrownBy(() -> apply(invoice, r3, "1")).as("the invoice is fully matched").hasMessageContaining("more than it carries");

        UUID other = invoice("5000", customer);
        assertThatThrownBy(() -> apply(other, r1, "1")).as("the receipt is fully used").hasMessageContaining("more than it carries");
        assertThat(live()).isEqualTo(2);
    }

    @Test
    @DisplayName("two transactions racing for the last of an invoice: the second one's commit-time check waits for the first one's locks, then sees its row and refuses (proves the lock itself)")
    void racingForTheLastOfAnInvoice() throws Exception {
        UUID invoice = invoice("100", customer);
        UUID r1 = receipt("60", customer);
        UUID r2 = receipt("60", customer);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            // Each side has inserted its match; neither can see the other's uncommitted row.
            insertOn(first, invoice, r1, "60");
            insertOn(second, invoice, r2, "60");
            execute(first, "SET lock_timeout = '10s'");

            // The first runs its commit-time check now: it takes the line locks and holds them until it commits.
            execute(first, "SET CONSTRAINTS ALL IMMEDIATE");
            Future<String> secondOutcome = pool.submit(() -> {
                try {
                    execute(second, "SET CONSTRAINTS ALL IMMEDIATE");      // must wait for the first's locks
                    second.commit();
                    return "committed";
                } catch (SQLException e) {
                    second.rollback();
                    return "refused: " + e.getMessage();
                }
            });

            Thread.sleep(1500);
            assertThat(secondOutcome.isDone()).as("the second check is waiting for the first's locks, not racing past them").isFalse();
            first.commit();
            String outcome = secondOutcome.get(20, TimeUnit.SECONDS);

            assertThat(outcome).as("having waited, it sees the first's committed row").contains("more than it carries");
            assertThat(live()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private void insertOn(Connection connection, UUID invoiceLine, UUID receiptLine, String amount) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id, debit_line_id,
                                                   credit_line_id, amount)
                VALUES (?, 'CUSTOMER', ?, ?, ?, ?, ?::numeric)
                """)) {
            statement.setObject(1, organization);
            statement.setObject(2, customer);
            statement.setObject(3, ar);
            statement.setObject(4, invoiceLine);
            statement.setObject(5, receiptLine);
            statement.setString(6, amount);
            statement.executeUpdate();
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
