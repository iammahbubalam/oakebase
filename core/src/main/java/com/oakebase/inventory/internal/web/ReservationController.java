package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.internal.service.ReservationServiceImpl;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * The one HTTP-reachable piece of reservations (plan 11) — ops visibility only. {@code reserve}/
 * {@code consume}/{@code release} have no HTTP endpoint; a reservation only ever makes sense tied
 * to an order that does not exist yet ({@code sales}).
 */
@RestController
@RequestMapping("/api/v1/inventory/reservations")
class ReservationController {

    private final ReservationServiceImpl reservations;

    ReservationController(ReservationServiceImpl reservations) {
        this.reservations = reservations;
    }

    @GetMapping
    CursorPage<StockReservationView> list(
            @RequestParam UUID warehouseId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) ReservationStatus status,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return reservations.listForWarehouse(warehouseId, productId, status, cursor, limit);
    }
}
