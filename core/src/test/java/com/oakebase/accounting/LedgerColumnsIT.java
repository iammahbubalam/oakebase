package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.JournalEntryKind;
import com.oakebase.accounting.api.type.PostingRestriction;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The ledger's new columns and the database half of the system-only rule (core plan 43, X0), exercised by raw SQL that
 * bypasses every aggregate and service - so a fixture the code under test built cannot agree with a bug in it.
 *
 * <p>Proves: the trigger and {@code AccountRole.isControl()} name the same roles; a control account cannot be loosened
 * by any write; the universal party reference follows the typed tags whoever inserts; each new CHECK refuses what it
 * should and accepts what it must; an old-style insert leaves every new column empty; and the append-only guards
 * still hold over the new columns.
 */
@DisplayName("ledger columns added ahead of their users")
class LedgerColumnsIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private final AtomicInteger counter = new AtomicInteger();
    private UUID organization;
    private UUID bank;
    private UUID period;
    private UUID customer;
    private UUID supplier;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject(
                "INSERT INTO organization.organization (code, name) VALUES (?, 'Cols Co') RETURNING id",
                UUID.class, UniqueCode.of("CC"));
        bank = account("1000", null);
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, year);
        customer = UUID.randomUUID();
        supplier = UUID.randomUUID();
    }

    private UUID account(String code, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, 'Account', 'ASSET', 'DEBIT', ?) RETURNING id
                """, UUID.class, organization, code, role);
    }

    private String restrictionOf(UUID account) {
        return jdbc.queryForObject("SELECT posting_restriction FROM accounting.account WHERE id = ?", String.class, account);
    }

    /**
     * A balanced two-line entry in one statement (so the deferred balance trigger passes). {@code entryColumns} /
     * {@code entryValues} and {@code lineColumns} / {@code lineValues} are SQL fragments, each starting with a comma,
     * added to the entry and to its first line (debit 100).
     */
    private UUID insertEntry(String entryColumns, String entryValues, String lineColumns, String lineValues) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type %s)
                    VALUES (?, ?, ?, now(), 'MANUAL' %s) RETURNING id
                ), l1 AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit %s)
                    SELECT e.id, 1, ?::uuid, 100, 0 %s FROM e
                ), l2 AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, 2, ?::uuid, 0, 100 FROM e
                )
                SELECT id FROM e
                """.formatted(entryColumns, entryValues, lineColumns, lineValues),
                UUID.class, "C-" + counter.incrementAndGet(), organization, period, bank, bank);
    }

    private UUID insertPlainEntry() {
        return insertEntry("", "", "", "");
    }

    private UUID insertEntryWithLine(String lineColumns, String lineValues) {
        return insertEntry("", "", lineColumns, lineValues);
    }

    private Map<String, Object> firstLine(UUID entry) {
        return jdbc.queryForMap("SELECT * FROM accounting.journal_line WHERE journal_entry_id = ? AND line_no = 1", entry);
    }

    // ---------------------------------------------------------------- the system-only rule, database half

    @Test
    @DisplayName("the trigger and AccountRole.isControl() name the same accounts - every role, inserted by raw SQL")
    void triggerAndEnumAgree() {
        for (AccountRole role : AccountRole.values()) {
            UUID account = account("R" + role.ordinal(), role.name());

            assertThat(restrictionOf(account)).as(role.name())
                    .isEqualTo((role.isControl() ? PostingRestriction.SYSTEM_ONLY : PostingRestriction.ANY).name());
        }
    }

    @Test
    @DisplayName("no write can loosen a control account: not an explicit ANY, not clearing the role, not changing it")
    void controlAccountsCannotBeLoosened() {
        UUID receivable = account("1200", "AR_CONTROL");

        jdbc.update("UPDATE accounting.account SET posting_restriction = 'ANY' WHERE id = ?", receivable);
        assertThat(restrictionOf(receivable)).as("explicit ANY").isEqualTo("SYSTEM_ONLY");

        jdbc.update("UPDATE accounting.account SET role = NULL WHERE id = ?", receivable);
        assertThat(restrictionOf(receivable)).as("role cleared").isEqualTo("SYSTEM_ONLY");

        jdbc.update("UPDATE accounting.account SET role = 'BANK', posting_restriction = 'ANY' WHERE id = ?", receivable);
        assertThat(restrictionOf(receivable)).as("role changed to an ordinary one").isEqualTo("SYSTEM_ONLY");

        UUID forced = jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role, posting_restriction)
                VALUES (?, '1250', 'Forced', 'ASSET', 'DEBIT', 'AP_CONTROL', 'ANY') RETURNING id
                """, UUID.class, organization);
        assertThat(restrictionOf(forced)).as("inserted as ANY with a control role").isEqualTo("SYSTEM_ONLY");
    }

    @Test
    @DisplayName("an ordinary account is ANY until it takes a control role, and an explicit tightening sticks")
    void ordinaryAccountsTightenOnly() {
        assertThat(restrictionOf(bank)).isEqualTo("ANY");

        jdbc.update("UPDATE accounting.account SET role = 'INVENTORY' WHERE id = ?", bank);
        assertThat(restrictionOf(bank)).isEqualTo("SYSTEM_ONLY");

        UUID tight = jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, posting_restriction)
                VALUES (?, '1300', 'Tight', 'ASSET', 'DEBIT', 'SYSTEM_ONLY') RETURNING id
                """, UUID.class, organization);
        jdbc.update("UPDATE accounting.account SET posting_restriction = 'ANY' WHERE id = ?", tight);
        assertThat(restrictionOf(tight)).isEqualTo("SYSTEM_ONLY");

        UUID ordinary = account("1400", null);
        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.account SET posting_restriction = 'MAYBE' WHERE id = ?", ordinary))
                .as("a value outside the two known ones, on an account the trigger leaves alone")
                .hasMessageContaining("account_posting_restriction_valid");
    }

    // ---------------------------------------------------------------- the universal party reference

    @Test
    @DisplayName("the party reference follows the typed tags whoever inserts the line - a writer cannot contradict it")
    void partyFollowsTheTypedTags() {
        UUID forCustomer = insertEntryWithLine(", customer_id", ", '" + customer + "'::uuid");
        UUID forSupplier = insertEntryWithLine(", supplier_id", ", '" + supplier + "'::uuid");
        UUID forNobody = insertPlainEntry();
        UUID contradicted = insertEntryWithLine(", customer_id, party_type, party_id",
                ", '" + customer + "'::uuid, 'SUPPLIER', '" + UUID.randomUUID() + "'::uuid");

        assertThat(firstLine(forCustomer)).containsEntry("party_type", "CUSTOMER").containsEntry("party_id", customer);
        assertThat(firstLine(forSupplier)).containsEntry("party_type", "SUPPLIER").containsEntry("party_id", supplier);
        assertThat(firstLine(forNobody)).containsEntry("party_type", null).containsEntry("party_id", null);
        assertThat(firstLine(contradicted)).as("the typed tag wins")
                .containsEntry("party_type", "CUSTOMER").containsEntry("party_id", customer);
    }

    @Test
    @DisplayName("a party the typed columns cannot name is kept as the writer gave it")
    void partyWithoutTypedTagIsKept() {
        UUID other = UUID.randomUUID();

        UUID entry = insertEntryWithLine(", party_type, party_id", ", 'SUPPLIER', '" + other + "'::uuid");

        assertThat(firstLine(entry)).containsEntry("party_type", "SUPPLIER").containsEntry("party_id", other);
    }

    // ---------------------------------------------------------------- an old-style insert changes nothing

    @Test
    @DisplayName("a line and entry inserted the old way leave every new column empty, and the defaults as they were")
    void oldInsertsAreUnchanged() {
        UUID entry = insertPlainEntry();

        Map<String, Object> line = firstLine(entry);
        for (String column : List.of("transaction_currency", "transaction_debit", "transaction_credit", "exchange_rate",
                "tax_code_id", "tax_base", "due_on", "related_party_id", "party_type", "party_id", "determination_rule_id")) {
            assertThat(line).as(column).containsEntry(column, null);
        }
        Map<String, Object> header = jdbc.queryForMap("SELECT * FROM accounting.journal_entry WHERE id = ?", entry);
        assertThat(header).containsEntry("entry_kind", "NORMAL")
                .containsEntry("posting_template_key", null).containsEntry("posting_template_version", null);
        assertThat(line).containsEntry("currency_code", "BDT");
    }

    // ---------------------------------------------------------------- each new CHECK, both ways

    @Test
    @DisplayName("an amount in a foreign currency is all four columns or none, with a positive rate and sides that agree")
    void foreignAmountChecks() {
        String columns = ", transaction_currency, transaction_debit, transaction_credit, exchange_rate";

        UUID accepted = insertEntryWithLine(columns, ", 'USD', 1.00, 0, 100.0000000000");
        assertThat(firstLine(accepted)).containsEntry("transaction_currency", "USD");

        assertThatThrownBy(() -> insertEntryWithLine(", transaction_currency", ", 'USD'"))
                .as("a currency alone").hasMessageContaining("journal_line_foreign_amount");
        assertThatThrownBy(() -> insertEntryWithLine(columns, ", 'USD', 1.00, 0, 0"))
                .as("a zero rate").hasMessageContaining("journal_line_foreign_amount");
        assertThatThrownBy(() -> insertEntryWithLine(columns, ", 'USD', 0, 1.00, 100"))
                .as("the foreign side disagrees with the debit").hasMessageContaining("journal_line_foreign_amount");
        assertThatThrownBy(() -> insertEntryWithLine(columns, ", 'USD', 1.00, 1.00, 100"))
                .as("both foreign sides").hasMessageContaining("journal_line_foreign_amount");
        assertThatThrownBy(() -> insertEntryWithLine(columns, ", 'USD', 0, 0, 100"))
                .as("neither foreign side").hasMessageContaining("journal_line_foreign_amount");
    }

    @Test
    @DisplayName("a tax base needs its tax code")
    void taxBaseNeedsItsCode() {
        UUID taxCode = UUID.randomUUID();
        UUID accepted = insertEntryWithLine(", tax_code_id, tax_base", ", '" + taxCode + "'::uuid, 87.0000");
        assertThat((java.math.BigDecimal) firstLine(accepted).get("tax_base")).isEqualByComparingTo("87");
        assertThat(firstLine(accepted)).containsEntry("tax_code_id", taxCode);
        insertEntryWithLine(", tax_code_id", ", '" + UUID.randomUUID() + "'::uuid");

        assertThatThrownBy(() -> insertEntryWithLine(", tax_base", ", 87.0000"))
                .hasMessageContaining("journal_line_tax_base_needs_code");
    }

    @Test
    @DisplayName("a due date belongs to a line that names a party")
    void dueDateNeedsAParty() {
        UUID accepted = insertEntryWithLine(", customer_id, due_on", ", '" + customer + "'::uuid, DATE '2026-08-15'");
        assertThat(firstLine(accepted).get("due_on")).hasToString("2026-08-15");

        assertThatThrownBy(() -> insertEntryWithLine(", due_on", ", DATE '2026-08-15'"))
                .hasMessageContaining("journal_line_due_needs_party");
    }

    @Test
    @DisplayName("the party reference is a pair of a known type and an id")
    void partyPairChecks() {
        assertThatThrownBy(() -> insertEntryWithLine(", party_type", ", 'CUSTOMER'"))
                .as("a type with no id").hasMessageContaining("journal_line_party_pair");
        assertThatThrownBy(() -> insertEntryWithLine(", party_id", ", '" + UUID.randomUUID() + "'::uuid"))
                .as("an id with no type").hasMessageContaining("journal_line_party_pair");
        assertThatThrownBy(() -> insertEntryWithLine(", party_type, party_id", ", 'EMPLOYEE', '" + UUID.randomUUID() + "'::uuid"))
                .as("a type nothing knows yet").hasMessageContaining("journal_line_party_type_valid");
    }

    @Test
    @DisplayName("a posting template is named with its version, and the kind of entry is one of the known kinds")
    void entryChecks() {
        UUID templated = insertEntry(", posting_template_key, posting_template_version", ", 'sales.invoice', 3", "", "");
        assertThat(jdbc.queryForObject("SELECT posting_template_version FROM accounting.journal_entry WHERE id = ?",
                Integer.class, templated)).isEqualTo(3);
        for (JournalEntryKind kind : JournalEntryKind.values()) {
            UUID entry = insertEntry(", entry_kind", ", '" + kind.name() + "'", "", "");
            assertThat(jdbc.queryForObject("SELECT entry_kind FROM accounting.journal_entry WHERE id = ?", String.class, entry))
                    .as("every enum value is accepted by the CHECK").isEqualTo(kind.name());
        }

        assertThatThrownBy(() -> insertEntry(", posting_template_key", ", 'sales.invoice'", "", ""))
                .as("a key with no version").hasMessageContaining("journal_entry_template_pair");
        assertThatThrownBy(() -> insertEntry(", posting_template_version", ", 3", "", ""))
                .as("a version with no key").hasMessageContaining("journal_entry_template_pair");
        assertThatThrownBy(() -> insertEntry(", entry_kind", ", 'SOMETHING_ELSE'", "", ""))
                .hasMessageContaining("journal_entry_kind_valid");
    }

    // ---------------------------------------------------------------- append-only still holds

    @Test
    @DisplayName("the new columns are append-only too: no UPDATE or DELETE reaches them")
    void newColumnsAreAppendOnly() {
        UUID entry = insertEntryWithLine(", customer_id, due_on", ", '" + customer + "'::uuid, DATE '2026-08-15'");
        UUID line = (UUID) firstLine(entry).get("id");

        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.journal_line SET due_on = DATE '2030-01-01' WHERE id = ?", line))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.journal_line SET party_id = ? WHERE id = ?", UUID.randomUUID(), line))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.journal_entry SET entry_kind = 'YEAR_END_CLOSE' WHERE id = ?", entry))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM accounting.journal_line WHERE id = ?", line))
                .hasMessageContaining("append-only");
        assertThat(firstLine(entry).get("due_on")).hasToString("2026-08-15");
    }
}
