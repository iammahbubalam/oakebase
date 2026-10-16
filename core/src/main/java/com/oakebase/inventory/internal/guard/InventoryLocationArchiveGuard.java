package com.oakebase.inventory.internal.guard;

import com.oakebase.platform.api.guard.LocationArchiveGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Stock is {@code inventory}'s, so whether a location may be archived is partly its answer (core plan 25): a
 * location that still holds stock, has stock set aside for an order, or sits at an end of a transfer that has not
 * finished would be stranded - the ledger would keep quantities at a place nobody can reach. This closes the
 * "archive must refuse while stock exists" gap that the old warehouse service carried as a TODO since the
 * first phase.
 *
 * <p>A read inside the archiving transaction: no authorization, no writes, and a location this module has never
 * heard of simply has no blockers. Plain SQL on purpose - three counts, no aggregate to load.
 */
@Component
class InventoryLocationArchiveGuard implements LocationArchiveGuard {

    private final JdbcTemplate jdbc;

    InventoryLocationArchiveGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<String> blockersOf(UUID locationId) {
        List<String> blockers = new ArrayList<>();

        int products = count("""
                SELECT count(DISTINCT product_id) FROM inventory.stock_balance
                WHERE location_id = ? AND quantity_on_hand <> 0
                """, locationId);
        if (products > 0) {
            blockers.add(products + (products == 1 ? " product still holds" : " products still hold")
                    + " stock here - move it out first");
        }

        int reservations = count("""
                SELECT count(*) FROM inventory.stock_reservation WHERE location_id = ? AND status = 'ACTIVE'
                """, locationId);
        if (reservations > 0) {
            blockers.add(reservations + (reservations == 1 ? " order still has" : " orders still have")
                    + " stock set aside here");
        }

        int transfers = count("""
                SELECT count(*) FROM inventory.stock_transfer
                WHERE (from_location_id = ? OR to_location_id = ?) AND status IN ('REQUESTED', 'DISPATCHED')
                """, locationId, locationId);
        if (transfers > 0) {
            blockers.add(transfers + (transfers == 1 ? " stock transfer is" : " stock transfers are")
                    + " still open to or from it");
        }
        return blockers;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
