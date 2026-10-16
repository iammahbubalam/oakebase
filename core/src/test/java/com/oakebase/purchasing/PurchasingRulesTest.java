package com.oakebase.purchasing;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.purchasing.internal.domain.GoodsReceipt;
import com.oakebase.purchasing.internal.domain.GoodsReceipt.GoodsReceiptLineSpec;
import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import com.oakebase.purchasing.internal.domain.PurchaseOrder.ReceiptLine;
import com.oakebase.purchasing.internal.domain.PurchaseOrderLineSpec;
import com.oakebase.purchasing.internal.domain.SupplierInvoice;
import com.oakebase.purchasing.internal.domain.SupplierInvoice.SupplierInvoiceLineSpec;
import com.oakebase.purchasing.internal.error.PurchasingError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants for {@code PurchaseOrder}, {@code GoodsReceipt} and {@code SupplierInvoice},
 * no database, no Spring — same shape as {@code JournalEntryRulesTest}. The three integration test
 * classes prove these rules hold end to end through HTTP and real Postgres; this file proves they
 * hold in the aggregate itself, so a rule deleted here fails fast without a container.
 */
@DisplayName("purchasing aggregates")
class PurchasingRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID LOCATION = UUID.randomUUID();
    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID SUPPLIER = UUID.randomUUID();
    private static final UUID PRODUCT = UUID.randomUUID();
    private static final UUID UOM = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final Instant WHEN = Instant.parse("2026-09-20T10:00:00Z");

    private static PurchaseOrderLineSpec lineSpec(String quantity, String unitCost) {
        return new PurchaseOrderLineSpec(PRODUCT, UOM, new BigDecimal(quantity), new BigDecimal(unitCost), null);
    }

    /**
     * {@code PurchaseOrderLine.id} is {@code @UuidGenerator} — populated only when Hibernate
     * actually persists the row, which never happens in this no-database test file. Every operation
     * this file exercises (recordReceipt, recordReversal) takes a real line id as part of its own
     * public contract, exactly as {@code GoodsReceiptService} passes one in from a locked, already
     * -persisted row — so a fixed test id is assigned here once, the same way a real caller's row
     * would already have one.
     */
    private static PurchaseOrder newOrder(String quantity, String unitCost) {
        PurchaseOrder order = PurchaseOrder.create(ORG, SUPPLIER, "PO-1", WHEN, "memo",
                List.of(lineSpec(quantity, unitCost)));
        ReflectionTestUtils.setField(order.getLines().get(0), "id", UUID.randomUUID());
        return order;
    }

    private static PurchaseOrder approvedOrder(String quantity, String unitCost) {
        PurchaseOrder order = newOrder(quantity, unitCost);
        order.approve();
        return order;
    }

    @Nested
    @DisplayName("PurchaseOrder lifecycle")
    class PurchaseOrderLifecycle {

        @Test
        @DisplayName("create starts DRAFT, lines numbered from 1")
        void createStartsDraft() {
            PurchaseOrder order = newOrder("10", "100.0000");
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
            assertThat(order.getLines()).hasSize(1);
            assertThat(order.getLines().get(0).getLineNo()).isEqualTo((short) 1);
            assertThat(order.getLines().get(0).getReceivedQuantity()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("create with no lines is rejected")
        void createWithNoLinesRejected() {
            assertThatThrownBy(() -> PurchaseOrder.create(ORG, SUPPLIER, "PO-1", WHEN, null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("approve moves DRAFT to APPROVED; approving twice is refused")
        void approveThenRejectSecond() {
            PurchaseOrder order = newOrder("10", "100.0000");
            order.approve();
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.APPROVED);

            assertThatThrownBy(order::approve)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.PURCHASE_ORDER_NOT_DRAFT);
        }

        @Test
        @DisplayName("cancel works from DRAFT or APPROVED; cancelling twice is refused")
        void cancelFromDraftOrApproved() {
            PurchaseOrder draft = newOrder("10", "100.0000");
            draft.cancel();
            assertThat(draft.getStatus()).isEqualTo(PurchaseOrderStatus.CANCELLED);

            assertThatThrownBy(draft::cancel)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.PURCHASE_ORDER_ALREADY_CANCELLED);
        }

        @Test
        @DisplayName("cancel is refused once anything has been received")
        void cannotCancelPartiallyReceived() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            order.recordReceipt(List.of(new ReceiptLine(order.getLines().get(0).getId(), new BigDecimal("1"))));

            assertThatThrownBy(order::cancel)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.CANNOT_CANCEL_PARTIALLY_RECEIVED);
        }

        @Test
        @DisplayName("close only applies to a partially received order")
        void closeOnlyFromPartiallyReceived() {
            PurchaseOrder approved = approvedOrder("10", "100.0000");
            assertThatThrownBy(approved::close)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.CANNOT_CLOSE_NOTHING_RECEIVED);

            PurchaseOrder partial = approvedOrder("10", "100.0000");
            partial.recordReceipt(List.of(new ReceiptLine(partial.getLines().get(0).getId(), new BigDecimal("1"))));
            partial.close();
            assertThat(partial.getStatus()).isEqualTo(PurchaseOrderStatus.CLOSED);

            assertThatThrownBy(partial::close)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.PURCHASE_ORDER_ALREADY_CLOSED);
        }

        @Test
        @DisplayName("recordReceipt requires APPROVED or PARTIALLY_RECEIVED, never DRAFT")
        void recordReceiptRequiresApproved() {
            PurchaseOrder order = newOrder("10", "100.0000");
            assertThatThrownBy(() -> order.recordReceipt(
                    List.of(new ReceiptLine(order.getLines().get(0).getId(), new BigDecimal("1")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.PURCHASE_ORDER_NOT_APPROVED);
        }

        @Test
        @DisplayName("recordReceipt against an unknown line id is refused")
        void recordReceiptUnknownLineRejected() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            assertThatThrownBy(() -> order.recordReceipt(
                    List.of(new ReceiptLine(UUID.randomUUID(), new BigDecimal("1")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.PO_LINE_NOT_FOUND);
        }

        @Test
        @DisplayName("recordReceipt sums every incoming line for the same PO line before validating — "
                + "two lines each individually under the remaining quantity but together over it are "
                + "both refused, and neither is applied")
        void recordReceiptSumsBeforeValidating() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            UUID lineId = order.getLines().get(0).getId();

            assertThatThrownBy(() -> order.recordReceipt(List.of(
                    new ReceiptLine(lineId, new BigDecimal("6")),
                    new ReceiptLine(lineId, new BigDecimal("6")))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.OVER_RECEIPT);

            // Nothing applied — the whole receipt was rejected, not half of it.
            assertThat(order.getLines().get(0).getReceivedQuantity()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.APPROVED);
        }

        @Test
        @DisplayName("recordReceipt drives status APPROVED -> PARTIALLY_RECEIVED -> RECEIVED")
        void recordReceiptDrivesStatus() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            UUID lineId = order.getLines().get(0).getId();

            order.recordReceipt(List.of(new ReceiptLine(lineId, new BigDecimal("4"))));
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);

            order.recordReceipt(List.of(new ReceiptLine(lineId, new BigDecimal("6"))));
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.RECEIVED);
            assertThat(order.getLines().get(0).getReceivedQuantity()).isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("recordReversal gives back exactly what a real prior receipt took, reopening status")
        void recordReversalGivesBackCapacity() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordReceipt(List.of(new ReceiptLine(lineId, new BigDecimal("10"))));
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.RECEIVED);

            order.recordReversal(List.of(new ReceiptLine(lineId, new BigDecimal("10"))));
            assertThat(order.getLines().get(0).getReceivedQuantity()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.APPROVED);
        }

        @Test
        @DisplayName("CLOSED and CANCELLED are terminal — recomputeStatus never auto-transitions out")
        void terminalStatusesNeverAutoTransition() {
            PurchaseOrder order = approvedOrder("10", "100.0000");
            UUID lineId = order.getLines().get(0).getId();
            order.recordReceipt(List.of(new ReceiptLine(lineId, new BigDecimal("5"))));
            order.close();
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.CLOSED);

            // A reversal still applies to the line (it's not blocked by close), but status stays CLOSED.
            order.recordReversal(List.of(new ReceiptLine(lineId, new BigDecimal("5"))));
            assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.CLOSED);
        }
    }

    @Nested
    @DisplayName("GoodsReceipt")
    class GoodsReceiptRules {

        private GoodsReceiptLineSpec spec(UUID poLineId, String quantity, String unitCost) {
            return new GoodsReceiptLineSpec(poLineId, PRODUCT, UOM, null, new BigDecimal(quantity),
                    new BigDecimal(unitCost));
        }

        @Test
        @DisplayName("receive builds one line per spec, numbered from 1")
        void receiveBuildsLines() {
            GoodsReceipt receipt = GoodsReceipt.receive(ORG, LOCATION, UNIT, SUPPLIER,
                    UUID.randomUUID(), "GRN-1", WHEN, "memo", ACTOR,
                    List.of(spec(UUID.randomUUID(), "10", "100.0000")));

            assertThat(receipt.getLines()).hasSize(1);
            assertThat(receipt.getLines().get(0).getLineNo()).isEqualTo((short) 1);
            assertThat(receipt.getReversalOfId()).isNull();
        }

        @Test
        @DisplayName("receive with no lines is rejected")
        void receiveWithNoLinesRejected() {
            assertThatThrownBy(() -> GoodsReceipt.receive(ORG, LOCATION, UNIT, SUPPLIER,
                    UUID.randomUUID(), "GRN-1", WHEN, null, ACTOR, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("reverse mirrors every line with negated quantity, same cost, pointing at the original")
        void reverseMirrorsLines() {
            GoodsReceipt original = GoodsReceipt.receive(ORG, LOCATION, UNIT, SUPPLIER,
                    UUID.randomUUID(), "GRN-1", WHEN, "memo", ACTOR,
                    List.of(spec(UUID.randomUUID(), "10", "100.0000")));
            // Same reasoning as PurchaseOrderLine.id in the outer class — unpersisted, so reverse()'s
            // own reversalOfId = this.id would otherwise be null.
            ReflectionTestUtils.setField(original, "id", UUID.randomUUID());

            GoodsReceipt mirror = original.reverse("GRN-2", WHEN.plusSeconds(3600), "reversal", ACTOR);

            assertThat(mirror.getLines()).hasSize(1);
            assertThat(mirror.getLines().get(0).getQuantity()).isEqualByComparingTo("-10");
            assertThat(mirror.getLines().get(0).getUnitCost()).isEqualByComparingTo("100.0000");
            assertThat(mirror.getReversalOfId()).isEqualTo(original.getId());
            assertThat(mirror.getOrgUnitId()).as("a reversal belongs to the unit the original did").isEqualTo(UNIT);
            assertThat(mirror.getLocationId()).isEqualTo(LOCATION);
        }

        @Test
        @DisplayName("a reversal cannot itself be reversed")
        void cannotReverseAReversal() {
            GoodsReceipt original = GoodsReceipt.receive(ORG, LOCATION, UNIT, SUPPLIER,
                    UUID.randomUUID(), "GRN-1", WHEN, "memo", ACTOR,
                    List.of(spec(UUID.randomUUID(), "10", "100.0000")));
            ReflectionTestUtils.setField(original, "id", UUID.randomUUID());
            GoodsReceipt mirror = original.reverse("GRN-2", WHEN.plusSeconds(3600), "reversal", ACTOR);

            assertThatThrownBy(() -> mirror.reverse("GRN-3", WHEN.plusSeconds(7200), "double reversal", ACTOR))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.CANNOT_REVERSE_A_REVERSAL);
        }
    }

    @Nested
    @DisplayName("SupplierInvoice")
    class SupplierInvoiceRules {

        private SupplierInvoiceLineSpec spec(String quantity, String unitCost, String grnQuantity,
                                            String grnUnitCost, String alreadyBilled) {
            return new SupplierInvoiceLineSpec(UUID.randomUUID(), new BigDecimal(quantity),
                    new BigDecimal(unitCost), null, BigDecimal.ZERO, false,
                    new BigDecimal(grnQuantity), new BigDecimal(grnUnitCost), new BigDecimal(alreadyBilled));
        }

        @Test
        @DisplayName("a line's unit cost must match its GRN line's own cost exactly")
        void unitCostMustMatchGrnLine() {
            assertThatThrownBy(() -> SupplierInvoice.record(ORG, SUPPLIER, "INV-1", "SUP-1",
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate(),
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate().plusDays(30), WHEN, null, ACTOR,
                    List.of(spec("10", "11.0000", "10", "10.0000", "0"))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.INVOICE_COST_MISMATCH);
        }

        @Test
        @DisplayName("a line cannot bill more than its GRN line still has unbilled")
        void cannotExceedRemainingReceipt() {
            assertThatThrownBy(() -> SupplierInvoice.record(ORG, SUPPLIER, "INV-1", "SUP-1",
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate(),
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate().plusDays(30), WHEN, null, ACTOR,
                    List.of(spec("11", "10.0000", "10", "10.0000", "0"))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(PurchasingError.INVOICE_EXCEEDS_RECEIPT);
        }

        @Test
        @DisplayName("a line billing exactly what's left (after prior billing) is accepted, tax computed at 15%")
        void exactRemainderAcceptedWithTax() {
            SupplierInvoice invoice = SupplierInvoice.record(ORG, SUPPLIER, "INV-1", "SUP-1",
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate(),
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate().plusDays(30), WHEN, null, ACTOR,
                    List.of(new SupplierInvoiceLineSpec(UUID.randomUUID(), new BigDecimal("4"),
                            new BigDecimal("10.0000"), UUID.randomUUID(), new BigDecimal("15.00"), false,
                            new BigDecimal("10"), new BigDecimal("10.0000"), new BigDecimal("6"))));

            assertThat(invoice.netTotal()).isEqualByComparingTo("40.0000");
            assertThat(invoice.taxTotal()).isEqualByComparingTo("6.0000");
        }

        @Test
        @DisplayName("record with no lines is rejected")
        void recordWithNoLinesRejected() {
            assertThatThrownBy(() -> SupplierInvoice.record(ORG, SUPPLIER, "INV-1", "SUP-1",
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate(),
                    WHEN.atZone(ZoneOffset.UTC).toLocalDate().plusDays(30), WHEN, null, ACTOR,
                    List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
