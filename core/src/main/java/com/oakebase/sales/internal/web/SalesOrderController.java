package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.web.CursorPage;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.service.SalesOrderService;
import com.oakebase.sales.internal.web.request.CreateSalesOrderRequest;
import com.oakebase.sales.internal.web.request.PriceSalesOrderLineRequest;
import com.oakebase.sales.internal.web.view.SalesOrderResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for {@code SalesOrder} — the only document in this module with a draft/confirm lifecycle.
 * State transitions are commands, never {@code PATCH status}: {@code /confirm}, {@code /cancel},
 * {@code /close}. Every mutating route requires {@code Idempotency-Key} (rule 13). Authorization is
 * enforced entirely in {@link SalesOrderService} (rule 12) — nothing here decides who may do what.
 * Mirrors {@code purchasing.PurchaseOrderController} exactly.
 */
@RestController
@RequestMapping("/api/v1/sales-orders")
class SalesOrderController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final SalesOrderService orders;

    SalesOrderController(SalesOrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SalesOrderResponse> create(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CreateSalesOrderRequest request) {

        IdempotentResult<SalesOrderResponse> result = orders.create(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/sales-orders/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @PostMapping("/{id}/confirm")
    ResponseEntity<SalesOrderResponse> confirm(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<SalesOrderResponse> result = orders.confirm(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    /** A DRAFT line's price, set by staff before confirming (plan 16). */
    @PutMapping("/{id}/lines/{lineId}/price")
    ResponseEntity<SalesOrderResponse> priceLine(
            @PathVariable UUID id, @PathVariable UUID lineId,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody PriceSalesOrderLineRequest request) {

        IdempotentResult<SalesOrderResponse> result = orders.priceLine(
                IdempotencyKey.require(idempotencyKey), request.toCommand(id, lineId));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<SalesOrderResponse> cancel(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<SalesOrderResponse> result = orders.cancel(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/close")
    ResponseEntity<SalesOrderResponse> close(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {

        IdempotentResult<SalesOrderResponse> result = orders.close(
                IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    SalesOrderResponse get(@PathVariable UUID id) {
        return orders.getById(id);
    }

    @GetMapping
    CursorPage<SalesOrderResponse> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID orgUnitId,
            @RequestParam(required = false) SalesOrderStatus status,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return orders.listFor(organizationId, locationId, orgUnitId, customerId, status, q, cursor, limit);
    }
}
