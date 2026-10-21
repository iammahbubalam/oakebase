package com.oakebase.sales.internal.web;

import com.oakebase.sales.internal.service.CustomerOpenItemService;
import com.oakebase.sales.internal.web.view.CustomerOpenItemsResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * HTTP for a customer's open items (core plan 43, X3c): the invoices they still owe on and the money they paid that is not yet
 * applied. Read-only; {@code SALES.READ} at the organization is checked in the service (rule 12).
 */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/open-items")
class CustomerOpenItemController {

    private final CustomerOpenItemService openItems;

    CustomerOpenItemController(CustomerOpenItemService openItems) {
        this.openItems = openItems;
    }

    /** {@code asOf} is a day, the end of it in the organization's own time zone; omit it for now. */
    @GetMapping
    CustomerOpenItemsResponse get(@PathVariable UUID customerId, @RequestParam UUID organizationId,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return openItems.of(organizationId, customerId, asOf);
    }
}
