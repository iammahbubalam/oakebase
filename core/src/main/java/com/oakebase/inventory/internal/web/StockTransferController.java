package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.type.StockTransferStatus;
import com.oakebase.inventory.api.view.StockTransferView;
import com.oakebase.inventory.internal.service.StockTransferService;
import com.oakebase.inventory.internal.service.command.DispatchTransferCommand;
import com.oakebase.inventory.internal.service.command.OpenTransferCommand;
import com.oakebase.inventory.internal.service.command.ReceiveTransferCommand;
import com.oakebase.inventory.internal.web.request.DispatchTransferRequest;
import com.oakebase.inventory.internal.web.request.OpenTransferRequest;
import com.oakebase.inventory.internal.web.request.ReceiveTransferRequest;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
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

import java.util.List;
import java.util.UUID;

/**
 * HTTP for stock transfers between any two locations — a location (core plan 23c).
 * A location asks a location for stock ({@code mode: REQUEST}), the location dispatches what it has,
 * the location confirms what arrived. The instant {@code POST /inventory/transfers} lives with the rest
 * of the ledger endpoints.
 */
@RestController
@RequestMapping("/api/v1/stock-transfers")
class StockTransferController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final StockTransferService transfers;

    StockTransferController(StockTransferService transfers) {
        this.transfers = transfers;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<StockTransferView> open(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody OpenTransferRequest request) {
        OpenTransferCommand command = new OpenTransferCommand(request.fromLocationId(), request.toLocationId(),
                request.occurredAt(), request.memo(),
                request.lines().stream()
                        .map(line -> new OpenTransferCommand.Line(line.productId(), line.batchId(), line.quantity()))
                        .toList());
        String key = IdempotencyKey.require(idempotencyKey);
        IdempotentResult<StockTransferView> result = request.mode() == OpenTransferRequest.Mode.REQUEST
                ? transfers.request(key, command) : transfers.send(key, command);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/dispatch")
    ResponseEntity<StockTransferView> dispatch(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody DispatchTransferRequest request) {
        List<DispatchTransferCommand.Line> lines = request.lines().stream()
                .map(line -> new DispatchTransferCommand.Line(line.lineNo(), line.batchId(), line.quantity())).toList();
        IdempotentResult<StockTransferView> result = transfers.dispatch(IdempotencyKey.require(idempotencyKey), id,
                new DispatchTransferCommand(request.occurredAt(), lines));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/receive")
    ResponseEntity<StockTransferView> receive(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) ReceiveTransferRequest request) {
        ReceiveTransferRequest body = request == null ? new ReceiveTransferRequest(null, null) : request;
        List<ReceiveTransferCommand.Line> lines = body.lines() == null ? null : body.lines().stream()
                .map(line -> new ReceiveTransferCommand.Line(line.lineNo(), line.quantity())).toList();
        IdempotentResult<StockTransferView> result = transfers.receive(IdempotencyKey.require(idempotencyKey), id,
                new ReceiveTransferCommand(body.occurredAt(), lines));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/reject")
    ResponseEntity<StockTransferView> reject(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        IdempotentResult<StockTransferView> result = transfers.reject(IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<StockTransferView> cancel(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        IdempotentResult<StockTransferView> result = transfers.cancel(IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    StockTransferView get(@PathVariable UUID id) {
        return transfers.getById(id);
    }

    /** Newest first; a person sees the transfers that touch a place they hold a stock permission at. */
    @GetMapping
    CursorPage<StockTransferView> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID fromLocationId,
            @RequestParam(required = false) UUID toLocationId,
            @RequestParam(required = false) StockTransferStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return transfers.list(organizationId, fromLocationId, toLocationId, status, q, cursor, limit);
    }
}
