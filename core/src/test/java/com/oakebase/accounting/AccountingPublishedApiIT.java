package com.oakebase.accounting;

import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.CustomerStatementLine;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.PaidDocumentView;
import com.oakebase.accounting.api.view.SupplierStatementLine;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The published read surface — {@code LedgerQuery}, {@code CustomerExposureQuery},
 * {@code SupplierExposureQuery} — exercised directly, seeded with raw SQL so the fixture cannot
 * agree with a bug in the posting path.
 */
@DisplayName("accounting published API — ledger reads and the period check")
class AccountingPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LedgerQuery ledger;
    @Autowired
    private AccountDetermination determination;
    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired
    private CustomerExposureQuery customerExposure;
    @Autowired
    private SupplierExposureQuery supplierExposure;
    @Autowired
    private PaymentAllocationService allocationService;
    @Autowired
    private PostingService posting;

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
        return UniqueCode.of(prefix);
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
        return postAt(Instant.now(), entryNo, docType, docId, dr, drCustomer, drSupplier,
                cr, crCustomer, crSupplier, amount);
    }

    private UUID postAt(Instant occurredAt, String entryNo, String docType, UUID docId,
                        UUID dr, UUID drCustomer, UUID drSupplier,
                        UUID cr, UUID crCustomer, UUID crSupplier, String amount) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id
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
                """, UUID.class, entryNo, organization, period, java.sql.Timestamp.from(occurredAt), docType, docId,
                dr, amount, drCustomer, drSupplier,
                cr, amount, crCustomer, crSupplier);
    }

    @Test
    @DisplayName("determination of a role with no rule is the account mapped to it, or empty when unmapped")
    void determinationOfARoleWithNoRule() {
        assertThat(determination.find(organization, AccountRole.AR_CONTROL, PostingContext.none()).map(Determination::accountId))
                .contains(ar);
        assertThat(determination.find(organization, AccountRole.RETAINED_EARNINGS, PostingContext.none())).isEmpty();
    }

    @Test
    @DisplayName("determination never resolves a role to an archived or non-postable account")
    void determinationNeverResolvesToAnArchivedOrNonPostableAccount() {
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", ar);
        assertThat(determination.find(organization, AccountRole.AR_CONTROL, PostingContext.none())).isEmpty();

        jdbc.update("UPDATE accounting.account SET status = 'ACTIVE', is_postable = false WHERE id = ?", ar);
        assertThat(determination.find(organization, AccountRole.AR_CONTROL, PostingContext.none())).isEmpty();
    }

    @Test
    @DisplayName("resolve returns a usable account and refuses an unmapped, archived or non-postable role, naming it")
    void resolveRefusesAnUnusableRole() {
        assertThat(determination.resolve(organization, AccountRole.AR_CONTROL, PostingContext.none()).accountId()).isEqualTo(ar);

        jdbc.update("UPDATE accounting.account SET role = NULL WHERE id = ?", ar);
        assertThatThrownBy(() -> determination.resolve(organization, AccountRole.AR_CONTROL, PostingContext.none()))
                .isInstanceOf(DomainException.class).hasMessageContaining("AR_CONTROL")
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_ROLE_NOT_MAPPED);

        jdbc.update("UPDATE accounting.account SET role = 'AR_CONTROL', status = 'ARCHIVED' WHERE id = ?", ar);
        assertThatThrownBy(() -> determination.resolve(organization, AccountRole.AR_CONTROL, PostingContext.none()))
                .isInstanceOf(DomainException.class);

        jdbc.update("UPDATE accounting.account SET status = 'ACTIVE', is_postable = false WHERE id = ?", ar);
        assertThatThrownBy(() -> determination.resolve(organization, AccountRole.AR_CONTROL, PostingContext.none()))
                .isInstanceOf(DomainException.class);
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

    // ---------------------------------------------------------------- plan 13: payment allocation

    /** A reversal mirror of {@code originalEntryId} — debit/credit swapped, partner tags copied
     *  verbatim, exactly as {@code JournalEntry.reverse()} builds one. Raw SQL, not the aggregate,
     *  so these tests exercise the published read surface against a fixture it did not build. */
    private UUID reverseEntry(String entryNo, UUID originalEntryId,
                              UUID dr, UUID drSupplier, UUID cr, UUID crSupplier, String amount) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, reversal_of_id)
                    VALUES (?, ?, ?, now(), 'REVERSAL', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line
                        (journal_entry_id, line_no, account_id, debit, credit, supplier_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.supplier_id
                    FROM e, (VALUES
                        (1, ?::uuid, ?::numeric, 0::numeric, ?::uuid),
                        (2, ?::uuid, 0::numeric, ?::numeric, ?::uuid)
                    ) AS x(line_no, account_id, debit, credit, supplier_id)
                    RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, entryNo, organization, period, originalEntryId,
                dr, amount, drSupplier, cr, amount, crSupplier);
    }

    /** Customer-tagged twin of {@link #reverseEntry} — tags {@code customer_id}, not
     *  {@code supplier_id}, on both lines. */
    private UUID reverseEntryCustomer(String entryNo, UUID originalEntryId,
                                      UUID dr, UUID drCustomer, UUID cr, UUID crCustomer, String amount) {
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, reversal_of_id)
                    VALUES (?, ?, ?, now(), 'REVERSAL', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line
                        (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id
                    FROM e, (VALUES
                        (1, ?::uuid, ?::numeric, 0::numeric, ?::uuid),
                        (2, ?::uuid, 0::numeric, ?::numeric, ?::uuid)
                    ) AS x(line_no, account_id, debit, credit, customer_id)
                    RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, entryNo, organization, period, originalEntryId,
                dr, amount, drCustomer, cr, amount, crCustomer);
    }

    @Test
    @DisplayName("allocate settles part of an invoice, tracks the remaining balance, and refuses "
            + "an amount larger than what remains — nothing written on refusal")
    void allocatePartiallySettlesAndTracksRemainingBalance() {
        UUID invoiceEntry = post("JE-A1", "DIRECT_PURCHASE", UUID.randomUUID(),
                bank, null, null, ap, null, supplier, "1000");
        // Each payment is its own journal entry — one payment settles exactly one invoice, but an
        // invoice can be settled by several different payments over time (plan 13's own model), so
        // the second and third calls below use fresh payment entries, not the first one again.
        UUID firstPayment = post("JE-A2", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "400");

        List<AllocationView> made = allocationService.allocate(firstPayment, invoiceEntry, null, supplier,
                new BigDecimal("400"), UUID.randomUUID());
        assertThat(made).hasSize(1);
        AllocationView first = made.getFirst();
        assertThat(first.paymentJournalEntryId()).isEqualTo(firstPayment);
        assertThat(first.invoiceJournalEntryId()).isEqualTo(invoiceEntry);
        assertThat(first.amount()).isEqualByComparingTo("400");
        assertThat(ledger.allocationsFor(invoiceEntry)).hasSize(1);

        UUID overpayAttempt = post("JE-A2X", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "700");
        assertThatThrownBy(() -> allocationService.allocate(overpayAttempt, invoiceEntry, null, supplier,
                new BigDecimal("700"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
        assertThat(ledger.allocationsFor(invoiceEntry)).hasSize(1); // the refused attempt wrote nothing

        UUID secondPayment = post("JE-A2B", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "600");
        allocationService.allocate(secondPayment, invoiceEntry, null, supplier,
                new BigDecimal("600"), UUID.randomUUID());
        assertThat(ledger.allocationsFor(invoiceEntry)).hasSize(2);
        assertThat(ledger.allocationsFor(invoiceEntry).stream().map(AllocationView::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("a payment cannot allocate more than its own entry carries for the party - even when the invoice could take it (core plan 43, X3)")
    void allocateRefusesMoreThanThePaymentCarries() {
        UUID invoiceEntry = post("JE-S1", "SUPPLIER_INVOICE", UUID.randomUUID(), bank, null, null, ap, null, supplier, "1000");
        UUID smallPayment = post("JE-S2", "PAYMENT", UUID.randomUUID(), ap, null, supplier, bank, null, null, "400");

        assertThatThrownBy(() -> allocationService.allocate(smallPayment, invoiceEntry, null, supplier,
                new BigDecimal("500"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN");
        assertThat(ledger.allocationsFor(invoiceEntry)).isEmpty();
    }

    @Test
    @DisplayName("an entry with several lines for one customer is matched line by line, in order, and the total is what was asked")
    void allocateSpansTheLinesOfOneEntry() {
        UUID entry = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, now(), 'SALES_INVOICE', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id FROM e, (VALUES
                        (1, ?::uuid, 600::numeric, 0::numeric, ?::uuid),
                        (2, ?::uuid, 400::numeric, 0::numeric, ?::uuid),
                        (3, ?::uuid, 0::numeric, 1000::numeric, null::uuid)
                    ) AS x(line_no, account_id, debit, credit, customer_id) RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, unique("JE-M"), organization, period, UUID.randomUUID(), ar, customer, ar, customer, revenue);
        UUID receipt = post(unique("JE-M"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "900");

        List<AllocationView> made = allocationService.allocate(receipt, entry, customer, null, new BigDecimal("900"), UUID.randomUUID());

        assertThat(made).as("one match per invoice line used, each with its own amount").extracting(AllocationView::amount)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("600"), new BigDecimal("300"));
        assertThat(jdbc.queryForList("""
                SELECT x.amount FROM accounting.live_allocation x JOIN accounting.journal_line l ON l.id = x.debit_line_id
                WHERE l.journal_entry_id = ? ORDER BY l.line_no""", java.math.BigDecimal.class, entry))
                .as("the first line is matched in full, the second for what is left")
                .usingComparatorForType(java.math.BigDecimal::compareTo, java.math.BigDecimal.class)
                .containsExactly(new BigDecimal("600"), new BigDecimal("300"));
        assertThat(ledger.allocationsFor(entry)).hasSize(2);
        assertThatThrownBy(() -> allocationService.allocate(post(unique("JE-M"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "200"),
                entry, customer, null, new BigDecimal("200"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .as("only 100 is left on the entry").isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
    }

    @Test
    @DisplayName("one party's payment never consumes the line another party carries on the same entry")
    void allocateStaysWithinTheParty() {
        UUID other = UUID.randomUUID();
        UUID entry = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, now(), 'SALES_INVOICE', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id FROM e, (VALUES
                        (1, ?::uuid, 300::numeric, 0::numeric, ?::uuid),
                        (2, ?::uuid, 700::numeric, 0::numeric, ?::uuid),
                        (3, ?::uuid, 0::numeric, 1000::numeric, null::uuid)
                    ) AS x(line_no, account_id, debit, credit, customer_id) RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, unique("JE-P"), organization, period, UUID.randomUUID(), ar, customer, ar, other, revenue);
        UUID receipt = post(unique("JE-P"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "1000");

        assertThatThrownBy(() -> allocationService.allocate(receipt, entry, customer, null, new BigDecimal("301"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
        allocationService.allocate(receipt, entry, customer, null, new BigDecimal("300"), UUID.randomUUID());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.live_allocation WHERE party_id = ?", Integer.class, other))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT party_id FROM accounting.live_allocation WHERE credit_line_id IN "
                + "(SELECT id FROM accounting.journal_line WHERE journal_entry_id = ?)", UUID.class, receipt)).isEqualTo(customer);
    }

    @Test
    @DisplayName("one payment split across two different invoices by two concurrent writers: the second waits for the first's line locks, re-reads, and is refused cleanly - not at commit (audit: the lock was unobservable)")
    void onePaymentRacedAcrossTwoInvoices() throws Exception {
        UUID invoiceA = post(unique("JE-C"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "500");
        UUID invoiceB = post(unique("JE-C"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "500");
        UUID receipt = post(unique("JE-C"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "100");
        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        java.util.concurrent.CountDownLatch firstHasAllocated = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseFirst = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Object> first = pool.submit(() -> tx.execute(status -> {
                allocationService.allocate(receipt, invoiceA, customer, null, new BigDecimal("60"), UUID.randomUUID());
                firstHasAllocated.countDown();
                try {
                    releaseFirst.await(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "committed";
            }));
            assertThat(firstHasAllocated.await(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

            java.util.concurrent.Future<Object> second = pool.submit(() -> {
                try {
                    return tx.execute(status -> allocationService.allocate(receipt, invoiceB, customer, null, new BigDecimal("60"), UUID.randomUUID()));
                } catch (DomainException e) {
                    return e;
                }
            });
            Thread.sleep(1500);
            assertThat(second.isDone()).as("the second writer is waiting for the first's lock on the payment's line").isFalse();
            releaseFirst.countDown();
            first.get(20, java.util.concurrent.TimeUnit.SECONDS);
            Object outcome = second.get(20, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(outcome).isInstanceOf(DomainException.class);
            assertThat(((DomainException) outcome).errorCode().code()).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN");
            assertThat(jdbc.queryForObject("SELECT coalesce(sum(amount), 0) FROM accounting.live_allocation WHERE organization_id = ?",
                    BigDecimal.class, organization)).isEqualByComparingTo("60");
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a party line on an account that is not the control account is not an open item - nothing is allocated against it (audit finding)")
    void partyLineOnAnOrdinaryAccountIsNotOpen() {
        UUID invoiceOnBank = post(unique("JE-N"), "SALES_INVOICE", UUID.randomUUID(), bank, customer, null, revenue, null, null, "500");
        UUID receipt = post(unique("JE-N"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "500");

        assertThatThrownBy(() -> allocationService.allocate(receipt, invoiceOnBank, customer, null, new BigDecimal("500"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> {
                    assertThat(((DomainException) e).errorCode().code()).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
                    assertThat(e.getMessage()).contains("AR_CONTROL");
                });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ?", Integer.class, organization)).isZero();
    }

    @Test
    @DisplayName("an amount that is not positive, and a payment that is its own invoice, are refused as plain bad arguments - not as a crash (audit finding)")
    void allocateGuardsItsArguments() {
        UUID invoiceEntry = post(unique("JE-G"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "500");
        UUID receipt = post(unique("JE-G"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "500");
        UUID actor = UUID.randomUUID();

        assertThatThrownBy(() -> allocationService.allocate(receipt, invoiceEntry, customer, null, BigDecimal.ZERO, actor))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("positive");
        assertThatThrownBy(() -> allocationService.allocate(receipt, invoiceEntry, customer, null, new BigDecimal("-5"), actor))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> allocationService.allocate(receipt, invoiceEntry, customer, null, null, actor))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> allocationService.allocate(invoiceEntry, invoiceEntry, customer, null, new BigDecimal("1"), actor))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("itself");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ?", Integer.class, organization)).isZero();
    }

    @Test
    @DisplayName("a payment that has been reversed, and a reversal's own mirror entry, settle nothing (core plan 43, X3: they are not open items)")
    void reversedPaymentsSettleNothing() {
        UUID invoiceEntry = post(unique("JE-R"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "1000");
        UUID receipt = post(unique("JE-R"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "400");
        UUID mirror = reverseEntryCustomer(unique("JE-R"), receipt, ar, customer, bank, null, "400");

        assertThatThrownBy(() -> allocationService.allocate(receipt, invoiceEntry, customer, null, new BigDecimal("400"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code()).isEqualTo("ACCOUNTING.ALREADY_REVERSED");
        assertThatThrownBy(() -> allocationService.allocate(mirror, invoiceEntry, customer, null, new BigDecimal("400"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code()).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ?", Integer.class, organization)).isZero();
    }

    @Test
    @DisplayName("the mirror of a reversed INVOICE carries a credit on the receivable - it must not be usable as money to settle another invoice")
    void aReversalsMirrorIsNotMoney() {
        UUID cancelled = post(unique("JE-M"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "1000");
        UUID mirror = reverseEntryCustomer(unique("JE-M"), cancelled, revenue, null, ar, customer, "1000");
        UUID realInvoice = post(unique("JE-M"), "SALES_INVOICE", UUID.randomUUID(), ar, customer, null, revenue, null, null, "500");

        assertThatThrownBy(() -> allocationService.allocate(mirror, realInvoice, customer, null, new BigDecimal("500"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code()).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ?", Integer.class, organization)).isZero();
    }

    @Test
    @DisplayName("one receipt that settles two invoices shows the earlier match on the statement and as its paid document - and allocationsFor / entryForPayment find them by entry")
    void oneReceiptTwoInvoices() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID firstEntry = post(unique("JE-T"), "SALES_INVOICE", first, ar, customer, null, revenue, null, null, "300");
        UUID secondEntry = post(unique("JE-T"), "SALES_INVOICE", second, ar, customer, null, revenue, null, null, "700");
        UUID receiptDoc = UUID.randomUUID();
        UUID receipt = post(unique("JE-T"), "RECEIPT", receiptDoc, bank, null, null, ar, customer, null, "1000");

        allocationService.allocate(receipt, firstEntry, customer, null, new BigDecimal("300"), UUID.randomUUID());
        allocationService.allocate(receipt, secondEntry, customer, null, new BigDecimal("700"), UUID.randomUUID());

        assertThat(ledger.paidDocuments("RECEIPT", List.of(receiptDoc)).get(receiptDoc).sourceDocId())
                .as("the earliest match is the one shown").isEqualTo(first);
        assertThat(customerExposure.customerStatementFor(organization, customer, null, null).stream()
                .filter(line -> "RECEIPT".equals(line.documentType())).findFirst().orElseThrow().settledDocumentId())
                .isEqualTo(first);
        assertThat(ledger.allocationsFor(firstEntry)).hasSize(1);
        assertThat(ledger.allocationsFor(secondEntry)).hasSize(1);
        assertThat(ledger.allocationsFor(receipt)).as("the receipt is not a bill").isEmpty();
        assertThat(ledger.entryForPayment(receipt).orElseThrow().id()).isEqualTo(firstEntry);
        assertThat(ledger.entryForPayment(firstEntry)).isEmpty();
        assertThat(ledger.amountsPaid("SALES_INVOICE", List.of(first, second)))
                .containsEntry(first, new BigDecimal("300.0000")).containsEntry(second, new BigDecimal("700.0000"));
    }

    @Test
    @DisplayName("allocate refuses to settle an invoice entry that has itself been reversed")
    void allocateRefusesAReversedInvoiceEntry() {
        UUID invoiceEntry = post("JE-A3", "DIRECT_PURCHASE", UUID.randomUUID(),
                bank, null, null, ap, null, supplier, "1000");
        reverseEntry("JE-A3R", invoiceEntry, ap, supplier, bank, null, "1000");
        UUID paymentEntry = post("JE-A4", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "1000");

        assertThatThrownBy(() -> allocationService.allocate(paymentEntry, invoiceEntry, null, supplier,
                new BigDecimal("1000"), UUID.randomUUID()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.ALREADY_REVERSED");
        assertThat(ledger.allocationsFor(invoiceEntry)).isEmpty();
    }

    @Test
    @DisplayName("entryForPayment resolves the one invoice a payment settled, and is empty for an "
            + "entry that never paid anything")
    void entryForPaymentResolvesTheSettledDocument() {
        UUID invoiceEntry = post("JE-A5", "SUPPLIER_INVOICE", UUID.randomUUID(),
                bank, null, null, ap, null, supplier, "500");
        UUID paymentEntry = post("JE-A6", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "500");
        allocationService.allocate(paymentEntry, invoiceEntry, null, supplier, new BigDecimal("500"),
                UUID.randomUUID());

        Optional<JournalEntryView> settled = ledger.entryForPayment(paymentEntry);
        assertThat(settled).isPresent();
        assertThat(settled.get().id()).isEqualTo(invoiceEntry);
        assertThat(settled.get().sourceDocType()).isEqualTo("SUPPLIER_INVOICE");

        assertThat(ledger.entryForPayment(invoiceEntry)).isEmpty();
    }

    @Test
    @DisplayName("statementFor lists a purchase and the payment that settled it, chronological, with "
            + "the correct running outstanding balance")
    void statementForOrdersPurchasesAndPayments() {
        UUID directPurchase = UUID.randomUUID();
        UUID invoiceEntry = post("JE-A7", "DIRECT_PURCHASE", directPurchase,
                bank, null, null, ap, null, supplier, "1000");
        UUID paymentEntry = post("JE-A8", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "600");
        allocationService.allocate(paymentEntry, invoiceEntry, null, supplier, new BigDecimal("600"),
                UUID.randomUUID());

        List<SupplierStatementLine> lines = supplierExposure.statementFor(organization, supplier, null, null);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).documentType()).isEqualTo("DIRECT_PURCHASE");
        assertThat(lines.get(0).documentId()).isEqualTo(directPurchase);
        assertThat(lines.get(0).amount()).isEqualByComparingTo("1000");
        assertThat(lines.get(0).amountOutstanding()).isEqualByComparingTo("400");
        assertThat(lines.get(1).documentType()).isEqualTo("PAYMENT");
        assertThat(lines.get(1).amount()).isEqualByComparingTo("600");
        assertThat(lines.get(1).settledDocumentType()).isEqualTo("DIRECT_PURCHASE");
        assertThat(lines.get(1).settledDocumentId()).isEqualTo(directPurchase);
        assertThat(lines.get(0).runningBalance()).isEqualByComparingTo("1000");
        assertThat(lines.get(1).runningBalance()).isEqualByComparingTo("400");
    }

    @Test
    @DisplayName("statementFor: a date range keeps the balance of everything before it — the running "
            + "balance is over the supplier's whole history, only the rows are filtered (shared board F-004)")
    void statementRunningBalanceCountsHistoryBeforeTheRange() {
        postAt(Instant.parse("2026-09-10T09:00:00Z"), "JE-C1", "DIRECT_PURCHASE", UUID.randomUUID(),
                bank, null, null, ap, null, supplier, "1000");
        postAt(Instant.parse("2026-09-20T09:00:00Z"), "JE-C2", "PAYMENT", UUID.randomUUID(),
                ap, null, supplier, bank, null, null, "300");
        postAt(Instant.parse("2026-09-25T09:00:00Z"), "JE-C3", "DIRECT_PURCHASE", UUID.randomUUID(),
                bank, null, null, ap, null, supplier, "500");

        List<SupplierStatementLine> late = supplierExposure.statementFor(organization, supplier,
                Instant.parse("2026-09-15T00:00:00Z"), null);
        assertThat(late).extracting(SupplierStatementLine::reference).containsExactly("JE-C2", "JE-C3");
        // 1000 - 300 = 700 owed after the payment, though the 1000 purchase is outside the range.
        assertThat(late.get(0).runningBalance()).isEqualByComparingTo("700");
        assertThat(late.get(1).runningBalance()).isEqualByComparingTo("1200");

        List<SupplierStatementLine> early = supplierExposure.statementFor(organization, supplier,
                null, Instant.parse("2026-09-15T00:00:00Z"));
        assertThat(early).extracting(SupplierStatementLine::reference).containsExactly("JE-C1");
        assertThat(early.get(0).runningBalance()).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("statementFor never reports a reversal as a PAYMENT — module-auditor CRITICAL: a "
            + "reversal mirrors the original's supplier tag on an AP debit line, which the payment "
            + "location matched with no source_doc_type filter before this fix")
    void statementForDoesNotLabelAReversalAsAPayment() {
        UUID directPurchase = UUID.randomUUID();
        UUID invoiceEntry = post("JE-A9", "DIRECT_PURCHASE", directPurchase,
                bank, null, null, ap, null, supplier, "1000");
        reverseEntry("JE-A9R", invoiceEntry, ap, supplier, bank, null, "1000");

        List<SupplierStatementLine> lines = supplierExposure.statementFor(organization, supplier, null, null);
        // The reversal is shown as its own row (core plan 21d): a statement that hid it would not add
        // up to the ledger — the supplier is owed 1000, then 0.
        assertThat(lines).extracting(SupplierStatementLine::documentType).containsExactly("DIRECT_PURCHASE", "REVERSAL");
        assertThat(lines).noneMatch(line -> "PAYMENT".equals(line.documentType()));
        assertThat(lines.get(1).settledDocumentType()).isEqualTo("DIRECT_PURCHASE");
        assertThat(lines.get(1).settledDocumentId()).isEqualTo(directPurchase);
        assertThat(lines.get(1).runningBalance()).isEqualByComparingTo("0");
        assertThat(lines.getLast().runningBalance())
                .isEqualByComparingTo(supplierExposure.outstandingPayable(organization, supplier));
    }

    @Test
    @DisplayName("customerStatementFor lists a sale and the receipt that settled it, chronological, "
            + "with the correct running outstanding balance — plan 14, mirrors statementFor's own "
            + "supplier-side coverage")
    void customerStatementForOrdersSalesAndReceipts() {
        UUID salesInvoice = UUID.randomUUID();
        UUID invoiceEntry = post("JE-B1", "SALES_INVOICE", salesInvoice,
                ar, customer, null, revenue, null, null, "1000");
        UUID receiptEntry = post("JE-B2", "RECEIPT", UUID.randomUUID(),
                bank, null, null, ar, customer, null, "600");
        allocationService.allocate(receiptEntry, invoiceEntry, customer, null, new BigDecimal("600"),
                UUID.randomUUID());

        List<CustomerStatementLine> lines = customerExposure.customerStatementFor(organization, customer, null, null);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).documentType()).isEqualTo("SALES_INVOICE");
        assertThat(lines.get(0).documentId()).isEqualTo(salesInvoice);
        assertThat(lines.get(0).amount()).isEqualByComparingTo("1000");
        assertThat(lines.get(0).amountOutstanding()).isEqualByComparingTo("400");
        assertThat(lines.get(1).documentType()).isEqualTo("RECEIPT");
        assertThat(lines.get(1).amount()).isEqualByComparingTo("600");
        assertThat(lines.get(1).settledDocumentType()).isEqualTo("SALES_INVOICE");
        assertThat(lines.get(1).settledDocumentId()).isEqualTo(salesInvoice);
        assertThat(lines.get(0).runningBalance()).isEqualByComparingTo("1000");
        assertThat(lines.get(1).runningBalance()).isEqualByComparingTo("400");
    }

    @Test
    @DisplayName("customerStatementFor never reports a reversal as a RECEIPT — the same class of bug "
            + "module-auditor found on the supplier side (statementForDoesNotLabelAReversalAsAPayment), "
            + "not repeated here")
    void customerStatementForDoesNotLabelAReversalAsAReceipt() {
        UUID salesInvoice = UUID.randomUUID();
        UUID invoiceEntry = post("JE-B3", "SALES_INVOICE", salesInvoice,
                ar, customer, null, revenue, null, null, "1000");
        reverseEntryCustomer("JE-B3R", invoiceEntry, revenue, null, ar, customer, "1000");

        List<CustomerStatementLine> lines = customerExposure.customerStatementFor(organization, customer, null, null);
        assertThat(lines).extracting(CustomerStatementLine::documentType).containsExactly("SALES_INVOICE", "REVERSAL");
        assertThat(lines).noneMatch(line -> "RECEIPT".equals(line.documentType()));
        assertThat(lines.get(1).settledDocumentId()).isEqualTo(salesInvoice);
        assertThat(lines.getLast().runningBalance())
                .isEqualByComparingTo(customerExposure.outstandingReceivable(organization, customer));
    }

    // ---------------------------------------------------------------- PostingService.requireOpenPeriod

    @Test
    @DisplayName("requireOpenPeriod: passes inside an open period, refuses a closed one and a date "
            + "no period covers — exactly as post would, without posting anything")
    void requireOpenPeriodMatchesPost() {
        Instant insideTheYear = Instant.parse("2026-09-22T09:00:00Z");

        posting.requireOpenPeriod(organization, insideTheYear);

        assertThatThrownBy(() -> posting.requireOpenPeriod(organization, Instant.parse("1999-01-01T09:00:00Z")))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.NO_PERIOD_FOR_DATE");

        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED', closed_at = now() WHERE id = ?", period);
        assertThatThrownBy(() -> posting.requireOpenPeriod(organization, insideTheYear))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("ACCOUNTING.PERIOD_CLOSED");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?",
                Integer.class, organization)).isZero();
    }

    // ---------------------------------------------------------------- plan 18e: batch reads

    private void allocate(UUID paymentEntry, UUID invoiceEntry, String amount) {
        // Raw SQL, so the fixture is not built by the code under test: match the party's debit item against its credit item.
        jdbc.update("""
                INSERT INTO accounting.allocation (organization_id, party_type, party_id, control_account_id,
                                                   debit_line_id, credit_line_id, amount)
                SELECT a.organization_id, d.party_type, d.party_id, d.account_id, d.id, c.id, ?::numeric
                FROM accounting.journal_line d
                JOIN accounting.journal_line c ON c.account_id = d.account_id AND c.party_id = d.party_id
                JOIN accounting.account a      ON a.id = d.account_id
                WHERE d.journal_entry_id IN (?, ?) AND c.journal_entry_id IN (?, ?) AND d.journal_entry_id <> c.journal_entry_id
                  AND d.debit > 0 AND c.credit > 0 AND a.role IN ('AR_CONTROL', 'AP_CONTROL')
                """, amount, paymentEntry, invoiceEntry, paymentEntry, invoiceEntry);
    }

    @Test
    @DisplayName("amountsPaid sums every allocation against each document, omits unpaid ones, and reads nothing for none")
    void amountsPaidPerDocument() {
        UUID customer = UUID.randomUUID();
        UUID paidTwice = UUID.randomUUID();
        UUID paidOnce = UUID.randomUUID();
        UUID unpaid = UUID.randomUUID();
        UUID twiceEntry = post(unique("SI"), "SALES_INVOICE", paidTwice, ar, customer, null, revenue, null, null, "1000");
        UUID onceEntry = post(unique("SI"), "SALES_INVOICE", paidOnce, ar, customer, null, revenue, null, null, "500");
        post(unique("SI"), "SALES_INVOICE", unpaid, ar, customer, null, revenue, null, null, "200");
        allocate(post(unique("RC"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "300"), twiceEntry, "300");
        allocate(post(unique("RC"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "450"), twiceEntry, "450");
        allocate(post(unique("RC"), "RECEIPT", UUID.randomUUID(), bank, null, null, ar, customer, null, "500"), onceEntry, "500");

        Map<UUID, BigDecimal> paid = ledger.amountsPaid("SALES_INVOICE", List.of(paidTwice, paidOnce, unpaid));

        assertThat(paid).containsOnlyKeys(paidTwice, paidOnce);
        assertThat(paid.get(paidTwice)).isEqualByComparingTo("750");
        assertThat(paid.get(paidOnce)).isEqualByComparingTo("500");
        // Same document id under another type is another document.
        assertThat(ledger.amountsPaid("DIRECT_PURCHASE", List.of(paidTwice))).isEmpty();
        assertThat(ledger.amountsPaid("SALES_INVOICE", List.of())).isEmpty();
    }

    @Test
    @DisplayName("paidDocuments names the document each payment settled, and omits a payment with no allocation")
    void paidDocumentsPerPayment() {
        UUID customer = UUID.randomUUID();
        UUID invoice = UUID.randomUUID();
        UUID invoiceEntry = post(unique("SI"), "SALES_INVOICE", invoice, ar, customer, null, revenue, null, null, "900");
        UUID receipt = UUID.randomUUID();
        allocate(post(unique("RC"), "RECEIPT", receipt, bank, null, null, ar, customer, null, "900"), invoiceEntry, "900");
        UUID unallocated = UUID.randomUUID();
        post(unique("RC"), "RECEIPT", unallocated, bank, null, null, ar, customer, null, "10");

        Map<UUID, PaidDocumentView> paid = ledger.paidDocuments("RECEIPT", List.of(receipt, unallocated));

        assertThat(paid).containsOnlyKeys(receipt);
        assertThat(paid.get(receipt)).isEqualTo(new PaidDocumentView("SALES_INVOICE", invoice));
        assertThat(ledger.paidDocuments("RECEIPT", List.of())).isEmpty();
    }
}
