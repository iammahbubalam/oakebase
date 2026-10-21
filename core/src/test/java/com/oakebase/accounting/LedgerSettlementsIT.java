package com.oakebase.accounting;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.view.SettledDocumentView;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code LedgerQuery.settlements} (core plan 43, X3c), over raw-SQL books: what each payment document settled, in force only. */
@DisplayName("ledger: what a payment settled")
class LedgerSettlementsIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LedgerQuery ledger;

    private LedgerFixture books;
    private final UUID customer = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();
    private final Instant earlier = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() {
        books = new LedgerFixture(jdbc, "LST");
    }

    @Test
    @DisplayName("a receipt that settled two invoices lists both, oldest match first, with the allocation ids; unmatched and fully undone receipts are absent")
    void receiptWithSeveralMatches() {
        UUID invoice1 = UUID.randomUUID(), invoice2 = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID advanceDoc = UUID.randomUUID(), undoneDoc = UUID.randomUUID();
        UUID e1 = books.invoice(invoice1, customer, "300", earlier);
        UUID e2 = books.invoice(invoice2, customer, "200", earlier);
        UUID r = books.receipt(receiptDoc, customer, "600", earlier);
        books.receipt(advanceDoc, customer, "90", earlier);
        UUID undone = books.receipt(undoneDoc, customer, "50", earlier);
        UUID first = books.match(e1, r, "300");
        UUID second = books.match(e2, r, "150");
        UUID mistaken = books.match(e2, undone, "50");
        books.undo(mistaken);

        Map<UUID, List<SettledDocumentView>> settled = ledger.settlements("RECEIPT", List.of(receiptDoc, advanceDoc, undoneDoc));

        assertThat(settled).containsOnlyKeys(receiptDoc);
        assertThat(settled.get(receiptDoc)).extracting(SettledDocumentView::allocationId).containsExactly(first, second);
        assertThat(settled.get(receiptDoc)).extracting(SettledDocumentView::sourceDocType).containsOnly("SALES_INVOICE");
        assertThat(settled.get(receiptDoc)).extracting(SettledDocumentView::sourceDocId).containsExactly(invoice1, invoice2);
        assertThat(settled.get(receiptDoc)).extracting(SettledDocumentView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("300"), new BigDecimal("150"));
        assertThat(settled.get(receiptDoc).getFirst().allocatedAt()).isNotNull();
    }

    @Test
    @DisplayName("a supplier's payment lists the bills it settled the same way; the type filter picks the payment side")
    void paymentWithMatches() {
        UUID billDoc = UUID.randomUUID(), paymentDoc = UUID.randomUUID();
        UUID bill = books.bill(billDoc, supplier, "400", earlier);
        UUID payment = books.payment(paymentDoc, supplier, "400", earlier);
        UUID match = books.match(payment, bill, "400");

        assertThat(ledger.settlements("PAYMENT", List.of(paymentDoc)).get(paymentDoc))
                .extracting(SettledDocumentView::allocationId, SettledDocumentView::sourceDocType, SettledDocumentView::sourceDocId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(match, "SUPPLIER_INVOICE", billDoc));
        assertThat(ledger.settlements("RECEIPT", List.of(paymentDoc))).as("asked as the wrong kind of document").isEmpty();
        assertThat(ledger.settlements("SUPPLIER_INVOICE", List.of(billDoc)).get(billDoc))
                .as("a bill read as a payment sees the payment that settled it - the type decides the side").hasSize(1);
    }

    @Test
    @DisplayName("an empty collection, an unknown id and an unmatched id are empty answers; the read is by document id, as the caller holding only its own ids asks")
    void emptyAnswers() {
        LedgerFixture other = new LedgerFixture(jdbc, "LSX");
        UUID invoiceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID theirInvoice = other.invoice(invoiceDoc, customer, "10", earlier);
        UUID theirReceipt = other.receipt(receiptDoc, customer, "10", earlier);
        other.match(theirInvoice, theirReceipt, "10");

        assertThat(ledger.settlements("RECEIPT", List.of())).isEmpty();
        assertThat(ledger.settlements("RECEIPT", List.of(UUID.randomUUID()))).isEmpty();
        assertThat(ledger.settlements("RECEIPT", List.of(receiptDoc))).hasSize(1);
        assertThat(ledger.settlements("RECEIPT", List.of(UUID.randomUUID(), receiptDoc))).containsOnlyKeys(receiptDoc);
    }
}
