package com.oakebase.purchasing.internal.web;

import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.SupplierInvoiceService;
import com.oakebase.purchasing.internal.web.request.RecordSupplierInvoiceRequest;
import com.oakebase.purchasing.internal.web.response.SupplierInvoiceResponse;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.Set;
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

    /** Supplier invoices with live payment status. Newest first; every filter optional, {@code from}/{@code to} inclusive (core plan 18e). */
    @GetMapping
    CursorPage<SupplierInvoiceResponse> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID branchId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Set<PaymentStatus> paymentStatus,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return invoices.list(organizationId, branchId, supplierId, from, to, paymentStatus, cursor, limit);
    }

    @GetMapping("/{id}")
    SupplierInvoiceResponse get(@PathVariable UUID id) {
        return invoices.getById(id);
    }
}
