package com.oakebase.purchasing;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test 7 (immutability): every append-only table in this module carries
 * {@code platform.forbid_mutation()} — proving the trigger actually fires, not just that the
 * migration declares it, the same way {@code InventoryDatabaseIT} proves it for
 * {@code stock_movement}. Rows are seeded with raw SQL, bypassing every service, so this is
 * genuinely a database-level guarantee rather than something the application layer merely happens
 * to respect. {@code purchase_order}/{@code purchase_order_line} are deliberately absent — they are
 * the one mutable, versioned aggregate in this module (plan 12's "Why") and carry no such trigger.
 */
@DisplayName("purchasing database constraints")
class PurchasingDatabaseIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID goodsReceiptId;
    private UUID goodsReceiptLineId;
    private UUID supplierInvoiceId;
    private UUID supplierInvoiceLineId;
    private UUID supplierPaymentId;
    private UUID directPurchaseId;
    private UUID directPurchaseLineId;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        UUID organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Immutable Co') RETURNING id
                """, UUID.class, unique("IM"));
        UUID branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organization, unique("BR"));
        UUID warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main')
                RETURNING id
                """, UUID.class, organization, unique("WH"));
        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id
                """, UUID.class, unique("PC"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Ghee', ?) RETURNING id
                """, UUID.class, organization, unique("GHE"), uom);
        UUID supplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Supplier')
                RETURNING id
                """, UUID.class, organization, unique("SUP"));

        UUID purchaseOrderId = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order
                    (organization_id, branch_id, supplier_id, po_no, status, occurred_at)
                VALUES (?, ?, ?, ?, 'APPROVED', now()) RETURNING id
                """, UUID.class, organization, branch, supplier, unique("PO"));
        UUID purchaseOrderLineId = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order_line
                    (purchase_order_id, line_no, product_id, uom_id, ordered_quantity, unit_cost)
                VALUES (?, 1, ?, ?, 10, 100.0000) RETURNING id
                """, UUID.class, purchaseOrderId, product, uom);

        goodsReceiptId = jdbc.queryForObject("""
                INSERT INTO purchasing.goods_receipt
                    (organization_id, branch_id, warehouse_id, supplier_id, purchase_order_id, grn_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organization, branch, warehouse, supplier, purchaseOrderId, unique("GRN"));
        goodsReceiptLineId = jdbc.queryForObject("""
                INSERT INTO purchasing.goods_receipt_line
                    (goods_receipt_id, purchase_order_id, purchase_order_line_id, line_no, product_id,
                     uom_id, quantity, unit_cost)
                VALUES (?, ?, ?, 1, ?, ?, 10, 100.0000) RETURNING id
                """, UUID.class, goodsReceiptId, purchaseOrderId, purchaseOrderLineId, product, uom);

        supplierInvoiceId = jdbc.queryForObject("""
                INSERT INTO purchasing.supplier_invoice
                    (organization_id, branch_id, supplier_id, invoice_no, supplier_invoice_no,
                     invoice_date, due_date, occurred_at)
                VALUES (?, ?, ?, ?, ?, CURRENT_DATE, CURRENT_DATE, now()) RETURNING id
                """, UUID.class, organization, branch, supplier, unique("INV"), unique("SINV"));
        supplierInvoiceLineId = jdbc.queryForObject("""
                INSERT INTO purchasing.supplier_invoice_line
                    (supplier_invoice_id, goods_receipt_line_id, line_no, quantity, unit_cost)
                VALUES (?, ?, 1, 10, 100.0000) RETURNING id
                """, UUID.class, supplierInvoiceId, goodsReceiptLineId);

        supplierPaymentId = jdbc.queryForObject("""
                INSERT INTO purchasing.supplier_payment
                    (organization_id, branch_id, supplier_id, payment_no, amount, payment_method, occurred_at)
                VALUES (?, ?, ?, ?, 1000.0000, 'CASH', now()) RETURNING id
                """, UUID.class, organization, branch, supplier, unique("PMT"));

        directPurchaseId = jdbc.queryForObject("""
                INSERT INTO purchasing.direct_purchase
                    (organization_id, branch_id, warehouse_id, supplier_id, reference_no, payment_method, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'CASH', now()) RETURNING id
                """, UUID.class, organization, branch, warehouse, supplier, unique("DP"));
        directPurchaseLineId = jdbc.queryForObject("""
                INSERT INTO purchasing.direct_purchase_line
                    (direct_purchase_id, line_no, product_id, uom_id, quantity, unit_cost)
                VALUES (?, 1, ?, ?, 10, 50.0000) RETURNING id
                """, UUID.class, directPurchaseId, product, uom);
    }

    private void assertAppendOnly(String table, UUID id, String updateColumn, String updateValue) {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE purchasing." + table + " SET " + updateColumn + " = " + updateValue + " WHERE id = ?", id))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM purchasing." + table + " WHERE id = ?", id))
                .hasMessageContaining("append-only");
        Integer surviving = jdbc.queryForObject(
                "SELECT count(*) FROM purchasing." + table + " WHERE id = ?", Integer.class, id);
        assertThat(surviving).as(table + " row must survive both refused writes").isEqualTo(1);
    }

    @Test
    @DisplayName("goods_receipt rejects UPDATE and DELETE")
    void goodsReceiptIsAppendOnly() {
        assertAppendOnly("goods_receipt", goodsReceiptId, "memo", "'tampered'");
    }

    @Test
    @DisplayName("goods_receipt_line rejects UPDATE and DELETE")
    void goodsReceiptLineIsAppendOnly() {
        assertAppendOnly("goods_receipt_line", goodsReceiptLineId, "quantity", "999");
    }

    @Test
    @DisplayName("supplier_invoice rejects UPDATE and DELETE")
    void supplierInvoiceIsAppendOnly() {
        assertAppendOnly("supplier_invoice", supplierInvoiceId, "memo", "'tampered'");
    }

    @Test
    @DisplayName("supplier_invoice_line rejects UPDATE and DELETE")
    void supplierInvoiceLineIsAppendOnly() {
        assertAppendOnly("supplier_invoice_line", supplierInvoiceLineId, "quantity", "999");
    }

    @Test
    @DisplayName("supplier_payment rejects UPDATE and DELETE")
    void supplierPaymentIsAppendOnly() {
        assertAppendOnly("supplier_payment", supplierPaymentId, "amount", "999");
    }

    @Test
    @DisplayName("direct_purchase rejects UPDATE and DELETE")
    void directPurchaseIsAppendOnly() {
        assertAppendOnly("direct_purchase", directPurchaseId, "memo", "'tampered'");
    }

    @Test
    @DisplayName("direct_purchase_line rejects UPDATE and DELETE")
    void directPurchaseLineIsAppendOnly() {
        assertAppendOnly("direct_purchase_line", directPurchaseLineId, "quantity", "999");
    }
}
