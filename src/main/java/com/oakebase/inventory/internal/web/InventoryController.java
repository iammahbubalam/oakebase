package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.view.StockBalanceView;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.inventory.internal.web.request.AdjustStockRequest;
import com.oakebase.inventory.internal.web.request.TransferStockRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** HTTP for the stock ledger. Conventions as in {@code WarehouseController}. */
@RestController
@RequestMapping("/api/v1/inventory")
class InventoryController {

    private final InventoryService inventory;

    InventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @PostMapping("/adjustments")
    ResponseEntity<StockMovementView> adjust(@Valid @RequestBody AdjustStockRequest request) {
        StockMovementView posted = inventory.adjust(new AdjustStockCommand(
                request.warehouseId(), request.productId(), request.batchId(),
                request.quantity(), request.unitCost(), request.reasonCode(),
                request.reasonDetail(), request.occurredAtOrNow()));
        return ResponseEntity.status(HttpStatus.CREATED).body(posted);
    }

    @PostMapping("/transfers")
    ResponseEntity<List<StockMovementView>> transfer(@Valid @RequestBody TransferStockRequest request) {
        List<StockMovementView> posted = inventory.transfer(new TransferStockCommand(
                request.productId(), request.batchId(), request.quantity(),
                request.fromWarehouseId(), request.toWarehouseId(), request.occurredAtOrNow()));
        return ResponseEntity.status(HttpStatus.CREATED).body(posted);
    }

    @GetMapping("/balances")
    List<StockBalanceView> balances(@RequestParam UUID warehouseId,
                                    @RequestParam UUID productId,
                                    @RequestParam(required = false) UUID batchId) {
        return inventory.balancesFor(warehouseId, productId, batchId);
    }

    @GetMapping("/movements")
    MovementPage movements(@RequestParam UUID warehouseId,
                           @RequestParam(required = false) UUID productId,
                           @RequestParam(required = false) AdjustmentReason reasonCode,
                           @RequestParam(required = false) Instant from,
                           @RequestParam(required = false) Instant to,
                           @RequestParam(required = false) UUID cursor,
                           @RequestParam(defaultValue = "50") int limit) {
        InventoryService.MovementPage page =
                inventory.movements(warehouseId, productId, reasonCode, from, to, cursor, limit);
        return new MovementPage(page.entries(), page.nextCursor());
    }

    record MovementPage(List<StockMovementView> entries, UUID nextCursor) {
    }
}
