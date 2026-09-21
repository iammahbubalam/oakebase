package com.oakebase.purchasing.internal.web;

import com.oakebase.purchasing.internal.service.SupplierStatementService;
import com.oakebase.purchasing.internal.web.response.SupplierStatementLineResponse;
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
 * Plan 13's supplier statement — every purchase and every payment for a supplier, chronological.
 * {@code PURCHASING.READ} is checked at the organization inside {@link SupplierStatementService},
 * never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/suppliers/{supplierId}/statement")
class SupplierStatementController {

    private final SupplierStatementService statements;

    SupplierStatementController(SupplierStatementService statements) {
        this.statements = statements;
    }

    @GetMapping
    List<SupplierStatementLineResponse> statementFor(
            @PathVariable UUID supplierId,
            @RequestParam UUID organizationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return statements.statementFor(organizationId, supplierId, from, to);
    }
}
