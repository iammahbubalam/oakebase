package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.view.BatchView;
import com.oakebase.inventory.internal.service.BatchService;
import com.oakebase.inventory.internal.service.command.CreateBatchCommand;
import com.oakebase.inventory.internal.web.request.CreateBatchRequest;
import com.oakebase.platform.api.web.CursorPage;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/** HTTP for batches. Conventions as in {@code WarehouseController}. */
@RestController
@RequestMapping("/api/v1/inventory/batches")
class BatchController {

    private final BatchService batches;

    BatchController(BatchService batches) {
        this.batches = batches;
    }

    @GetMapping
    CursorPage<BatchView> list(@RequestParam UUID productId,
                               @RequestParam(defaultValue = "false") boolean includeInactive,
                               @RequestParam(required = false) String cursor,
                               @RequestParam(defaultValue = "50") int limit) {
        return batches.listFor(productId, includeInactive, cursor, limit);
    }

    @GetMapping("/{id}")
    BatchView get(@PathVariable UUID id) {
        return batches.getById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<BatchView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateBatchRequest request) {
        BatchView created = batches.create(idempotencyKey, new CreateBatchCommand(
                request.productId(), request.batchNo(), request.manufacturedOn(),
                request.expiresOn())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/inventory/batches/{id}")
                        .buildAndExpand(created.id()).toUri())
                .body(created);
    }

    @PostMapping("/{id}/block")
    BatchView block(@PathVariable UUID id) {
        return batches.block(id);
    }

    @PostMapping("/{id}/activate")
    BatchView activate(@PathVariable UUID id) {
        return batches.activate(id);
    }
}
