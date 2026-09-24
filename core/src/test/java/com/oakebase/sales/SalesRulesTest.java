package com.oakebase.sales;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.DeliverySlotKind;
import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.domain.CustomerReceipt;
import com.oakebase.sales.internal.domain.Delivery;
import com.oakebase.sales.internal.domain.DeliverySlotSpec;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import com.oakebase.sales.internal.domain.SalesInvoice.SalesInvoiceLineSpec;
import com.oakebase.sales.internal.domain.SalesInvoice;
import com.oakebase.sales.internal.domain.SalesOrder.DeliveryLine;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.domain.SalesOrderLineSpec;
import com.oakebase.sales.internal.error.SalesError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants for {@code SalesOrder}, no database, no Spring — same shape as
 * {@code PurchasingRulesTest}. The integration test classes prove these rules hold end to end
 * through HTTP and real Postgres; this file proves they hold in the aggregate itself, so a rule
 * deleted here fails fast without a container.
 */
@DisplayName("sales aggregates")
class SalesRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID BRANCH = UUID.randomUUID();
    private static final UUID WAREHOUSE = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PRODUCT = UUID.randomUUID();
    private static final UUID UOM = UUID.randomUUID();
    private static final Instant WHEN = Instant.parse("2026-09-22T10:00:00Z");

    private static SalesOrderLineSpec lineSpec(String quantity, String unitPrice) {
        return new SalesOrderLineSpec(PRODUCT, UOM, new BigDecimal(quantity), new BigDecimal(unitPrice),
                new BigDecimal(quantity), new BigDecimal(unitPrice));
    }

    /** {@code SalesOrderLine.id} is {@code @UuidGenerator} — populated only when Hibernate actually
     *  persists the row, which never happens in this no-database test file. Every operation this
     *  file exercises (recordDelivery, recordReversal) takes a real line id as part of its own
     *  public contract, exactly as {@code DeliveryService} passes one in from a locked, already
     *  persisted row — so a fixed test id is assigned here once, the same way a real caller's row
     *  would already have one. */
    private static SalesOrder newOrder(String quantity, String unitPrice) {
        SalesOrder order = SalesOrder.record(ORG, BRANCH, WAREHOUSE, CUSTOMER, null, "SO-1", WHEN,
                "memo", List.of(lineSpec(quantity, unitPrice)));
        ReflectionTestUtils.setField(order.getLines().get(0), "id", UUID.randomUUID());
        return order;
    }

    private static SalesOrder confirmedOrder(String quantity, String unitPrice) {
        SalesOrder order = newOrder(quantity, unitPrice);
        order.confirm();
        return order;
    }

    @Nested
    @DisplayName("SalesOrder lifecycle")
    class SalesOrderLifecycle {

        @Test
        @DisplayName("record starts DRAFT, lines numbered from 1")
        void recordStartsDraft() {
            SalesOrder order = newOrder("10", "70.0000");
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
            assertThat(order.getLines()).hasSize(1);
            assertThat(order.getLines().get(0).getLineNo()).isEqualTo((short) 1);
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("record with no lines is rejected")
        void recordWithNoLinesRejected() {
            assertThatThrownBy(() -> SalesOrder.record(ORG, BRANCH, WAREHOUSE, CUSTOMER, null,
                    "SO-1", WHEN, null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("total() sums quantity * unitPrice across every line")
        void totalSumsLines() {
            SalesOrder order = SalesOrder.record(ORG, BRANCH, WAREHOUSE, CUSTOMER, null, "SO-1", WHEN,
                    null, List.of(lineSpec("10", "70.0000"), lineSpec("5", "100.0000")));
            assertThat(order.total()).isEqualByComparingTo("1200.0000");
        }

        @Test
        @DisplayName("confirm moves DRAFT to CONFIRMED; confirming twice is refused")
        void confirmThenRejectSecond() {
            SalesOrder order = newOrder("10", "70.0000");
            order.confirm();
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);

            assertThatThrownBy(order::confirm)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.SALES_ORDER_NOT_DRAFT);
        }

        @Test
        @DisplayName("cancel works from DRAFT or CONFIRMED; cancelling twice is refused")
        void cancelFromDraftOrConfirmed() {
            SalesOrder draft = newOrder("10", "70.0000");
            draft.cancel();
            assertThat(draft.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);

            SalesOrder confirmed = confirmedOrder("10", "70.0000");
            confirmed.cancel();
            assertThat(confirmed.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);

            assertThatThrownBy(draft::cancel)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.SALES_ORDER_ALREADY_CANCELLED);
        }

        @Test
        @DisplayName("cancel is refused once anything has been delivered")
        void cannotCancelPartiallyDelivered() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            order.recordDelivery(List.of(new DeliveryLine(order.getLines().get(0).getId(), new BigDecimal("1"))));

            assertThatThrownBy(order::cancel)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.CANNOT_CANCEL_PARTIALLY_DELIVERED);
        }

        @Test
        @DisplayName("close only applies to a partially delivered order")
        void closeOnlyFromPartiallyDelivered() {
            SalesOrder confirmed = confirmedOrder("10", "70.0000");
            assertThatThrownBy(confirmed::close)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.CANNOT_CLOSE_NOTHING_DELIVERED);

            SalesOrder partial = confirmedOrder("10", "70.0000");
            partial.recordDelivery(List.of(new DeliveryLine(partial.getLines().get(0).getId(), new BigDecimal("1"))));
            partial.close();
            assertThat(partial.getStatus()).isEqualTo(SalesOrderStatus.CLOSED);

            assertThatThrownBy(partial::close)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.SALES_ORDER_ALREADY_CLOSED);
        }

        @Test
        @DisplayName("recordDelivery requires CONFIRMED or PARTIALLY_DELIVERED, never DRAFT")
        void recordDeliveryRequiresConfirmed() {
            SalesOrder order = newOrder("10", "70.0000");
            assertThatThrownBy(() -> order.recordDelivery(
                    List.of(new DeliveryLine(order.getLines().get(0).getId(), new BigDecimal("1")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.SALES_ORDER_NOT_CONFIRMED);
        }

        @Test
        @DisplayName("recordDelivery against an unknown line id is refused")
        void recordDeliveryUnknownLineRejected() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            assertThatThrownBy(() -> order.recordDelivery(
                    List.of(new DeliveryLine(UUID.randomUUID(), new BigDecimal("1")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.SALES_ORDER_LINE_NOT_FOUND);
        }

        @Test
        @DisplayName("recordDelivery sums every incoming line for the same order line before "
                + "validating — two lines each individually under the remaining quantity but "
                + "together over it are both refused, and neither is applied")
        void recordDeliverySumsBeforeValidating() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();

            assertThatThrownBy(() -> order.recordDelivery(List.of(
                    new DeliveryLine(lineId, new BigDecimal("6")),
                    new DeliveryLine(lineId, new BigDecimal("6")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(SalesError.OVER_DELIVERY);

            // Nothing applied — the whole delivery was rejected, not half of it.
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);
        }

        @Test
        @DisplayName("recordDelivery drives status CONFIRMED -> PARTIALLY_DELIVERED -> DELIVERED")
        void recordDeliveryDrivesStatus() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();

            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("4"))));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.PARTIALLY_DELIVERED);

            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("6"))));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.DELIVERED);
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("recordReversal gives back exactly what a real prior delivery took, reopening status")
        void recordReversalGivesBackCapacity() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("10"))));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.DELIVERED);

            order.recordReversal(List.of(new DeliveryLine(lineId, new BigDecimal("10"))));
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);
        }

        @Test
        @DisplayName("CLOSED and CANCELLED are terminal — recomputeStatus never auto-transitions out")
        void terminalStatusesNeverAutoTransition() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("5"))));
            order.close();
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CLOSED);

            // A reversal still applies to the line (it's not blocked by close), but status stays CLOSED.
            order.recordReversal(List.of(new DeliveryLine(lineId, new BigDecimal("5"))));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CLOSED);
        }
    }

    @Nested
    @DisplayName("amounts — the aggregate refuses a bad sign itself, not only the request and the CHECK")
    class Amounts {

        @Test
        @DisplayName("an order line with zero or negative quantity, or a negative price, is refused")
        void orderLineSigns() {
            assertThatThrownBy(() -> newOrder("0", "70.0000")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> newOrder("-5", "70.0000")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> newOrder("5", "-70.0000")).isInstanceOf(IllegalArgumentException.class);
            assertThat(newOrder("5", "0").total()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("a negative delivery quantity is refused and nothing is applied")
        void negativeDeliveryRefused() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();

            assertThatThrownBy(() -> order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("-3")))))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CONFIRMED);
        }

        @Test
        @DisplayName("a negative line cannot hide behind a positive one for the same order line")
        void negativeLineHiddenBySumRefused() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("4"))));

            assertThatThrownBy(() -> order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("-1")),
                    new DeliveryLine(lineId, new BigDecimal("2"))))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> order.recordReversal(List.of(new DeliveryLine(lineId, new BigDecimal("-1")),
                    new DeliveryLine(lineId, new BigDecimal("2"))))).isInstanceOf(IllegalArgumentException.class);
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("4");
        }

        @Test
        @DisplayName("a reversal giving back more than was delivered is refused")
        void overReversalRefused() {
            SalesOrder order = confirmedOrder("10", "70.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordDelivery(List.of(new DeliveryLine(lineId, new BigDecimal("4"))));

            assertThatThrownBy(() -> order.recordReversal(List.of(new DeliveryLine(lineId, new BigDecimal("5")))))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(order.getLines().get(0).getDeliveredQuantity()).isEqualByComparingTo("4");
        }

        @Test
        @DisplayName("an invoice line with zero or negative quantity, or a negative price, is refused")
        void invoiceLineSigns() {
            assertThatThrownBy(() -> invoice("-1", "70.0000")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> invoice("0", "70.0000")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> invoice("2", "-1")).isInstanceOf(IllegalArgumentException.class);
            assertThat(invoice("2", "0").total()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("a delivery line with a non-positive quantity or negative cost is refused; its "
                + "cost total is each line rounded to money scale, then summed")
        void deliveryLineSignsAndTotal() {
            Delivery delivery = Delivery.open(ORG, BRANCH, WAREHOUSE, CUSTOMER, UUID.randomUUID(),
                    "DLV-1", WHEN, null, null);
            UUID orderLine = UUID.randomUUID();

            assertThatThrownBy(() -> delivery.addLine(orderLine, PRODUCT, UOM, null, BigDecimal.ZERO,
                    new BigDecimal("50"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> delivery.addLine(orderLine, PRODUCT, UOM, null, new BigDecimal("-1"),
                    new BigDecimal("50"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> delivery.addLine(orderLine, PRODUCT, UOM, null, BigDecimal.ONE,
                    new BigDecimal("-0.0001"))).isInstanceOf(IllegalArgumentException.class);

            // 0.00004 x 1.0000 rounds to 0.0000 per line, so two such lines total zero — the same
            // figure DeliveryService posts (and skips posting on).
            delivery.addLine(orderLine, PRODUCT, UOM, null, new BigDecimal("0.00004"), new BigDecimal("1.0000"));
            delivery.addLine(orderLine, PRODUCT, UOM, null, new BigDecimal("0.00004"), new BigDecimal("1.0000"));
            assertThat(delivery.totalCost()).isEqualByComparingTo("0");
            delivery.addLine(orderLine, PRODUCT, UOM, null, new BigDecimal("3"), new BigDecimal("50.1234"));
            assertThat(delivery.totalCost()).isEqualByComparingTo("150.3702");
        }

        @Test
        @DisplayName("a receipt amount must be positive")
        void receiptAmountSign() {
            for (String amount : new String[] {"0", "-1"}) {
                assertThatThrownBy(() -> CustomerReceipt.record(ORG, BRANCH, CUSTOMER, "RCT-1",
                        new BigDecimal(amount), PaymentMethod.CASH, null, WHEN, null, null))
                        .isInstanceOf(IllegalArgumentException.class);
            }
        }

        @Test
        @DisplayName("an invoice is free exactly when its total rounds to zero at money scale")
        void invoiceIsFreeOnRoundedTotal() {
            assertThat(invoice("2", "0").isFree()).isTrue();
            assertThat(invoice("0.000001", "0.0001").isFree()).isTrue();
            // Each line's total is stored at money scale, so the invoice total already is too.
            assertThat(invoice("0.000001", "0.0001").total()).isEqualByComparingTo("0");
            assertThat(invoice("1", "0.0001").isFree()).isFalse();
            assertThat(invoice("3", "50.1234").postedTotal()).isEqualByComparingTo("150.3702");
        }

        private SalesInvoice invoice(String quantity, String unitPrice) {
            return SalesInvoice.record(ORG, BRANCH, CUSTOMER, "SINV-1", WHEN, null, null,
                    List.of(new SalesInvoiceLineSpec(UUID.randomUUID(), new BigDecimal(quantity),
                            new BigDecimal(unitPrice), null, new BigDecimal("10"), BigDecimal.ZERO)));
        }
    }

    @Nested
    @DisplayName("exact UoM pricing — amounts come from the quote as placed, rounded once (plan 15)")
    class QuotedPricing {

        /** 3 DOZEN @ 100, stored as 36 base units @ 8.3333 (the money-scale base price). */
        private SalesOrderLine threeDozenAtHundred() {
            SalesOrder order = SalesOrder.record(ORG, BRANCH, WAREHOUSE, CUSTOMER, null, "SO-1", WHEN, null,
                    List.of(new SalesOrderLineSpec(PRODUCT, UOM, new BigDecimal("36"), new BigDecimal("8.3333"),
                            new BigDecimal("3"), new BigDecimal("100"))));
            return order.getLines().get(0);
        }

        @Test
        @DisplayName("3 DOZEN @ 100 is worth 300.0000, not 36 x 8.3333 = 299.9988")
        void lineTotalFromQuote() {
            SalesOrderLine line = threeDozenAtHundred();
            assertThat(line.lineTotal()).isEqualByComparingTo("300.0000");
            assertThat(line.quotedAmount(new BigDecimal("12"))).isEqualByComparingTo("100.0000");
        }

        @Test
        @DisplayName("billing a line in parts adds up to exactly what billing it at once does")
        void partsAddUpToTheWhole() {
            SalesOrderLine line = threeDozenAtHundred();
            BigDecimal billed = BigDecimal.ZERO;
            BigDecimal sum = BigDecimal.ZERO;
            for (String part : new String[] {"7", "11", "5", "13"}) {  // awkward splits of 36
                sum = sum.add(line.amountFor(billed, new BigDecimal(part)));
                billed = billed.add(new BigDecimal(part));
            }
            assertThat(billed).isEqualByComparingTo("36");
            assertThat(sum).isEqualByComparingTo("300.0000");
        }

        @Test
        @DisplayName("an invoice line priced from the quote bills that amount, not quantity x unit price")
        void invoiceUsesQuotedLineTotal() {
            SalesInvoice invoice = SalesInvoice.record(ORG, BRANCH, CUSTOMER, "SINV-1", WHEN, null, null,
                    List.of(new SalesInvoiceLineSpec(UUID.randomUUID(), new BigDecimal("36"),
                            new BigDecimal("8.3333"), new BigDecimal("300.0000"), new BigDecimal("36"),
                            BigDecimal.ZERO)));
            assertThat(invoice.postedTotal()).isEqualByComparingTo("300.0000");
            assertThat(invoice.getLines().get(0).getLineTotal()).isEqualByComparingTo("300.0000");
        }
    }

    @Nested
    @DisplayName("delivery template schedule (plan 16)")
    class DeliverySchedule {

        // 2026-09-21 is a Monday.
        private static final LocalDate MONDAY = LocalDate.parse("2026-09-21");

        private static DeliverySlotSpec slot(DeliverySlotKind kind, Integer weekday, Integer monthDay,
                                             LocalDate onDate, String quantity) {
            return new DeliverySlotSpec(kind, weekday == null ? null : weekday.shortValue(),
                    monthDay == null ? null : monthDay.shortValue(), onDate, PRODUCT, UOM,
                    new BigDecimal(quantity));
        }

        private static RecurringOrderTemplate template(int everyNWeeks, LocalDate startsOn, LocalDate endsOn,
                                                       DeliverySlotSpec... slots) {
            return RecurringOrderTemplate.create(ORG, BRANCH, WAREHOUSE, CUSTOMER, everyNWeeks, startsOn,
                    endsOn, null, List.of(slots));
        }

        private static List<String> quantitiesDueOn(RecurringOrderTemplate template, LocalDate date) {
            return template.slotsDueOn(date).stream().map(s -> s.getQuantity().toPlainString()).toList();
        }

        @Test
        @DisplayName("Monday 5, Thursday 3: each weekday gets its own slot, other days nothing")
        void weekdays() {
            RecurringOrderTemplate template = template(1, MONDAY, null,
                    slot(DeliverySlotKind.WEEKDAY, 1, null, null, "5"),
                    slot(DeliverySlotKind.WEEKDAY, 4, null, null, "3"));
            assertThat(quantitiesDueOn(template, MONDAY)).containsExactly("5");
            assertThat(quantitiesDueOn(template, MONDAY.plusDays(3))).containsExactly("3");
            assertThat(quantitiesDueOn(template, MONDAY.plusDays(1))).isEmpty();
            assertThat(quantitiesDueOn(template, MONDAY.plusWeeks(5))).containsExactly("5");
        }

        @Test
        @DisplayName("every other week keeps Monday and Thursday of the same week, skips the next week")
        void fortnightly() {
            // Starting on a Wednesday: the cadence counts calendar weeks from that week's Monday.
            RecurringOrderTemplate template = template(2, MONDAY.plusDays(2), null,
                    slot(DeliverySlotKind.WEEKDAY, 1, null, null, "5"),
                    slot(DeliverySlotKind.WEEKDAY, 4, null, null, "3"));
            assertThat(quantitiesDueOn(template, MONDAY)).as("before startsOn").isEmpty();
            assertThat(quantitiesDueOn(template, MONDAY.plusDays(3))).containsExactly("3");
            assertThat(quantitiesDueOn(template, MONDAY.plusWeeks(1))).isEmpty();
            assertThat(quantitiesDueOn(template, MONDAY.plusWeeks(1).plusDays(3))).isEmpty();
            assertThat(quantitiesDueOn(template, MONDAY.plusWeeks(2))).containsExactly("5");
            assertThat(quantitiesDueOn(template, MONDAY.plusWeeks(2).plusDays(3))).containsExactly("3");
        }

        @Test
        @DisplayName("the 31st falls on a short month's last day; a date is due once; daily is due every day")
        void monthDayDateAndDaily() {
            RecurringOrderTemplate template = template(2, LocalDate.parse("2027-01-01"), null,
                    slot(DeliverySlotKind.MONTH_DAY, null, 31, null, "10"),
                    slot(DeliverySlotKind.DATE, null, null, LocalDate.parse("2027-02-14"), "7"));
            assertThat(quantitiesDueOn(template, LocalDate.parse("2027-01-31"))).containsExactly("10");
            assertThat(quantitiesDueOn(template, LocalDate.parse("2027-02-28"))).as("not a leap year")
                    .containsExactly("10");
            assertThat(quantitiesDueOn(template, LocalDate.parse("2027-02-27"))).isEmpty();
            assertThat(quantitiesDueOn(template, LocalDate.parse("2027-04-30"))).containsExactly("10");
            // every-N-weeks never skips a month day or a date — both are already specific.
            assertThat(quantitiesDueOn(template, LocalDate.parse("2027-02-14"))).containsExactly("7");

            RecurringOrderTemplate daily = template(1, MONDAY, MONDAY.plusDays(2),
                    slot(DeliverySlotKind.DAILY, null, null, null, "0.5"));
            assertThat(quantitiesDueOn(daily, MONDAY.plusDays(1))).containsExactly("0.5");
            assertThat(quantitiesDueOn(daily, MONDAY.plusDays(3))).as("after endsOn").isEmpty();
        }

        @Test
        @DisplayName("a paused template has nothing due")
        void pausedIsNeverDue() {
            RecurringOrderTemplate template = template(1, MONDAY, null,
                    slot(DeliverySlotKind.DAILY, null, null, null, "1"));
            template.pause();
            assertThat(template.slotsDueOn(MONDAY)).isEmpty();
        }

        @Test
        @DisplayName("a slot names exactly its kind's day; a template needs a slot, 1-52 weeks and ordered dates")
        void scheduleValidation() {
            List<Runnable> invalid = List.of(
                    () -> template(1, MONDAY, null),
                    () -> template(0, MONDAY, null, slot(DeliverySlotKind.DAILY, null, null, null, "1")),
                    () -> template(1, MONDAY, MONDAY.minusDays(1), slot(DeliverySlotKind.DAILY, null, null, null, "1")),
                    () -> template(1, MONDAY, null, slot(DeliverySlotKind.WEEKDAY, null, null, null, "1")),
                    () -> template(1, MONDAY, null, slot(DeliverySlotKind.WEEKDAY, 8, null, null, "1")),
                    () -> template(1, MONDAY, null, slot(DeliverySlotKind.DAILY, 1, null, null, "1")),
                    () -> template(1, MONDAY, null, slot(DeliverySlotKind.MONTH_DAY, null, 32, null, "1")),
                    () -> template(1, MONDAY, null, slot(DeliverySlotKind.DATE, null, 3, MONDAY, "1")));
            for (Runnable attempt : invalid) {
                assertThatThrownBy(attempt::run).isInstanceOf(DomainException.class)
                        .extracting(e -> ((DomainException) e).errorCode())
                        .isEqualTo(SalesError.TEMPLATE_SCHEDULE_INVALID);
            }
            assertThatThrownBy(() -> template(1, MONDAY, null, slot(DeliverySlotKind.DAILY, null, null, null, "0")))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("editing replaces the slots wholesale; an archived template cannot be edited")
        void updateReplacesSlots() {
            RecurringOrderTemplate template = template(1, MONDAY, null,
                    slot(DeliverySlotKind.WEEKDAY, 1, null, null, "5"));
            template.update(1, MONDAY, null, "moved", List.of(slot(DeliverySlotKind.WEEKDAY, 2, null, null, "6")));
            assertThat(quantitiesDueOn(template, MONDAY)).isEmpty();
            assertThat(quantitiesDueOn(template, MONDAY.plusDays(1))).containsExactly("6");

            template.archive();
            assertThatThrownBy(() -> template.update(1, MONDAY, null, null,
                    List.of(slot(DeliverySlotKind.DAILY, null, null, null, "1"))))
                    .isInstanceOf(DomainException.class);
        }
    }

    @Nested
    @DisplayName("prepared drafts (plan 16)")
    class PreparedDrafts {

        private static SalesOrder unpricedDraft() {
            SalesOrder order = SalesOrder.prepare(ORG, BRANCH, WAREHOUSE, CUSTOMER, UUID.randomUUID(),
                    LocalDate.parse("2026-09-21"), "SO-9", WHEN, null,
                    List.of(new SalesOrderLineSpec(PRODUCT, UOM, new BigDecimal("5"), null,
                            new BigDecimal("5"), null)));
            ReflectionTestUtils.setField(order.getLines().get(0), "id", UUID.randomUUID());
            return order;
        }

        @Test
        @DisplayName("an unpriced line blocks confirmation by name")
        void unpricedCannotConfirm() {
            SalesOrder order = unpricedDraft();
            assertThat(order.getLines().get(0).isPriced()).isFalse();
            assertThatThrownBy(order::confirm).isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(SalesError.PRICE_REQUIRED);
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
        }

        @Test
        @DisplayName("a priced draft confirms at that price; a confirmed order's price never changes")
        void pricedThenConfirmed() {
            SalesOrder order = unpricedDraft();
            UUID lineId = order.getLines().get(0).getId();
            order.priceLine(lineId, new BigDecimal("85.0000"), new BigDecimal("85.0000"));
            order.confirm();
            assertThat(order.total()).isEqualByComparingTo("425");
            assertThatThrownBy(() -> order.priceLine(lineId, BigDecimal.ONE, BigDecimal.ONE))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(SalesError.SALES_ORDER_NOT_DRAFT);
        }
    }
}
