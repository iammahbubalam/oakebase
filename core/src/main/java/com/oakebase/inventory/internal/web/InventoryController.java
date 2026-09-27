package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.view.StockBalanceListView;
import com.oakebase.inventory.api.view.StockMovementListView;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.TransferResultView;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.inventory.internal.web.request.AdjustStockRequest;
import com.oakebase.inventory.internal.web.request.TransferStockRequest;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

/** HTTP for the stock ledger. Conventions as in {@code WarehouseController}. */
@RestController
@RequestMapping("/api/v1/inventory")
class InventoryController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final InventoryService inventory;

    InventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<StockMovementView> adjust(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody AdjustStockRequest request) {

        IdempotentResult<StockMovementView> result = inventory.adjust(
                IdempotencyKey.require(idempotencyKey),
                new AdjustStockCommand(request.warehouseId(), request.productId(), request.batchId(),
                        request.quantity(), request.unitCost(), request.reasonCode(),
                        request.reasonDetail(), request.occurredAt()));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<TransferResultView> transfer(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody TransferStockRequest request) {

        IdempotentResult<TransferResultView> result = inventory.transfer(
                IdempotencyKey.require(idempotencyKey),
                new TransferStockCommand(request.productId(), request.batchId(), request.quantity(),
                        request.fromWarehouseId(), request.toWarehouseId(), request.occurredAt()));
        return ResponseEntity.status(result.status()).body(result.body());
    }

    /**
     * What is in this warehouse (core plan 19d): a cursor page of balance rows, product by product,
     * each with the product's code and name. {@code productId} narrows it to one product's rows (one
     * per batch for a tracked product); empty rows are hidden unless {@code includeEmpty=true}.
     */
    @GetMapping("/balances")
    CursorPage<StockBalanceListView> balances(@RequestParam UUID warehouseId,
                                              @RequestParam(required = false) UUID productId,
                                              @RequestParam(required = false) UUID batchId,
                                              @RequestParam(defaultValue = "false") boolean includeEmpty,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(defaultValue = "50") int limit) {
        return inventory.balancesFor(warehouseId, productId, batchId, includeEmpty, cursor, limit);
    }

    @GetMapping("/movements")
    CursorPage<StockMovementListView> movements(@RequestParam UUID warehouseId,
                                            @RequestParam(required = false) UUID productId,
                                            @RequestParam(required = false) AdjustmentReason reasonCode,
                                            @RequestParam(required = false) Instant from,
                                            @RequestParam(required = false) Instant to,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "50") int limit) {
        return inventory.movements(warehouseId, productId, reasonCode, from, to, cursor, limit);
    }
}
