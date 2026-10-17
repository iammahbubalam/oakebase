package com.oakebase.purchasing.internal.web;

import com.oakebase.purchasing.api.type.InvoiceStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.GoodsReceiptService;
import com.oakebase.purchasing.internal.web.request.ReceiveGoodsRequest;
import com.oakebase.purchasing.internal.web.request.ReverseGoodsReceiptRequest;
import com.oakebase.purchasing.internal.web.response.GoodsReceiptResponse;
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
 * HTTP for {@code GoodsReceipt} — a physical receiving event against an approved
 * {@link com.oakebase.purchasing.internal.domain.PurchaseOrder}. Append-only: there
 * is no update and no delete; a mis-keyed receipt is corrected with {@code /reverse}, which posts a
 * new, opposing receipt and never touches the original (rule 3). Both mutating routes require
 * {@code Idempotency-Key}. {@code PURCHASING.RECEIVE} is checked at the receiving location inside
 * {@link GoodsReceiptService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/goods-receipts")
class GoodsReceiptController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final GoodsReceiptService receipts;

    GoodsReceiptController(GoodsReceiptService receipts) {
        this.receipts = receipts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<GoodsReceiptResponse> receive(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ReceiveGoodsRequest request) {

        IdempotentResult<GoodsReceiptResponse> result = receipts.receive(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/goods-receipts/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Creates a new, opposing receipt — the response body's {@code id} is the reversal's own, not
     *  the original's, so {@code Location} points at the new row exactly as {@code /receive} does. */
    @PostMapping("/{id}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<GoodsReceiptResponse> reverse(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ReverseGoodsReceiptRequest request) {

        IdempotentResult<GoodsReceiptResponse> result = receipts.reverse(
                IdempotencyKey.require(idempotencyKey), id, request.occurredAt());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/goods-receipts/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Goods receipts, reversals included. Newest first; every filter optional, {@code from}/{@code to} inclusive (core plan 18e). */
    @GetMapping
    CursorPage<GoodsReceiptResponse> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID orgUnitId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) UUID purchaseOrderId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Set<InvoiceStatus> invoiceStatus,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return receipts.list(organizationId, locationId, orgUnitId, supplierId, purchaseOrderId, from, to, invoiceStatus, q, cursor, limit);
    }

    @GetMapping("/{id}")
    GoodsReceiptResponse get(@PathVariable UUID id) {
        return receipts.getById(id);
    }
}
