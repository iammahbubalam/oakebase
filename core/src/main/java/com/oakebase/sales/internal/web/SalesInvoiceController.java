package com.oakebase.sales.internal.web;

import com.oakebase.sales.api.type.PaymentStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.SalesInvoiceService;
import com.oakebase.sales.internal.web.request.RecordSalesInvoiceRequest;
import com.oakebase.sales.internal.web.view.SalesInvoiceResponse;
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
 * HTTP for {@code SalesInvoice} — a customer's bill against one or more already-delivered lines.
 * Append-only: no update, no delete, no reverse endpoint. There is no invoice correction path yet —
 * the delivery cannot be reversed once billed, and the generic journal reversal refuses a
 * {@code SALES_INVOICE} entry. A credit note is deferred with returns (see {@code docs/core/BACKLOG.md});
 * until then a mistake is corrected in the ledger only, by a manual adjusting journal entry, and the
 * invoice itself stays as recorded. {@code SALES.SELL} is checked per referenced
 * delivery's location inside {@link SalesInvoiceService}, never here (rule 12).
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
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SalesInvoiceResponse> record(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordSalesInvoiceRequest request) {

        IdempotentResult<SalesInvoiceResponse> result = invoices.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/sales-invoices/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Newest first, with live payment status; every filter optional, {@code from}/{@code to}
     *  inclusive (core plan 18e). */
    @GetMapping
    CursorPage<SalesInvoiceResponse> list(@RequestParam UUID organizationId,
                                          @RequestParam(required = false) UUID locationId,
                                          @RequestParam(required = false) UUID orgUnitId,
                                          @RequestParam(required = false) UUID customerId,
                                          @RequestParam(required = false) Instant from,
                                          @RequestParam(required = false) Instant to,
                                          @RequestParam(required = false) Set<PaymentStatus> paymentStatus,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(required = false) String cursor,
                                          @RequestParam(defaultValue = "50") int limit) {
        return invoices.list(organizationId, locationId, orgUnitId, customerId, from, to, paymentStatus, q, cursor, limit);
    }

    @GetMapping("/{id}")
    SalesInvoiceResponse get(@PathVariable UUID id) {
        return invoices.getById(id);
    }
}
