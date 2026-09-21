package com.oakebase.sales.internal.web;

import com.oakebase.sales.internal.service.CustomerStatementService;
import com.oakebase.sales.internal.web.response.CustomerStatementLineResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Plan 14's customer statement — every sale and every receipt for a customer, chronological.
 * {@code SALES.READ} is checked at the organization inside {@link CustomerStatementService}, never
 * here (rule 12). Mirrors {@code purchasing.SupplierStatementController} exactly.
 */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/statement")
class CustomerStatementController {

    private final CustomerStatementService statements;

    CustomerStatementController(CustomerStatementService statements) {
        this.statements = statements;
    }

    @GetMapping
    List<CustomerStatementLineResponse> statementFor(
            @PathVariable UUID customerId,
            @RequestParam UUID organizationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return statements.statementFor(organizationId, customerId, from, to);
    }
}
