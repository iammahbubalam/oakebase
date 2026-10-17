package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.CustomerReceiptService;
import com.oakebase.sales.internal.web.request.RecordCustomerReceiptRequest;
import com.oakebase.sales.internal.web.view.CustomerReceiptResponse;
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
import java.util.UUID;

/**
 * HTTP for {@code CustomerReceipt} — a payment received from a customer, allocated in full to the
 * one document the request names ({@code paidDocumentType}/{@code paidDocumentId}). Append-only, no
 * update, no delete, no reverse — a wrongly recorded receipt is corrected with a manual adjusting
 * journal entry, since there is no downstream document referencing this one to keep consistent.
 * {@code SALES.RECEIVE} is checked at the organization inside {@link CustomerReceiptService}, never
 * here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/customer-receipts")
class CustomerReceiptController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final CustomerReceiptService receipts;

    CustomerReceiptController(CustomerReceiptService receipts) {
        this.receipts = receipts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerReceiptResponse> record(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordCustomerReceiptRequest request) {

        IdempotentResult<CustomerReceiptResponse> result = receipts.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/customer-receipts/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Newest first; every filter optional, {@code from}/{@code to} inclusive (core plan 18e). */
    @GetMapping
    CursorPage<CustomerReceiptResponse> list(@RequestParam UUID organizationId,
                                             @RequestParam(required = false) UUID locationId,
                                             @RequestParam(required = false) UUID orgUnitId,
                                             @RequestParam(required = false) UUID customerId,
                                             @RequestParam(required = false) Instant from,
                                             @RequestParam(required = false) Instant to,
                                             @RequestParam(required = false) String q,
                                             @RequestParam(required = false) String cursor,
                                             @RequestParam(defaultValue = "50") int limit) {
        return receipts.list(organizationId, locationId, orgUnitId, customerId, from, to, q, cursor, limit);
    }

    @GetMapping("/{id}")
    CustomerReceiptResponse get(@PathVariable UUID id) {
        return receipts.getById(id);
    }
}
