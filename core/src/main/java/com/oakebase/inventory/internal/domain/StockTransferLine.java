package com.oakebase.inventory.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * One product (and batch) on a stock transfer. Owned by {@link StockTransfer} — only the aggregate
 * creates a line and changes its quantities, so the rules that tie them together (dispatched never
 * above requested, received never above dispatched) cannot be bypassed.
 */
@Entity
@Table(name = "stock_transfer_line", schema = "inventory")
public class StockTransferLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "stock_transfer_id", nullable = false, updatable = false)
    private StockTransfer transfer;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "requested_quantity", nullable = false, updatable = false)
    private BigDecimal requestedQuantity;

    @Column(name = "dispatched_quantity")
    private BigDecimal dispatchedQuantity;

    @Column(name = "received_quantity")
    private BigDecimal receivedQuantity;

    @Column(name = "unit_cost")
    private BigDecimal unitCost;

    protected StockTransferLine() {
    }

    StockTransferLine(StockTransfer transfer, int lineNo, UUID productId, UUID batchId,
                      BigDecimal requestedQuantity) {
        this.transfer = Objects.requireNonNull(transfer, "transfer");
        this.lineNo = (short) lineNo;
        this.productId = Objects.requireNonNull(productId, "productId");
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        if (requestedQuantity == null || requestedQuantity.signum() <= 0) {
            throw new IllegalArgumentException("a transfer line's quantity must be positive");
        }
        this.requestedQuantity = requestedQuantity;
    }

    void dispatch(UUID resolvedBatchId, BigDecimal quantity) {
        this.batchId = resolvedBatchId;
        this.dispatchedQuantity = quantity;
    }

    void receive(BigDecimal quantity) {
        this.receivedQuantity = quantity;
    }

    /** Frozen once, right after the sender's balance priced the stock leaving it. */
    public void freezeCost(BigDecimal cost) {
        this.unitCost = cost;
    }

    public UUID getId() {
        return id;
    }

    public short getLineNo() {
        return lineNo;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public @Nullable BigDecimal getDispatchedQuantity() {
        return dispatchedQuantity;
    }

    public @Nullable BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public @Nullable BigDecimal getUnitCost() {
        return unitCost;
    }

    /** What went missing between dispatch and receiving; zero until both have happened. */
    public BigDecimal getShortageQuantity() {
        if (dispatchedQuantity == null || receivedQuantity == null) {
            return BigDecimal.ZERO;
        }
        return dispatchedQuantity.subtract(receivedQuantity);
    }

    /** Whether any stock actually left the sender on this line. */
    public boolean wasDispatched() {
        return dispatchedQuantity != null && dispatchedQuantity.signum() > 0;
    }
}
