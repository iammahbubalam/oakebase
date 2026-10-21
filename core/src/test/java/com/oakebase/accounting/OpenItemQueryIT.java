package com.oakebase.accounting;

import com.oakebase.accounting.LedgerFixture.Leg;
import com.oakebase.accounting.api.query.OpenItemQuery;
import com.oakebase.accounting.api.type.OpenItemSide;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AgingRowView;
import com.oakebase.accounting.api.view.AgingView;
import com.oakebase.accounting.api.view.OpenItemView;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The open-item reads ({@code OpenItemQuery}, core plan 43, X3b) over books written with raw SQL ({@link LedgerFixture}),
 * matches included - the engine that writes matches is not involved, so a bug there cannot hide a bug here.
 */
@DisplayName("open items and aging")
class OpenItemQueryIT extends AbstractIntegrationTest {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OpenItemQuery openItems;

    private LedgerFixture books;
    private final UUID customer = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();

    @BeforeEach
    void seed() {
        books = new LedgerFixture(jdbc, "OIQ");
    }

    /** Noon on a day, in the organization's own zone (Dhaka, the default). */
    private static Instant noon(String date) {
        return LocalDate.parse(date).atTime(12, 0).atZone(DHAKA).toInstant();
    }

    private static BigDecimal[] amounts(AgingRowView row) {
        return row.buckets().toArray(BigDecimal[]::new);
    }

    private static void assertColumns(AgingRowView row, String... expected) {
        assertThat(row.buckets()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(java.util.Arrays.stream(expected).map(BigDecimal::new).toArray(BigDecimal[]::new));
    }

    // ---------------------------------------------------------------- items

    @Test
    @DisplayName("bills and unmatched money are listed oldest first with what each has open; settled ones are not listed")
    void itemsOldestFirst() {
        UUID doc1 = UUID.randomUUID(), doc2 = UUID.randomUUID(), doc3 = UUID.randomUUID(), advanceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e1 = books.invoice(doc1, customer, "300", noon("2026-09-01"));
        UUID e2 = books.invoice(doc2, customer, "500", noon("2026-09-10"));
        UUID e3 = books.invoice(doc3, customer, "80", noon("2026-09-12"));
        UUID receipt = books.receipt(receiptDoc, customer, "380", noon("2026-09-15"));
        UUID advance = books.receipt(advanceDoc, customer, "50", noon("2026-09-20"));
        books.match(e1, receipt, "300");
        books.match(e3, receipt, "80");
        books.match(e2, advance, "0.5000");

        List<OpenItemView> items = openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, null);

        assertThat(items).extracting(OpenItemView::entryId).as("e1 and e3 are settled, the first receipt is used up").containsExactly(e2, advance);
        assertThat(items.get(0).side()).isEqualTo(OpenItemSide.BILL);
        assertThat(items.get(0).sourceDocType()).isEqualTo("SALES_INVOICE");
        assertThat(items.get(0).sourceDocId()).isEqualTo(doc2);
        assertThat(items.get(0).amount()).isEqualByComparingTo("500");
        assertThat(items.get(0).open()).isEqualByComparingTo("499.5");
        assertThat(items.get(0).dueOn()).isNull();
        assertThat(items.get(1).side()).isEqualTo(OpenItemSide.SETTLEMENT);
        assertThat(items.get(1).open()).isEqualByComparingTo("49.5");
        assertThat(items.get(1).occurredAt()).isEqualTo(noon("2026-09-20"));
        assertThat(e3).isNotNull();
    }

    @Test
    @DisplayName("as of a date: documents count if they happened by the end of that day, and so do the matches between them")
    void asOfADate() {
        UUID invoiceDoc = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID e = books.invoice(invoiceDoc, customer, "1000", noon("2026-09-01"));
        UUID r = books.receipt(receiptDoc, customer, "400", noon("2026-09-15"));
        books.match(e, r, "400");

        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-08-31"))).isEmpty();
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-09-10")))
                .extracting(OpenItemView::open).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("1000"));
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-09-14")))
                .as("the day before the receipt: the match does not exist yet").extracting(OpenItemView::open)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("1000"));
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-09-15")))
                .as("the receipt's own day is included, whatever the hour").extracting(OpenItemView::open)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("600"));
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, null))
                .extracting(OpenItemView::open).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("600"));
    }

    @Test
    @DisplayName("a match that was undone never counts, as of any date; a reversed entry and its mirror never show")
    void undoneAndReversed() {
        UUID doc = UUID.randomUUID(), receiptDoc = UUID.randomUUID(), reversedDoc = UUID.randomUUID();
        UUID e = books.invoice(doc, customer, "500", noon("2026-09-01"));
        UUID r = books.receipt(receiptDoc, customer, "500", noon("2026-09-02"));
        books.undo(books.match(e, r, "500"));
        UUID gone = books.invoice(reversedDoc, customer, "999", noon("2026-09-03"));
        books.reverse(gone);

        for (LocalDate asOf : new LocalDate[]{null, LocalDate.parse("2026-09-30"), LocalDate.parse("2026-09-02")}) {
            assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, asOf))
                    .extracting(OpenItemView::entryId).as("as of " + asOf).containsExactly(e, r).doesNotContain(gone);
        }
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, null))
                .extracting(OpenItemView::open).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("500"), new BigDecimal("500"));
    }

    @Test
    @DisplayName("items are one party's in one organization: the same party id elsewhere, and the other kind of party, are not mixed in")
    void isolation() {
        LedgerFixture other = new LedgerFixture(jdbc, "OIX");
        books.invoice(UUID.randomUUID(), customer, "100", noon("2026-09-01"));
        other.invoice(UUID.randomUUID(), customer, "7000", noon("2026-09-01"));
        books.invoice(UUID.randomUUID(), UUID.randomUUID(), "30", noon("2026-09-01"));
        books.bill(UUID.randomUUID(), customer, "444", noon("2026-09-01"));

        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, null)).extracting(OpenItemView::open)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("100"));
        assertThat(openItems.itemsOf(other.organization, PartyType.CUSTOMER, customer, null)).extracting(OpenItemView::open)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("7000"));
        assertThat(openItems.itemsOf(books.organization, PartyType.SUPPLIER, customer, null)).extracting(OpenItemView::open)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("444"));
        assertThat(openItems.itemsOf(other.organization, PartyType.SUPPLIER, customer, null)).isEmpty();
    }

    @Test
    @DisplayName("the day boundary is the organization's own: a document just after local midnight belongs to the next day, not to the UTC one")
    void localDayBoundary() {
        // 19:00 UTC on 30 October is 01:00 on 31 October in Dhaka.
        Instant justAfterMidnight = Instant.parse("2026-10-30T19:00:00Z");
        UUID e = books.invoice(UUID.randomUUID(), customer, "10", justAfterMidnight);

        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-10-30"))).isEmpty();
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, LocalDate.parse("2026-10-31")))
                .extracting(OpenItemView::entryId).containsExactly(e);
        AgingView aging = openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));
        assertColumns(aging.rows().getFirst(), "10", "0", "0", "0", "0");
    }

    // ---------------------------------------------------------------- aging

    @Test
    @DisplayName("aging puts each bill in the column its days past due fall in, at every boundary of the default 30 / 60 / 90")
    void agingBoundaries() {
        // as of 31 Oct 2026; no due date, so a bill falls due the day it happened
        String[][] bills = {{"2026-10-31", "10"}, {"2026-10-30", "20"}, {"2026-10-01", "30"}, {"2026-09-30", "40"},
                {"2026-09-01", "50"}, {"2026-08-31", "60"}, {"2026-08-02", "70"}, {"2026-08-01", "80"}};
        for (String[] bill : bills) {
            books.invoice(UUID.randomUUID(), customer, bill[1], noon(bill[0]));
        }

        AgingView aging = openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));

        assertThat(aging.edges()).containsExactly(30, 60, 90);
        assertThat(aging.rows()).hasSize(1);
        assertColumns(aging.rows().getFirst(), "10", "50", "90", "130", "80");
        assertThat(aging.rows().getFirst().billsOpen()).isEqualByComparingTo("360");
        assertThat(aging.rows().getFirst().partyId()).isEqualTo(customer);
    }

    @Test
    @DisplayName("a due date on the line decides the column, not the date the document happened")
    void dueDateWins() {
        books.entry("SALES_INVOICE", UUID.randomUUID(), noon("2026-08-01"),
                Leg.debit(books.ar, "100").forCustomer(customer).dueOn("2026-10-30"), Leg.credit(books.revenue, "100"));
        books.entry("SALES_INVOICE", UUID.randomUUID(), noon("2026-10-30"),
                Leg.debit(books.ar, "200").forCustomer(customer).dueOn("2026-12-31"), Leg.credit(books.revenue, "200"));

        AgingView aging = openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));

        assertColumns(aging.rows().getFirst(), "200", "100", "0", "0", "0");
        assertThat(openItems.itemsOf(books.organization, PartyType.CUSTOMER, customer, null).getFirst().dueOn()).isEqualTo(LocalDate.parse("2026-10-30"));
    }

    @Test
    @DisplayName("the bucket edges are the organization's setting: changed for one organization, re-sliced for it only, nothing recorded touched")
    void edgesAreASetting() {
        LedgerFixture other = new LedgerFixture(jdbc, "OIY");
        for (LedgerFixture fixture : List.of(books, other)) {
            fixture.invoice(UUID.randomUUID(), customer, "10", noon("2026-10-25"));   // 6 days
            fixture.invoice(UUID.randomUUID(), customer, "20", noon("2026-10-15"));   // 16 days
            fixture.invoice(UUID.randomUUID(), customer, "40", noon("2026-09-01"));   // 60 days
        }
        books.setting("accounting.aging.bucket_days", "[20, 10]");

        AgingView mine = openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));
        AgingView theirs = openItems.aging(other.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));

        assertThat(mine.edges()).as("sorted, whatever order they were saved in").containsExactly(10, 20);
        assertColumns(mine.rows().getFirst(), "0", "10", "20", "40");
        assertThat(theirs.edges()).as("the other organization keeps the default").containsExactly(30, 60, 90);
        assertColumns(theirs.rows().getFirst(), "0", "30", "40", "0", "0");
    }

    @Test
    @DisplayName("money received ahead of any bill is shown beside the buckets, not netted against them; a party with only that is still listed")
    void unmatchedMoney() {
        UUID owing = UUID.randomUUID(), prepaid = UUID.randomUUID();
        books.invoice(UUID.randomUUID(), owing, "100", noon("2026-10-30"));
        books.receipt(UUID.randomUUID(), owing, "40", noon("2026-10-30"));
        books.receipt(UUID.randomUUID(), prepaid, "75", noon("2026-10-30"));

        AgingView aging = openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31"));

        assertThat(aging.rows()).extracting(AgingRowView::partyId).as("most owed first").containsExactly(owing, prepaid);
        assertColumns(aging.rows().get(0), "0", "100", "0", "0", "0");
        assertThat(aging.rows().get(0).unmatched()).isEqualByComparingTo("40");
        assertColumns(aging.rows().get(1), "0", "0", "0", "0", "0");
        assertThat(aging.rows().get(1).unmatched()).isEqualByComparingTo("75");
    }

    @Test
    @DisplayName("a supplier's aging reads the payable side, and a settled bill drops out")
    void supplierAging() {
        UUID open = UUID.randomUUID(), settled = UUID.randomUUID();
        UUID bill1 = books.bill(UUID.randomUUID(), open, "250", noon("2026-09-15"));
        UUID bill2 = books.bill(UUID.randomUUID(), settled, "90", noon("2026-09-15"));
        UUID pay = books.payment(UUID.randomUUID(), settled, "90", noon("2026-09-16"));
        books.match(pay, bill2, "90");

        AgingView aging = openItems.aging(books.organization, PartyType.SUPPLIER, LocalDate.parse("2026-10-31"));

        assertThat(aging.rows()).extracting(AgingRowView::partyId).containsExactly(open);
        assertColumns(aging.rows().getFirst(), "0", "0", "250", "0", "0");
        assertThat(openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31")).rows()).isEmpty();
        assertThat(bill1).isNotNull();
    }

    @Test
    @DisplayName("aging as of an earlier date re-ages what was open then")
    void agingAsOfEarlier() {
        UUID e = books.invoice(UUID.randomUUID(), customer, "100", noon("2026-09-01"));
        UUID r = books.receipt(UUID.randomUUID(), customer, "100", noon("2026-10-20"));
        books.match(e, r, "100");

        assertColumns(openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-10")).rows().getFirst(),
                "0", "0", "100", "0", "0");
        assertThat(openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-31")).rows()).isEmpty();
        assertThat(amounts(openItems.aging(books.organization, PartyType.CUSTOMER, LocalDate.parse("2026-10-10")).rows().getFirst())).hasSize(5);
    }
}
