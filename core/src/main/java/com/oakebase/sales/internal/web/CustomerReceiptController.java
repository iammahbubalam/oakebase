package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.CustomerReceiptService;
import com.oakebase.sales.internal.web.request.ApplyReceiptRequest;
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
 * HTTP for {@code CustomerReceipt} — a payment received from a customer, and which invoices it settles: the one the request
 * names, several, or none (an advance, applied later). Append-only, no update, no delete, no reverse — a wrongly recorded
 * receipt is corrected with a manual adjusting journal entry; a wrong <em>match</em> is taken back with {@code unapply}.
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

    /**
     * Applies more of the receipt's unallocated money to invoices (an advance, say). {@code Idempotency-Key} required; the
     * answer is the receipt with its matches. {@code SALES.RECEIVE} at the receipt's place is checked in the service.
     */
    @PostMapping("/{id}/allocations")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerReceiptResponse> apply(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @PathVariable UUID id, @Valid @RequestBody ApplyReceiptRequest request) {
        IdempotentResult<CustomerReceiptResponse> result = receipts.apply(IdempotencyKey.require(idempotencyKey), request.toCommand(id));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    /**
     * Takes one of the receipt's matches back, whole. Nothing is posted; the invoice owes that much again and the receipt has it
     * to apply elsewhere. {@code Idempotency-Key} required; a match already undone is {@code 409}.
     */
    @PostMapping("/{id}/allocations/{allocationId}/unapply")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerReceiptResponse> unapply(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @PathVariable UUID id, @PathVariable UUID allocationId) {
        IdempotentResult<CustomerReceiptResponse> result = receipts.unapply(IdempotencyKey.require(idempotencyKey), id, allocationId);
        return ResponseEntity.status(result.status()).body(result.body());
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
