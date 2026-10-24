package com.oakebase.purchasing.internal.web;

import com.oakebase.purchasing.internal.service.SupplierOpenItemService;
import com.oakebase.purchasing.internal.web.response.SupplierOpenItemsResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * HTTP for a supplier's open items (core plan 43, X3d): the bills the business still owes on and the money paid that is not yet
 * applied. Read-only; {@code PURCHASING.READ} at the organization is checked in the service (rule 12).
 */
@RestController
@RequestMapping("/api/v1/suppliers/{supplierId}/open-items")
class SupplierOpenItemController {

    private final SupplierOpenItemService openItems;

    SupplierOpenItemController(SupplierOpenItemService openItems) {
        this.openItems = openItems;
    }

    /** {@code asOf} is a day, the end of it in the organization's own time zone; omit it for now. */
    @GetMapping
    SupplierOpenItemsResponse get(@PathVariable UUID supplierId, @RequestParam UUID organizationId,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return openItems.of(organizationId, supplierId, asOf);
    }
}
