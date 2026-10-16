package com.oakebase.sales.internal.guard;

import com.oakebase.platform.api.guard.LocationArchiveGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Orders are {@code sales}'s, so whether a location may be archived is partly its answer (core plan 25): an
 * order that is still being taken or delivered would be left selling from a place nobody can use, and a delivery
 * template that names the location would fail every time it is due. Counted, not loaded - a read inside the
 * archiving transaction, no authorization, no writes; a location this module has never heard of has no blockers.
 */
@Component
class SalesLocationArchiveGuard implements LocationArchiveGuard {

    private final JdbcTemplate jdbc;

    SalesLocationArchiveGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<String> blockersOf(UUID locationId) {
        List<String> blockers = new ArrayList<>();

        int orders = count("""
                SELECT count(*) FROM sales.sales_order
                WHERE location_id = ? AND status IN ('DRAFT', 'CONFIRMED', 'PARTIALLY_DELIVERED')
                """, locationId);
        if (orders > 0) {
            blockers.add(orders + (orders == 1 ? " sales order is" : " sales orders are")
                    + " still open here - deliver or cancel " + (orders == 1 ? "it" : "them") + " first");
        }

        int templates = count("""
                SELECT count(*) FROM sales.recurring_order_template
                WHERE location_id = ? AND status <> 'ARCHIVED'
                """, locationId);
        if (templates > 0) {
            blockers.add(templates + (templates == 1 ? " delivery template still names" : " delivery templates still name")
                    + " it - archive " + (templates == 1 ? "it" : "them") + " first");
        }
        // Goods that left here but were never billed: an invoice must name its delivery's own, active location,
        // so archiving now would leave receivables nobody can raise until it is reactivated.
        int unbilled = count("""
                SELECT count(DISTINCT d.id) FROM sales.delivery d
                JOIN sales.delivery_line dl ON dl.delivery_id = d.id
                WHERE d.location_id = ? AND d.reversal_of_id IS NULL
                  AND NOT EXISTS (SELECT 1 FROM sales.delivery r WHERE r.reversal_of_id = d.id)
                  AND dl.quantity > COALESCE((SELECT SUM(il.quantity) FROM sales.sales_invoice_line il
                                              WHERE il.delivery_line_id = dl.id), 0)
                """, locationId);
        if (unbilled > 0) {
            blockers.add(unbilled + (unbilled == 1 ? " delivery is" : " deliveries are")
                    + " not fully invoiced yet - invoice " + (unbilled == 1 ? "it" : "them") + " first");
        }
        return blockers;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
