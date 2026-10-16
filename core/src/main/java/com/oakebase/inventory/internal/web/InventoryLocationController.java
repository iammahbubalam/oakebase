package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.view.StockAvailabilityView;
import com.oakebase.inventory.api.view.LocationOptionView;
import com.oakebase.inventory.internal.service.LocationDirectory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * The locations stock can be held at, and what each could hand over (core plans 23 and 25). Read-only; the
 * locations themselves are organization's master data and keep their own endpoints.
 */
@RestController
@RequestMapping("/api/v1")
class InventoryLocationController {

    private final LocationDirectory directory;

    InventoryLocationController(LocationDirectory directory) {
        this.directory = directory;
    }

    /**
     * Picker for "send to", "ask from", "receive at": the active locations the caller may see. Someone who may
     * request transfers sees every location stock could be requested from, not only those they hold a grant at.
     */
    @GetMapping("/inventory/locations")
    List<LocationOptionView> list(@RequestParam UUID organizationId, @RequestParam(required = false) String q) {
        return directory.list(organizationId, q);
    }

    /** Where a product is, and how much of it could be sent: what a store checks before asking a location. */
    @GetMapping("/inventory/availability")
    List<StockAvailabilityView> availability(@RequestParam UUID organizationId, @RequestParam UUID productId) {
        return directory.availability(organizationId, productId);
    }
}
