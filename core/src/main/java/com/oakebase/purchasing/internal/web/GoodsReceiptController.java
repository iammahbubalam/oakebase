package com.oakebase.purchasing.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.GoodsReceiptService;
import com.oakebase.purchasing.internal.web.request.ReceiveGoodsRequest;
import com.oakebase.purchasing.internal.web.request.ReverseGoodsReceiptRequest;
import com.oakebase.purchasing.internal.web.response.GoodsReceiptResponse;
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
 * HTTP for {@code GoodsReceipt} — a physical receiving event against an approved
 * {@link com.oakebase.purchasing.internal.domain.PurchaseOrder}. Append-only: there
 * is no update and no delete; a mis-keyed receipt is corrected with {@code /reverse}, which posts a
 * new, opposing receipt and never touches the original (rule 3). Both mutating routes require
 * {@code Idempotency-Key}. {@code PURCHASING.RECEIVE} is checked at the receiving warehouse inside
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

    @GetMapping("/{id}")
    GoodsReceiptResponse get(@PathVariable UUID id) {
        return receipts.getById(id);
    }
}
