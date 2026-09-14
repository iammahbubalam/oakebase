package com.oakebase.inventory.internal.web;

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
    ReservationServiceImpl.ReservationPage list(
            @RequestParam UUID warehouseId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) ReservationStatus status,
            @RequestParam(required = false) Instant cursorCreatedAt,
            @RequestParam(required = false) UUID cursorId,
            @RequestParam(defaultValue = "50") int limit) {
        return reservations.listForWarehouse(warehouseId, productId, status,
                cursorCreatedAt, cursorId, limit);
    }
}
