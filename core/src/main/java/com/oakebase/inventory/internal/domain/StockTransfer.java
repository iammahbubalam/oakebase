package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.StockTransferStatus;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.jpa.AuditableEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.oakebase.inventory.internal.error.InventoryError.SAME_LOCATION_TRANSFER;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_DATE_ORDER;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_LINE_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_NOT_DISPATCHED;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_NOT_REQUESTED;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_OVER_DISPATCH;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_OVER_RECEIPT;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_RECEIPT_MISMATCH;

/**
 * Stock moving from one location to another — a location to a location
 * (core plan 23c). One aggregate for every way of doing it: a location <em>requests</em> and the
 * sender <em>dispatches</em> and the receiver <em>receives</em> (the staged flow); a sender creates and
 * dispatches in one call (send); or both happen at once (the instant transfer). Only the timing differs,
 * never the rows.
 *
 * <p>The aggregate owns the rules about the document — what state allows what, dispatched never above
 * requested, received never above dispatched, every dispatched line accounted for at receiving. It does
 * not touch stock: the service posts the ledger movements, because that needs the ledger, the balances
 * and the in-transit location, none of which an aggregate may reach.
 */
@Entity
@Table(name = "stock_transfer", schema = "inventory")
public class StockTransfer extends AuditableEntity {

    /** Which end started it: the receiver asking, or the sender pushing. Display and audit only. */
    public enum Side { FROM, TO }

    /** The nil UUID the ledger uses for "no batch" — see {@code StockBalance.NIL_BATCH}. */
    private static final UUID NO_BATCH = StockBalance.NIL_BATCH;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "transfer_no", nullable = false, length = 30, updatable = false)
    private String transferNo;

    @Column(name = "from_location_id", nullable = false, updatable = false)
    private UUID fromLocationId;

    @Column(name = "to_location_id", nullable = false, updatable = false)
    private UUID toLocationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private StockTransferStatus status = StockTransferStatus.REQUESTED;

    @Enumerated(EnumType.STRING)
    @Column(name = "initiated_by", nullable = false, length = 4, updatable = false)
    private Side initiatedBy;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "dispatched_by")
    private UUID dispatchedBy;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "received_by")
    private UUID receivedBy;

    @Column(name = "memo", length = 500)
    private String memo;

    @OneToMany(mappedBy = "transfer", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<StockTransferLine> lines = new ArrayList<>();

    protected StockTransfer() {
    }

    /** What a requester or sender asks to move: a product, optionally a batch, and how much. */
    public record LineSpec(UUID productId, @Nullable UUID batchId, BigDecimal quantity) {
    }

    /** What the sender actually puts on a requested line, and from which batch. */
    public record DispatchEntry(int lineNo, @Nullable UUID batchId, BigDecimal quantity) {
    }

    /** What the receiver counted on a dispatched line. */
    public record ReceiveEntry(int lineNo, BigDecimal quantity) {
    }

    public static StockTransfer open(UUID organizationId, String transferNo, UUID fromLocationId,
                                     UUID toLocationId, Side initiatedBy, Instant occurredAt,
                                     @Nullable String memo, List<LineSpec> specs) {
        Objects.requireNonNull(specs, "specs");
        if (specs.isEmpty()) {
            throw new IllegalArgumentException("a transfer needs at least one line");
        }
        if (fromLocationId.equals(toLocationId)) {
            throw new DomainException(SAME_LOCATION_TRANSFER,
                    "source and destination must differ; both were " + fromLocationId);
        }
        StockTransfer transfer = new StockTransfer();
        transfer.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        transfer.transferNo = Objects.requireNonNull(transferNo, "transferNo");
        transfer.fromLocationId = fromLocationId;
        transfer.toLocationId = toLocationId;
        transfer.initiatedBy = Objects.requireNonNull(initiatedBy, "initiatedBy");
        transfer.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        transfer.memo = memo;
        int lineNo = 1;
        for (LineSpec spec : specs) {
            transfer.lines.add(new StockTransferLine(transfer, lineNo++, spec.productId(),
                    spec.batchId() == null ? NO_BATCH : spec.batchId(), spec.quantity()));
        }
        return transfer;
    }

    /**
     * The sender puts stock on the road. Each entry names a requested line, the batch it is drawn
     * from (needed for a batch-tracked product when the request named none) and how much; a line with
     * no entry sends nothing. Several entries on one line send it from several batches — the extra
     * ones become new lines — but together never more than was asked for.
     *
     * @param batchResolver turns (product, batch the caller named, or null) into the batch the ledger
     *                      uses, refusing a batch-tracked product with none; supplied by the service
     *                      because only inventory knows which products are tracked
     * @param actor         the person putting the stock on the road, kept on the document
     * @return the lines that actually carry stock, for the service to post
     */
    public List<StockTransferLine> dispatch(List<DispatchEntry> entries, Instant at,
                                            BiFunction<UUID, UUID, UUID> batchResolver, UUID actor) {
        requireStatus(StockTransferStatus.REQUESTED, TRANSFER_NOT_REQUESTED);
        Objects.requireNonNull(at, "at");
        if (at.isBefore(occurredAt)) {
            throw new DomainException(TRANSFER_DATE_ORDER, "transfer " + transferNo + " cannot be dispatched at "
                    + at + ", before it was requested at " + occurredAt);
        }
        if (entries == null || entries.isEmpty()) {
            throw new IllegalArgumentException("a dispatch needs at least one line");
        }
        Map<Integer, StockTransferLine> byNo = new HashMap<>();
        lines.forEach(line -> byNo.put((int) line.getLineNo(), line));

        Map<Integer, List<DispatchEntry>> grouped = new HashMap<>();
        for (DispatchEntry entry : entries) {
            if (!byNo.containsKey(entry.lineNo())) {
                throw new DomainException(TRANSFER_LINE_NOT_FOUND,
                        "transfer " + transferNo + " has no line " + entry.lineNo());
            }
            if (entry.quantity() == null || entry.quantity().signum() <= 0) {
                throw new IllegalArgumentException("a dispatched quantity must be positive");
            }
            grouped.computeIfAbsent(entry.lineNo(), _ -> new ArrayList<>()).add(entry);
        }

        List<StockTransferLine> carrying = new ArrayList<>();
        int nextLineNo = lines.size() + 1;
        for (StockTransferLine line : new ArrayList<>(lines)) {
            List<DispatchEntry> mine = grouped.getOrDefault((int) line.getLineNo(), List.of());
            BigDecimal total = mine.stream().map(DispatchEntry::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (total.compareTo(line.getRequestedQuantity()) > 0) {
                throw new DomainException(TRANSFER_OVER_DISPATCH,
                        "line " + line.getLineNo() + " asked for " + line.getRequestedQuantity().stripTrailingZeros()
                                .toPlainString() + " but " + total.stripTrailingZeros().toPlainString() + " was dispatched");
            }
            if (mine.isEmpty()) {
                line.dispatch(line.getBatchId(), BigDecimal.ZERO);
                continue;
            }
            for (int i = 0; i < mine.size(); i++) {
                DispatchEntry entry = mine.get(i);
                UUID named = entry.batchId() != null ? entry.batchId()
                        : NO_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
                UUID batch = batchResolver.apply(line.getProductId(), named);
                StockTransferLine target = i == 0 ? line
                        : new StockTransferLine(this, nextLineNo++, line.getProductId(), batch, entry.quantity());
                if (i > 0) {
                    lines.add(target);
                }
                target.dispatch(batch, entry.quantity());
                carrying.add(target);
            }
        }
        this.status = StockTransferStatus.DISPATCHED;
        this.dispatchedAt = at;
        this.dispatchedBy = Objects.requireNonNull(actor, "actor");
        return carrying;
    }

    /**
     * The receiver confirms what arrived. With no entries everything dispatched is received in full;
     * with entries, every dispatched line must appear exactly once and none above what was sent — the
     * difference is the shortage the service writes off from transit.
     *
     * @param actor the person counting it in, kept on the document
     * @return the lines that carried stock, for the service to post
     */
    public List<StockTransferLine> receive(@Nullable List<ReceiveEntry> entries, Instant at, UUID actor) {
        requireStatus(StockTransferStatus.DISPATCHED, TRANSFER_NOT_DISPATCHED);
        Objects.requireNonNull(at, "at");
        if (at.isBefore(dispatchedAt)) {
            throw new DomainException(TRANSFER_DATE_ORDER, "transfer " + transferNo + " cannot be received at "
                    + at + ", before it was dispatched at " + dispatchedAt);
        }
        List<StockTransferLine> carrying = lines.stream().filter(StockTransferLine::wasDispatched).toList();

        Map<Integer, BigDecimal> counted = new HashMap<>();
        if (entries == null || entries.isEmpty()) {
            carrying.forEach(line -> counted.put((int) line.getLineNo(), line.getDispatchedQuantity()));
        } else {
            Set<Integer> expected = new HashSet<>();
            carrying.forEach(line -> expected.add((int) line.getLineNo()));
            for (ReceiveEntry entry : entries) {
                if (counted.put(entry.lineNo(), entry.quantity()) != null || !expected.contains(entry.lineNo())) {
                    throw new DomainException(TRANSFER_RECEIPT_MISMATCH,
                            "line " + entry.lineNo() + " is listed twice or was not dispatched");
                }
                if (entry.quantity() == null || entry.quantity().signum() < 0) {
                    throw new IllegalArgumentException("a received quantity cannot be negative");
                }
            }
            if (!counted.keySet().equals(expected)) {
                throw new DomainException(TRANSFER_RECEIPT_MISMATCH,
                        "the receipt lists lines " + counted.keySet() + " but lines " + expected + " were dispatched");
            }
        }
        for (StockTransferLine line : carrying) {
            BigDecimal quantity = counted.get((int) line.getLineNo());
            if (quantity.compareTo(line.getDispatchedQuantity()) > 0) {
                throw new DomainException(TRANSFER_OVER_RECEIPT,
                        "line " + line.getLineNo() + " was dispatched as "
                                + line.getDispatchedQuantity().stripTrailingZeros().toPlainString()
                                + " but " + quantity.stripTrailingZeros().toPlainString() + " was received");
            }
            line.receive(quantity);
        }
        this.status = StockTransferStatus.RECEIVED;
        this.receivedAt = at;
        this.receivedBy = Objects.requireNonNull(actor, "actor");
        return carrying;
    }

    /** The sender refuses a request. Only while it is still only a request. */
    public void reject() {
        requireStatus(StockTransferStatus.REQUESTED, TRANSFER_NOT_REQUESTED);
        this.status = StockTransferStatus.REJECTED;
    }

    /** The requester withdraws a request. Only while it is still only a request. */
    public void cancel() {
        requireStatus(StockTransferStatus.REQUESTED, TRANSFER_NOT_REQUESTED);
        this.status = StockTransferStatus.CANCELLED;
    }

    private void requireStatus(StockTransferStatus required, ErrorCode code) {
        if (status != required) {
            throw new DomainException(code, "transfer " + transferNo + " is " + status + ", not " + required);
        }
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getTransferNo() {
        return transferNo;
    }

    public UUID getFromLocationId() {
        return fromLocationId;
    }

    public UUID getToLocationId() {
        return toLocationId;
    }

    public StockTransferStatus getStatus() {
        return status;
    }

    public Side getInitiatedBy() {
        return initiatedBy;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public @Nullable Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public @Nullable UUID getDispatchedBy() {
        return dispatchedBy;
    }

    public @Nullable Instant getReceivedAt() {
        return receivedAt;
    }

    public @Nullable UUID getReceivedBy() {
        return receivedBy;
    }

    public @Nullable String getMemo() {
        return memo;
    }

    public List<StockTransferLine> getLines() {
        return List.copyOf(lines);
    }
}
