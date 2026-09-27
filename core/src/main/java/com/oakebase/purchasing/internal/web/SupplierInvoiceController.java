package com.oakebase.purchasing.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.SupplierInvoiceService;
import com.oakebase.purchasing.internal.web.request.RecordSupplierInvoiceRequest;
import com.oakebase.purchasing.internal.web.response.SupplierInvoiceResponse;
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
 * HTTP for {@code SupplierInvoice} — a supplier's bill against one or more already-received GRN
 * lines. Append-only: no update, no delete, no reverse endpoint (a genuine price correction is a
 * goods receipt reversal plus a new invoice, or a manual adjusting journal entry — never a mutation
 * here, per the aggregate's own "Why"). {@code PURCHASING.INVOICE} is checked at the organization
 * inside {@link SupplierInvoiceService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/supplier-invoices")
class SupplierInvoiceController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final SupplierInvoiceService invoices;

    SupplierInvoiceController(SupplierInvoiceService invoices) {
        this.invoices = invoices;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SupplierInvoiceResponse> record(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordSupplierInvoiceRequest request) {

        IdempotentResult<SupplierInvoiceResponse> result = invoices.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/supplier-invoices/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @GetMapping("/{id}")
    SupplierInvoiceResponse get(@PathVariable UUID id) {
        return invoices.getById(id);
    }
}
