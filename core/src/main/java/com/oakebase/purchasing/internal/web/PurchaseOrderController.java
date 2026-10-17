package com.oakebase.purchasing.internal.web;

import com.oakebase.platform.api.web.CursorPage;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.purchasing.internal.service.PurchaseOrderService;
import com.oakebase.purchasing.internal.web.request.CreatePurchaseOrderRequest;
import com.oakebase.purchasing.internal.web.response.PurchaseOrderResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for {@code PurchaseOrder} — the only document in this module with a draft/approval
 * lifecycle. State transitions are commands, never {@code PATCH status} (spec §13.1):
 * {@code /approve}, {@code /cancel}, {@code /close}. Every mutating route requires
 * {@code Idempotency-Key} (rule 13). Authorization (permission and scope) is enforced entirely in
 * {@link PurchaseOrderService} (rule 12) — nothing here decides who may do what.
 */
@RestController
@RequestMapping("/api/v1/purchase-orders")
class PurchaseOrderController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final PurchaseOrderService orders;

    PurchaseOrderController(PurchaseOrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<PurchaseOrderResponse> create(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePurchaseOrderRequest request) {

        IdempotentResult<PurchaseOrderResponse> result = orders.create(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/purchase-orders/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @PostMapping("/{id}/approve")
    ResponseEntity<PurchaseOrderResponse> approve(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<PurchaseOrderResponse> result = orders.approve(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<PurchaseOrderResponse> cancel(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<PurchaseOrderResponse> result = orders.cancel(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/close")
    ResponseEntity<PurchaseOrderResponse> close(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<PurchaseOrderResponse> result = orders.close(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    PurchaseOrderResponse get(@PathVariable UUID id) {
        return orders.getById(id);
    }

    /** All-or-nothing by organization scope — an unauthorized caller gets an empty page, never a
     *  403, matching {@code PurchaseOrderService.listFor}'s own contract. Keyset-paginated the same
     *  way every list is (core plan 18): no {@code cursor} means "from the start", and the answer's
     *  {@code nextCursor} is passed back verbatim for the next page. */
    @GetMapping
    CursorPage<PurchaseOrderResponse> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) PurchaseOrderStatus status,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return orders.listFor(organizationId, status, supplierId, q, cursor, limit);
    }
}
