package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.type.StockCountStatus;
import com.oakebase.inventory.api.view.StockCountView;
import com.oakebase.inventory.internal.service.StockCountService;
import com.oakebase.inventory.internal.service.command.OpenStockCountCommand;
import com.oakebase.inventory.internal.web.request.OpenStockCountRequest;
import com.oakebase.inventory.internal.web.request.ReplaceStockCountLinesRequest;
import com.oakebase.inventory.internal.web.request.StockCountLineRequest;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.platform.api.web.IdempotencyKey;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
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

import java.util.List;
import java.util.UUID;

/**
 * HTTP for the stock count (core plan 28). Document writes require an {@code Idempotency-Key}; replacing the sheet is a
 * full-replacement PUT guarded by {@code If-Match}. A state change is a command (post, cancel), never a status patch.
 */
@RestController
@RequestMapping("/api/v1/stock-counts")
class StockCountController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final StockCountService counts;

    StockCountController(StockCountService counts) {
        this.counts = counts;
    }

    @PostMapping
    ResponseEntity<StockCountView> open(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody OpenStockCountRequest request) {
        IdempotentResult<StockCountView> result = counts.open(IdempotencyKey.require(idempotencyKey),
                new OpenStockCountCommand(request.locationId(), request.countedAt(), request.memo(),
                        request.prefill() == null ? OpenStockCountCommand.Prefill.NONE : request.prefill(),
                        lines(request.lines())));
        return ResponseEntity.status(result.status()).eTag(ETag.of(result.body().version())).body(result.body());
    }

    @PutMapping("/{id}/lines")
    ResponseEntity<StockCountView> replaceLines(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ReplaceStockCountLinesRequest request) {
        StockCountView view = counts.replaceLines(id, ETag.require(ifMatch), lines(request.lines()), request.countedAt());
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }

    @PostMapping("/{id}/post")
    ResponseEntity<StockCountView> post(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        IdempotentResult<StockCountView> result = counts.post(IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<StockCountView> cancel(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        IdempotentResult<StockCountView> result = counts.cancel(IdempotencyKey.require(idempotencyKey), id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    ResponseEntity<StockCountView> get(@PathVariable UUID id) {
        StockCountView view = counts.getById(id);
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }

    /** Newest first; a person sees the counts at the places their stock permissions reach. */
    @GetMapping
    CursorPage<StockCountView> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) StockCountStatus status,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return counts.list(organizationId, locationId, status, cursor, limit);
    }

    private static List<OpenStockCountCommand.Line> lines(List<StockCountLineRequest> requested) {
        return requested == null ? List.of() : requested.stream()
                .map(line -> new OpenStockCountCommand.Line(line.productId(), line.batchId(), line.countedQuantity(),
                        line.unitCost(), line.reason())).toList();
    }
}
