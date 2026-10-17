package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V19 (core plan 34): a document-number search is only fast if the query is written as the index expression. The
 * predicate below is the one {@code DocumentKeyset.containing} generates; with sequential scans switched off the
 * planner must pick the named trigram index for it, on every searched column. Switching them off is the point: on a
 * test-sized table a sequential scan would always win, and the test would prove nothing about the expression.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@DisplayName("document number search indexes")
class DocumentSearchIndexIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private static final Map<String, String[]> INDEXES = Map.ofEntries(
            Map.entry("sales_order_no_search_idx", new String[]{"sales.sales_order", "order_no"}),
            Map.entry("delivery_no_search_idx", new String[]{"sales.delivery", "delivery_no"}),
            Map.entry("sales_invoice_no_search_idx", new String[]{"sales.sales_invoice", "invoice_no"}),
            Map.entry("customer_receipt_no_search_idx", new String[]{"sales.customer_receipt", "receipt_no"}),
            Map.entry("purchase_order_no_search_idx", new String[]{"purchasing.purchase_order", "po_no"}),
            Map.entry("goods_receipt_no_search_idx", new String[]{"purchasing.goods_receipt", "grn_no"}),
            Map.entry("supplier_invoice_no_search_idx", new String[]{"purchasing.supplier_invoice", "invoice_no"}),
            Map.entry("supplier_invoice_ref_search_idx", new String[]{"purchasing.supplier_invoice", "supplier_invoice_no"}),
            Map.entry("supplier_payment_no_search_idx", new String[]{"purchasing.supplier_payment", "payment_no"}),
            Map.entry("direct_purchase_ref_search_idx", new String[]{"purchasing.direct_purchase", "reference_no"}));

    @Test
    @DisplayName("every searched number column is served by its trigram index, and none was left INVALID")
    void searchUsesTheIndex() {
        List<String> plans = jdbc.execute((java.sql.Connection connection) -> {
            List<String> found = new ArrayList<>();
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET enable_seqscan = off");
                for (Map.Entry<String, String[]> index : INDEXES.entrySet()) {
                    String table = index.getValue()[0];
                    String column = index.getValue()[1];
                    try (var rows = statement.executeQuery("EXPLAIN SELECT id FROM " + table
                            + " WHERE (lower(" + column + ") LIKE '%0421%' ESCAPE '\\')")) {
                        StringBuilder plan = new StringBuilder();
                        while (rows.next()) {
                            plan.append(rows.getString(1)).append('\n');
                        }
                        found.add(index.getKey() + " :: " + plan);
                    }
                }
                statement.execute("RESET enable_seqscan");
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
            return found;
        });

        for (String plan : plans) {
            String name = plan.substring(0, plan.indexOf(" :: "));
            String chosen = plan.substring(plan.indexOf(" :: ") + 4);
            assertThat(chosen).as("the planner should use " + name).contains("Bitmap Index Scan on " + name);
        }
        assertThat(jdbc.queryForList("""
                SELECT c.relname FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
                WHERE NOT i.indisvalid AND c.relname LIKE '%search_idx'
                """, String.class)).as("a failed concurrent build leaves an INVALID index behind").isEmpty();
    }
}
