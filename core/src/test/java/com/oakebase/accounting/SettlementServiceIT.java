package com.oakebase.accounting;

import com.oakebase.accounting.api.command.SettlementCommand;
import com.oakebase.accounting.api.command.SettlementCommand.Application;
import com.oakebase.accounting.api.command.SettlementCommand.DocumentRef;
import com.oakebase.accounting.api.command.SettlementService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.LedgerFixture.Leg;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The settlement engine's published commands ({@code SettlementService.settle} and {@code unapply}, core plan 43, X3b) called
 * directly, over books written with raw SQL ({@link LedgerFixture}) so the fixture cannot agree with a bug in the code it
 * tests. Real threads are in {@code SettlementConcurrencyIT}; the reads in {@code OpenItemQueryIT}.
 */
@DisplayName("settlement: many bills per receipt, and taking a match back")
class SettlementServiceIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SettlementService settlement;
    @Autowired
    private LedgerQuery ledger;

    private LedgerFixture books;
    private final UUID customer = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final Instant earlier = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() {
        books = new LedgerFixture(jdbc, "STL");
    }

    private static DocumentRef invoice(UUID docId) {
        return new DocumentRef("SALES_INVOICE", docId);
    }

    private static DocumentRef receipt(UUID docId) {
        return new DocumentRef("RECEIPT", docId);
    }

    private SettlementCommand receiptAgainst(UUID receiptDoc, Application... applications) {
        return new SettlementCommand(books.organization, PartyType.CUSTOMER, customer, receipt(receiptDoc), List.of(applications));
    }

    private static Application apply(UUID invoiceDoc, String amount) {
        return new Application(invoice(invoiceDoc), new BigDecimal(amount));
    }

    private static String code(Throwable thrown) {
        return ((DomainException) thrown).errorCode().code();
    }

    // ---------------------------------------------------------------- many bills, many receipts

    @Test
    @DisplayName("one receipt settles three invoices in one call: one match each, exact amounts, the receipt used up")
    void oneReceiptThreeInvoices() {
        UUID doc1 = UUID.randomUUID(), doc2 = UUID.randomUUID(), doc3 = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e1 = books.invoice(doc1, customer, "300", earlier);
        UUID e2 = books.invoice(doc2, customer, "500", earlier);
        UUID e3 = books.invoice(doc3, customer, "200", earlier);
        UUID r = books.receipt(receiptDoc, customer, "900", earlier);

        List<AllocationView> made = settlement.settle(receiptAgainst(receiptDoc, apply(doc1, "300"), apply(doc2, "500"), apply(doc3, "100")), user);

        assertThat(made).extracting(AllocationView::invoiceJournalEntryId).containsExactly(e1, e2, e3);
        assertThat(made).extracting(AllocationView::paymentJournalEntryId).containsOnly(r);
        assertThat(made).extracting(AllocationView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("300"), new BigDecimal("500"), new BigDecimal("100"));
        assertThat(books.openOn(e1)).isEqualByComparingTo("0");
        assertThat(books.openOn(e2)).isEqualByComparingTo("0");
        assertThat(books.openOn(e3)).isEqualByComparingTo("100");
        assertThat(books.openOn(r)).isEqualByComparingTo("0");
        assertThat(books.liveAllocations()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT allocated_by FROM accounting.allocation WHERE id = ?", UUID.class, made.getFirst().id()))
                .as("who settled it").isEqualTo(user);
        assertThat(ledger.allocationsFor(e3)).extracting(AllocationView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100"));
    }

    @Test
    @DisplayName("several receipts settle one invoice over several calls; one cent more than it owes is refused")
    void severalReceiptsOneInvoice() {
        UUID invoiceDoc = UUID.randomUUID(), r1 = UUID.randomUUID(), r2 = UUID.randomUUID(), r3 = UUID.randomUUID();
        UUID e = books.invoice(invoiceDoc, customer, "1000", earlier);
        books.receipt(r1, customer, "400", earlier);
        books.receipt(r2, customer, "600", earlier);
        books.receipt(r3, customer, "1", earlier);

        settlement.settle(receiptAgainst(r1, apply(invoiceDoc, "400")), user);
        settlement.settle(receiptAgainst(r2, apply(invoiceDoc, "600")), user);

        assertThat(books.openOn(e)).isEqualByComparingTo("0");
        assertThatThrownBy(() -> settlement.settle(receiptAgainst(r3, apply(invoiceDoc, "0.0001")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE"));
        assertThat(books.liveAllocations()).isEqualTo(2);
    }

    @Test
    @DisplayName("one refused application refuses the whole call and writes nothing")
    void allOrNothingOnTheBills() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(a, customer, "100", earlier);
        books.invoice(b, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "500", earlier);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(a, "100"), apply(b, "150")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE"));

        assertThat(books.allocationRows()).as("the first application was valid, and is not kept").isZero();
    }

    @Test
    @DisplayName("more than the receipt carries, spread over bills that could each take their share, is refused whole")
    void allOrNothingOnTheMoney() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(a, customer, "100", earlier);
        books.invoice(b, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "100", earlier);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(a, "60"), apply(b, "60")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN"));

        assertThat(books.allocationRows()).isZero();
    }

    @Test
    @DisplayName("the same bill named twice adds up: 60 + 40 on 100 settles it, 60 + 60 is more than it owes")
    void theSameBillTwice() {
        UUID a = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e = books.invoice(a, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "500", earlier);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(a, "60"), apply(a, "60")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE"));
        assertThat(books.allocationRows()).isZero();

        List<AllocationView> made = settlement.settle(receiptAgainst(receiptDoc, apply(a, "60"), apply(a, "40")), user);
        assertThat(made).hasSize(2);
        assertThat(books.openOn(e)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a supplier's payment settles several of their bills - the same engine, the other side of the ledger")
    void supplierDirection() {
        UUID billA = UUID.randomUUID(), billB = UUID.randomUUID(), paymentDoc = UUID.randomUUID();
        UUID ea = books.bill(billA, supplier, "400", earlier);
        UUID eb = books.bill(billB, supplier, "600", earlier);
        UUID p = books.payment(paymentDoc, supplier, "1000", earlier);

        List<AllocationView> made = settlement.settle(new SettlementCommand(books.organization, PartyType.SUPPLIER, supplier,
                new DocumentRef("PAYMENT", paymentDoc), List.of(
                new Application(new DocumentRef("SUPPLIER_INVOICE", billA), new BigDecimal("400")),
                new Application(new DocumentRef("SUPPLIER_INVOICE", billB), new BigDecimal("600")))), user);

        assertThat(made).extracting(AllocationView::invoiceJournalEntryId).containsExactly(ea, eb);
        assertThat(made).extracting(AllocationView::paymentJournalEntryId).containsOnly(p);
        assertThat(books.openOn(ea) .add(books.openOn(eb)).add(books.openOn(p))).isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- the shape of a document

    @Test
    @DisplayName("a bill with several lines for the customer is matched line by line in order; another customer's line on it is never touched")
    void multiLineBillStaysWithTheParty() {
        UUID other = UUID.randomUUID();
        UUID doc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e = books.entry("SALES_INVOICE", doc, earlier,
                Leg.debit(books.ar, "300").forCustomer(customer), Leg.debit(books.ar, "700").forCustomer(other),
                Leg.debit(books.ar, "200").forCustomer(customer), Leg.credit(books.revenue, "1200"));
        books.receipt(receiptDoc, customer, "500", earlier);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(doc, "501")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE"));
        List<AllocationView> made = settlement.settle(receiptAgainst(receiptDoc, apply(doc, "500")), user);

        assertThat(made).extracting(AllocationView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("300"), new BigDecimal("200"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.live_allocation WHERE party_id = ?", Integer.class, other)).isZero();
        assertThat(books.openOn(e)).as("only the other customer's 700 is left").isEqualByComparingTo("700");
    }

    @Test
    @DisplayName("a document that posted two entries is settled across both, the older first")
    void aDocumentWithTwoEntries() {
        UUID doc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID first = books.invoice(doc, customer, "300", earlier);
        UUID second = books.entry("SALES_INVOICE", doc, earlier.plus(1, ChronoUnit.HOURS),
                Leg.debit(books.ar, "200").forCustomer(customer), Leg.credit(books.revenue, "200"));
        books.receipt(receiptDoc, customer, "450", earlier);

        List<AllocationView> made = settlement.settle(receiptAgainst(receiptDoc, apply(doc, "450")), user);

        assertThat(made).extracting(AllocationView::invoiceJournalEntryId).containsExactly(first, second);
        assertThat(made).extracting(AllocationView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("300"), new BigDecimal("150"));
    }

    @Test
    @DisplayName("a receipt that carries one line for several parties pays each only its own")
    void aSharedReceiptPaysEachItsOwn() {
        UUID other = UUID.randomUUID();
        UUID invoiceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(invoiceDoc, customer, "500", earlier);
        books.entry("RECEIPT", receiptDoc, earlier, Leg.debit(books.bank, "800"),
                Leg.credit(books.ar, "300").forCustomer(other), Leg.credit(books.ar, "500").forCustomer(customer));

        settlement.settle(receiptAgainst(receiptDoc, apply(invoiceDoc, "500")), user);
        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(invoiceDoc, "1")), user))
                .isInstanceOf(DomainException.class);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.live_allocation WHERE party_id = ?", Integer.class, other)).isZero();
    }

    // ---------------------------------------------------------------- what is refused

    @Test
    @DisplayName("a document that is not in this organization's books is not found - the same answer whether it never existed or belongs to another organization")
    void documentsOfOtherOrganizationsAreNotFound() {
        LedgerFixture stranger = new LedgerFixture(jdbc, "STX");
        UUID theirs = UUID.randomUUID(), mine = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        stranger.invoice(theirs, customer, "100", earlier);
        books.invoice(mine, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "100", earlier);

        for (UUID missing : List.of(theirs, UUID.randomUUID())) {
            assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(missing, "10")), user))
                    .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_DOCUMENT_NOT_FOUND"));
        }
        assertThatThrownBy(() -> settlement.settle(receiptAgainst(UUID.randomUUID(), apply(mine, "10")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).as("the receipt itself is missing").isEqualTo("ACCOUNTING.ALLOCATION_DOCUMENT_NOT_FOUND"));
        assertThat(stranger.allocationRows() + books.allocationRows()).isZero();
    }

    @Test
    @DisplayName("two organizations holding a document under the very same type and id never see each other's lines")
    void sameDocumentIdInTwoOrganizations() {
        LedgerFixture stranger = new LedgerFixture(jdbc, "STZ");
        UUID invoiceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID mine = books.invoice(invoiceDoc, customer, "100", earlier);
        stranger.invoice(invoiceDoc, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "150", earlier);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(invoiceDoc, "150")), user))
                .isInstanceOf(DomainException.class)
                .satisfies(t -> assertThat(code(t)).as("only my 100 is open, not the stranger's as well").isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE"));
        settlement.settle(receiptAgainst(receiptDoc, apply(invoiceDoc, "100")), user);

        assertThat(books.openOn(mine)).isEqualByComparingTo("0");
        assertThat(stranger.liveAllocations()).isZero();
    }

    @Test
    @DisplayName("a reversed invoice, or a reversed receipt, settles nothing")
    void reversedEntriesAreRefused() {
        UUID invoiceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID(), liveInvoice = UUID.randomUUID(), liveReceipt = UUID.randomUUID();
        UUID e = books.invoice(invoiceDoc, customer, "100", earlier);
        UUID r = books.receipt(receiptDoc, customer, "100", earlier);
        books.invoice(liveInvoice, customer, "100", earlier);
        books.receipt(liveReceipt, customer, "100", earlier);
        books.reverse(e);
        books.reverse(r);

        assertThatThrownBy(() -> settlement.settle(receiptAgainst(liveReceipt, apply(invoiceDoc, "10")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALREADY_REVERSED"));
        assertThatThrownBy(() -> settlement.settle(receiptAgainst(receiptDoc, apply(liveInvoice, "10")), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALREADY_REVERSED"));
        assertThat(books.allocationRows()).isZero();
    }

    @Test
    @DisplayName("a command that makes no sense is refused before anything is read")
    void commandGuards() {
        UUID doc = UUID.randomUUID();
        assertThatThrownBy(() -> new SettlementCommand(books.organization, PartyType.CUSTOMER, customer, receipt(doc), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Application(invoice(doc), BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Application(invoice(doc), new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SettlementCommand(books.organization, PartyType.CUSTOMER, customer, receipt(doc),
                List.of(new Application(receipt(doc), BigDecimal.ONE)))).as("a document cannot settle itself")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SettlementCommand(null, PartyType.CUSTOMER, customer, receipt(doc), List.of(apply(doc, "1"))))
                .isInstanceOf(NullPointerException.class);
        List<Application> tooMany = java.util.Collections.nCopies(SettlementCommand.MAX_APPLICATIONS + 1, apply(UUID.randomUUID(), "1"));
        assertThatThrownBy(() -> new SettlementCommand(books.organization, PartyType.CUSTOMER, customer, receipt(doc), tooMany))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- taking a match back

    @Test
    @DisplayName("undoing a match gives the money back to both sides, once; the history keeps both rows; the undo is audited")
    void unapplyRestoresAndIsAudited() {
        UUID doc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e = books.invoice(doc, customer, "500", earlier);
        UUID r = books.receipt(receiptDoc, customer, "500", earlier);
        AllocationView match = settlement.settle(receiptAgainst(receiptDoc, apply(doc, "500")), user).getFirst();
        assertThat(books.openOn(e)).isEqualByComparingTo("0");

        AllocationView undone = settlement.unapply(books.organization, match.id(), user);

        assertThat(undone.id()).as("names the match that was undone").isEqualTo(match.id());
        assertThat(undone.invoiceJournalEntryId()).isEqualTo(e);
        assertThat(undone.paymentJournalEntryId()).isEqualTo(r);
        assertThat(books.openOn(e)).isEqualByComparingTo("500");
        assertThat(books.openOn(r)).isEqualByComparingTo("500");
        assertThat(books.liveAllocations()).isZero();
        assertThat(books.allocationRows()).as("the match and its undo are both kept").isEqualTo(2);
        assertThat(ledger.allocationsFor(e)).isEmpty();
        assertThat(jdbc.queryForList("SELECT after_state ->> 'stateAfter' FROM platform.audit_log WHERE action = 'ACCOUNTING.ALLOCATION_UNAPPLIED' AND entity_id = ?",
                String.class, match.id())).containsExactly("UNAPPLIED");

        assertThatThrownBy(() -> settlement.unapply(books.organization, match.id(), user))
                .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_ALREADY_UNAPPLIED"));
        assertThat(books.allocationRows()).as("the refused second undo wrote nothing").isEqualTo(2);

        List<AllocationView> again = settlement.settle(receiptAgainst(receiptDoc, apply(doc, "500")), user);
        assertThat(again).hasSize(1);
        assertThat(books.openOn(e)).as("the same money can be matched again after an undo").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("an undo finds only this organization's matches, never an undo row, and says the same thing for a stranger's as for none")
    void unapplyIsScoped() {
        LedgerFixture stranger = new LedgerFixture(jdbc, "STY");
        UUID doc = UUID.randomUUID(), receiptDoc = UUID.randomUUID(), theirDoc = UUID.randomUUID(), theirReceipt = UUID.randomUUID();
        books.invoice(doc, customer, "50", earlier);
        books.receipt(receiptDoc, customer, "50", earlier);
        stranger.invoice(theirDoc, customer, "70", earlier);
        stranger.receipt(theirReceipt, customer, "70", earlier);
        AllocationView mine = settlement.settle(receiptAgainst(receiptDoc, apply(doc, "50")), user).getFirst();
        AllocationView theirs = settlement.settle(new SettlementCommand(stranger.organization, PartyType.CUSTOMER, customer, receipt(theirReceipt),
                List.of(apply(theirDoc, "70"))), user).getFirst();
        settlement.unapply(books.organization, mine.id(), user);
        UUID undoRow = jdbc.queryForObject("SELECT id FROM accounting.allocation WHERE unapply_of_id = ?", UUID.class, mine.id());

        for (UUID id : List.of(theirs.id(), UUID.randomUUID(), undoRow)) {
            assertThatThrownBy(() -> settlement.unapply(books.organization, id, user))
                    .isInstanceOf(DomainException.class).satisfies(t -> assertThat(code(t)).isEqualTo("ACCOUNTING.ALLOCATION_NOT_FOUND"));
        }
        assertThat(stranger.liveAllocations()).as("the stranger's match is untouched").isEqualTo(1);
        settlement.unapply(stranger.organization, theirs.id(), user);
        assertThat(stranger.liveAllocations()).isZero();
    }
}
