package com.oakebase.accounting;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The published read surface — {@code LedgerQuery}, {@code CustomerExposureQuery},
 * {@code SupplierExposureQuery} — exercised directly, seeded with raw SQL so the fixture cannot
 * agree with a bug in the posting path.
 */
@DisplayName("accounting published API — ledger reads")
class AccountingPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LedgerQuery ledger;
    @Autowired
    private CustomerExposureQuery customerExposure;
    @Autowired
    private SupplierExposureQuery supplierExposure;

    private UUID organization;
    private UUID fiscalYear;
    private UUID period;
    private UUID ar;
    private UUID ap;
    private UUID bank;
    private UUID revenue;
    private final UUID customer = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Pub Co') RETURNING id
                """, UUID.class, unique("PU"));
        fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, fiscalYear);

        ar = account("1200", "AR Control", "ASSET", "DEBIT", "AR_CONTROL");
        ap = account("2000", "AP Control", "LIABILITY", "CREDIT", "AP_CONTROL");
        bank = account("1000", "Bank", "ASSET", "DEBIT", "BANK");
        revenue = account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
    }

    private UUID account(String code, String name, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, ?, ?, ?, ?, ?, true) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role);
    }

    /**
     * A two-line entry inserted in one statement (so the deferred balance trigger passes): line 1
     * debits {@code dr} for {@code amount}, line 2 credits {@code cr}. Partner tags are applied at
     * insert time — {@code journal_line} is append-only, so they cannot be set afterwards.
     */
    private UUID post(String entryNo, String docType, UUID docId,
                      UUID dr, UUID drCustomer, UUID drSupplier,
                      UUID cr, UUID crCustomer, UUID crSupplier, String amount) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, now(), ?, ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line
                        (journal_entry_id, line_no, account_id, debit, credit, customer_id, supplier_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id, x.supplier_id
                    FROM e, (VALUES
                        (1, ?::uuid, ?::numeric, 0::numeric, ?::uuid, ?::uuid),
                        (2, ?::uuid, 0::numeric, ?::numeric, ?::uuid, ?::uuid)
                    ) AS x(line_no, account_id, debit, credit, customer_id, supplier_id)
                    RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, entryNo, organization, period, docType, docId,
                dr, amount, drCustomer, drSupplier,
                cr, amount, crCustomer, crSupplier);
    }

    @Test
    @DisplayName("accountFor resolves a role to its account, or empty when unmapped")
    void accountForRole() {
        assertThat(ledger.accountFor(organization, AccountRole.AR_CONTROL)).contains(ar);
        assertThat(ledger.accountFor(organization, AccountRole.RETAINED_EARNINGS)).isEmpty();
    }

    @Test
    @DisplayName("accountFor never resolves to an archived or non-postable account")
    void accountForExcludesArchivedAndNonPostable() {
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", ar);
        assertThat(ledger.accountFor(organization, AccountRole.AR_CONTROL)).isEmpty();

        jdbc.update("UPDATE accounting.account SET status = 'ACTIVE', is_postable = false WHERE id = ?", ar);
        assertThat(ledger.accountFor(organization, AccountRole.AR_CONTROL)).isEmpty();
    }

    @Test
    @DisplayName("outstandingReceivable sums debit − credit on AR lines tagged with the customer")
    void receivableExposure() {
        post("JE-1", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "115");
        post("JE-2", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "85");
        // a receipt: Dr Bank / Cr AR(customer) 60 — reduces the exposure
        post("JE-3", "PAYMENT", UUID.randomUUID(), bank, null, null, ar, customer, null, "60");

        assertThat(customerExposure.outstandingReceivable(organization, customer)).isEqualByComparingTo("140");
        assertThat(customerExposure.outstandingReceivable(organization, UUID.randomUUID()))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("exposure is scoped per organization — a same-id customer in another org is not summed in")
    void receivableExposureIsScopedPerOrganization() {
        post("JE-1", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "115");

        UUID otherOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Pub Co') RETURNING id
                """, UUID.class, unique("OP"));
        UUID otherAr = jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, '1200', 'AR Control', 'ASSET', 'DEBIT', 'AR_CONTROL', true) RETURNING id
                """, UUID.class, otherOrg);
        UUID otherRevenue = jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, '4000', 'Sales', 'INCOME', 'CREDIT', 'SALES_REVENUE', true) RETURNING id
                """, UUID.class, otherOrg);
        UUID otherPeriod = jdbc.queryForObject("""
                WITH y AS (
                    INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                    VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                )
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                SELECT id, 1, DATE '2026-07-01', DATE '2027-06-30' FROM y RETURNING id
                """, UUID.class, otherOrg);
        jdbc.update("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('OJE-1', ?, ?, now(), 'SALES_INVOICE') RETURNING id
                )
                INSERT INTO accounting.journal_line
                    (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, ?
                FROM e, (VALUES (1, ?::uuid, 999::numeric, 0::numeric), (2, ?::uuid, 0::numeric, 999::numeric))
                    AS x(line_no, account_id, debit, credit)
                """, otherOrg, otherPeriod, customer, otherAr, otherRevenue);

        // the same customer id owes 115 in the first org and 999 in the second — never combined
        assertThat(customerExposure.outstandingReceivable(organization, customer)).isEqualByComparingTo("115");
        assertThat(customerExposure.outstandingReceivable(otherOrg, customer)).isEqualByComparingTo("999");
    }

    @Test
    @DisplayName("outstandingPayable sums credit − debit on AP lines tagged with the supplier")
    void payableExposure() {
        post("JE-4", "SUPPLIER_INVOICE", UUID.randomUUID(), bank, null, null, ap, null, supplier, "500");
        post("JE-5", "SUPPLIER_INVOICE", UUID.randomUUID(), bank, null, null, ap, null, supplier, "300");
        // a payment: Dr AP(supplier) / Cr Bank 200 — reduces what we owe
        post("JE-5b", "PAYMENT", UUID.randomUUID(), ap, null, supplier, bank, null, null, "200");

        assertThat(supplierExposure.outstandingPayable(organization, supplier)).isEqualByComparingTo("600");
    }

    @Test
    @DisplayName("the trial balance nets to exactly zero, one row per account with lines")
    void trialBalanceNetsToZero() {
        post("JE-6", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "115");
        post("JE-7", "PAYMENT", UUID.randomUUID(), bank, null, null, ar, customer, null, "40");

        List<TrialBalanceRow> rows = ledger.trialBalance(organization, fiscalYear, null);
        assertThat(rows).hasSize(3);
        assertThat(rows.stream().map(r -> r.net()).reduce(BigDecimal.ZERO, (a, b) -> a.add(b)))
                .isEqualByComparingTo("0");
        assertThat(rows.stream().map(r -> r.debitTotal()).reduce(BigDecimal.ZERO, (a, b) -> a.add(b)))
                .isEqualByComparingTo(
                        rows.stream().map(r -> r.creditTotal()).reduce(BigDecimal.ZERO, (a, b) -> a.add(b)));
    }

    @Test
    @DisplayName("accountBalance is Σ(debit − credit) for the account")
    void accountBalance() {
        post("JE-8", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "115");
        post("JE-9", "PAYMENT", UUID.randomUUID(), bank, null, null, ar, customer, null, "40");

        assertThat(ledger.accountBalance(ar, null)).isEqualByComparingTo("75");        // 115 dr − 40 cr
        assertThat(ledger.accountBalance(revenue, null)).isEqualByComparingTo("-115"); // credit-normal
    }

    @Test
    @DisplayName("a non-null asOf cuts the balance off at that instant")
    void accountBalanceAsOfCutoff() {
        post("JE-13", "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "115");

        assertThat(ledger.accountBalance(ar, java.time.Instant.now().plusSeconds(60)))
                .isEqualByComparingTo("115");
        assertThat(ledger.accountBalance(ar, java.time.Instant.parse("1970-01-01T00:00:00Z")))
                .isEqualByComparingTo("0");
        assertThat(ledger.trialBalance(organization, fiscalYear, java.time.Instant.parse("1970-01-01T00:00:00Z")))
                .isEmpty();
    }

    @Test
    @DisplayName("entriesForDocument returns every entry a source document produced")
    void entriesForDocument() {
        UUID doc = UUID.randomUUID();
        post("JE-10", "GRN", doc, bank, null, null, revenue, null, null, "10");
        post("JE-11", "GRN", doc, bank, null, null, revenue, null, null, "20");
        post("JE-12", "GRN", UUID.randomUUID(), bank, null, null, revenue, null, null, "30");

        List<JournalEntryView> found = ledger.entriesForDocument("GRN", doc);
        assertThat(found).hasSize(2);
        assertThat(found).allSatisfy(e -> assertThat(e.sourceDocType()).isEqualTo("GRN"));
    }
}
