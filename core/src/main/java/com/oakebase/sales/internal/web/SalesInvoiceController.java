package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.SalesInvoiceService;
import com.oakebase.sales.internal.web.request.RecordSalesInvoiceRequest;
import com.oakebase.sales.internal.web.response.SalesInvoiceResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for {@code SalesInvoice} — a customer's bill against one or more already-delivered lines.
 * Append-only: no update, no delete, no reverse endpoint (a genuine price correction is a delivery
 * reversal plus a new invoice, or a manual adjusting journal entry — never a mutation here, mirrors
 * {@code SupplierInvoiceController}'s own "Why"). {@code SALES.SELL} is checked per referenced
 * delivery's warehouse inside {@link SalesInvoiceService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/sales-invoices")
class SalesInvoiceController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final SalesInvoiceService invoices;

    SalesInvoiceController(SalesInvoiceService invoices) {
        this.invoices = invoices;
    }

    @PostMapping
    ResponseEntity<SalesInvoiceResponse> record(
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordSalesInvoiceRequest request) {

        IdempotentResult<SalesInvoiceResponse> result = invoices.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/sales-invoices/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @GetMapping("/{id}")
    SalesInvoiceResponse get(@PathVariable UUID id) {
        return invoices.getById(id);
    }
}
