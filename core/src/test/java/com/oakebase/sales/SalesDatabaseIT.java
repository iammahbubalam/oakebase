package com.oakebase.sales;

import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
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
 * migration declares it, mirroring {@code purchasing.PurchasingDatabaseIT} exactly. Rows are seeded
 * with raw SQL, bypassing every service. {@code sales_order}/{@code sales_order_line} are
 * deliberately absent — they are the one mutable, versioned aggregate in this module (plan 14's
 * "Why", direct mirror of {@code purchase_order}) and carry no such trigger.
 * {@code recurring_order_template} is absent for the same reason — plain mutable master data.
 */
@DisplayName("sales database constraints")
class SalesDatabaseIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID deliveryId;
    private UUID deliveryLineId;
    private UUID salesInvoiceId;
    private UUID salesInvoiceLineId;
    private UUID customerReceiptId;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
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
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);
        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        UUID salesOrderId = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', now()) RETURNING id
                """, UUID.class, organization, branch, warehouse, customer, unique("SO"));
        UUID salesOrderLineId = jdbc.queryForObject("""
                INSERT INTO sales.sales_order_line
                    (sales_order_id, line_no, product_id, uom_id, ordered_quantity, unit_price,
                     entered_quantity, entered_unit_price)
                VALUES (?, 1, ?, ?, 10, 70.0000, 10, 70.0000) RETURNING id
                """, UUID.class, salesOrderId, product, uom);

        deliveryId = jdbc.queryForObject("""
                INSERT INTO sales.delivery
                    (organization_id, branch_id, warehouse_id, customer_id, sales_order_id, delivery_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organization, branch, warehouse, customer, salesOrderId, unique("DLV"));
        deliveryLineId = jdbc.queryForObject("""
                INSERT INTO sales.delivery_line
                    (delivery_id, sales_order_id, sales_order_line_id, line_no, product_id, uom_id,
                     quantity, unit_cost)
                VALUES (?, ?, ?, 1, ?, ?, 10, 50.0000) RETURNING id
                """, UUID.class, deliveryId, salesOrderId, salesOrderLineId, product, uom);

        salesInvoiceId = jdbc.queryForObject("""
                INSERT INTO sales.sales_invoice (organization_id, branch_id, customer_id, invoice_no, occurred_at)
                VALUES (?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organization, branch, customer, unique("SINV"));
        salesInvoiceLineId = jdbc.queryForObject("""
                INSERT INTO sales.sales_invoice_line
                    (sales_invoice_id, delivery_line_id, line_no, quantity, unit_price, line_total)
                VALUES (?, ?, 1, 10, 70.0000, 700.0000) RETURNING id
                """, UUID.class, salesInvoiceId, deliveryLineId);

        customerReceiptId = jdbc.queryForObject("""
                INSERT INTO sales.customer_receipt
                    (organization_id, branch_id, customer_id, receipt_no, amount, payment_method, occurred_at)
                VALUES (?, ?, ?, ?, 700.0000, 'CASH', now()) RETURNING id
                """, UUID.class, organization, branch, customer, unique("RCT"));
    }

    private void assertAppendOnly(String table, UUID id, String updateColumn, String updateValue) {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE sales." + table + " SET " + updateColumn + " = " + updateValue + " WHERE id = ?", id))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM sales." + table + " WHERE id = ?", id))
                .hasMessageContaining("append-only");
        Integer surviving = jdbc.queryForObject(
                "SELECT count(*) FROM sales." + table + " WHERE id = ?", Integer.class, id);
        assertThat(surviving).as(table + " row must survive both refused writes").isEqualTo(1);
    }

    @Test
    @DisplayName("delivery rejects UPDATE and DELETE")
    void deliveryIsAppendOnly() {
        assertAppendOnly("delivery", deliveryId, "memo", "'tampered'");
    }

    @Test
    @DisplayName("delivery_line rejects UPDATE and DELETE")
    void deliveryLineIsAppendOnly() {
        assertAppendOnly("delivery_line", deliveryLineId, "quantity", "999");
    }

    @Test
    @DisplayName("sales_invoice rejects UPDATE and DELETE")
    void salesInvoiceIsAppendOnly() {
        assertAppendOnly("sales_invoice", salesInvoiceId, "memo", "'tampered'");
    }

    @Test
    @DisplayName("sales_invoice_line rejects UPDATE and DELETE")
    void salesInvoiceLineIsAppendOnly() {
        assertAppendOnly("sales_invoice_line", salesInvoiceLineId, "quantity", "999");
    }

    @Test
    @DisplayName("customer_receipt rejects UPDATE and DELETE")
    void customerReceiptIsAppendOnly() {
        assertAppendOnly("customer_receipt", customerReceiptId, "amount", "999");
    }
}
