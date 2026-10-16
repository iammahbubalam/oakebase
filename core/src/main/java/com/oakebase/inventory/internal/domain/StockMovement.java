package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.generator.EventType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION;

/**
 * One signed line in the stock ledger — the sole source of truth (spec §8.1). Immutable once
 * created; the database's {@code forbid_mutation()} trigger is the real guarantee, this class is
 * the second, cheaper one that fails before a network round trip.
 *
 * <p>Deliberately does not extend {@code AuditableEntity}: that base class carries
 * {@code updated_at} and {@code @Version}, both of which an append-only row must never have —
 * extending it would advertise an update path this row must never offer (guide §6.2's own named
 * trap). It declares its own {@code id}/{@code createdAt} instead.
 *
 * <p>No setters, anywhere. Every field is fixed at construction; there is no {@code update} method
 * to write by accident.
 */
@Entity
@Table(name = "stock_movement", schema = "inventory")
public class StockMovement {

    /** ADJUSTMENT_OUT-only reasons. Mirrors the database's stock_movement_reason_code_valid CHECK. */
    private static final Set<AdjustmentReason> OUT_REASONS = Set.of(
            AdjustmentReason.WASTAGE, AdjustmentReason.DAMAGE, AdjustmentReason.PROCESS_LOSS,
            AdjustmentReason.EXPIRY, AdjustmentReason.THEFT, AdjustmentReason.TRANSIT_LOSS,
            AdjustmentReason.RECOUNT, AdjustmentReason.OTHER);

    /** ADJUSTMENT_IN-only reasons. */
    private static final Set<AdjustmentReason> IN_REASONS = Set.of(
            AdjustmentReason.OPENING_BALANCE, AdjustmentReason.CUSTOMER_RETURN,
            AdjustmentReason.RECOUNT, AdjustmentReason.OTHER);

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    /**
     * The org unit that answered for the location when this was posted - stamped, never looked up later
     * (rule 19). Append-only rows cannot be given a dimension afterwards, which is why it is here from the start.
     */
    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    /**
     * The nil-uuid sentinel ({@link StockBalance#NIL_BATCH}) for an untracked product — never
     * {@code null}. Resolving a caller's {@code null} into that sentinel is the service's job.
     */
    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, updatable = false)
    private BigDecimal unitCost;

    /** Database-computed. Never set by this class — see the class javadoc on why. */
    @Generated(event = EventType.INSERT)
    @Column(name = "total_cost", insertable = false, updatable = false)
    private BigDecimal totalCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 20, updatable = false)
    private MovementType movementType;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", length = 30, updatable = false)
    private AdjustmentReason reasonCode;

    @Column(name = "reason_detail", length = 500, updatable = false)
    private String reasonDetail;

    @Column(name = "source_doc_type", nullable = false, length = 50, updatable = false)
    private String sourceDocType;

    @Column(name = "source_doc_id", nullable = false, updatable = false)
    private UUID sourceDocId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Who posted this movement — the authenticated principal at the time. Never changes. */
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected StockMovement() {
    }

    private StockMovement(UUID locationId, UUID orgUnitId, UUID productId, UUID batchId, BigDecimal quantity,
                          BigDecimal unitCost, MovementType movementType,
                          AdjustmentReason reasonCode, String reasonDetail,
                          String sourceDocType, UUID sourceDocId, Instant occurredAt,
                          UUID createdBy) {
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.productId = Objects.requireNonNull(productId, "productId");
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        this.quantity = requireSignMatchesType(
                Objects.requireNonNull(quantity, "quantity"), movementType);
        this.unitCost = requireNotNegative(Objects.requireNonNull(unitCost, "unitCost"));
        this.movementType = Objects.requireNonNull(movementType, "movementType");
        this.reasonCode = requireValidReason(reasonCode, movementType);
        this.reasonDetail = reasonDetail;
        this.sourceDocType = com.oakebase.shared.Text.required(sourceDocType, "sourceDocType");
        this.sourceDocId = Objects.requireNonNull(sourceDocId, "sourceDocId");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.createdBy = createdBy;
    }

    /**
     * @param orgUnitId  the location's effective org unit at posting time, or {@code null}
     * @param batchId    the resolved nil-uuid sentinel for an untracked product — never
     *                   {@code null}; resolving a caller's {@code null} into that sentinel is the
     *                   service's job, not this constructor's, so this class stays free of the
     *                   sentinel's meaning beyond "never store an actual null".
     * @param reasonCode required and direction-checked for the two ADJUSTMENT_* types; must be
     *                   {@code null} for every other type — the database mirrors both halves of
     *                   this with {@code stock_movement_reason_code_required_for_adjustment} and
     *                   {@code stock_movement_reason_code_matches_direction}.
     * @param createdBy  the authenticated principal id, or {@code null} for a movement posted by a
     *                   context with no principal (a scheduled job — none exist yet).
     */
    public static StockMovement post(UUID locationId, UUID orgUnitId, UUID productId, UUID batchId,
                                     BigDecimal quantity, BigDecimal unitCost,
                                     MovementType movementType, AdjustmentReason reasonCode,
                                     String reasonDetail, String sourceDocType, UUID sourceDocId,
                                     Instant occurredAt, UUID createdBy) {
        return new StockMovement(locationId, orgUnitId, productId, batchId, quantity, unitCost, movementType,
                reasonCode, reasonDetail, sourceDocType, sourceDocId, occurredAt, createdBy);
    }

    private static BigDecimal requireSignMatchesType(BigDecimal quantity, MovementType type) {
        if (quantity.signum() == 0) {
            throw new IllegalArgumentException("quantity must not be zero");
        }
        boolean positive = quantity.signum() > 0;
        if (Objects.requireNonNull(type, "movementType").isReceiving() != positive) {
            throw new IllegalArgumentException(
                    "quantity sign does not match movement type " + type + ": " + quantity);
        }
        return quantity;
    }

    private static BigDecimal requireNotNegative(BigDecimal unitCost) {
        if (unitCost.signum() < 0) {
            throw new IllegalArgumentException("unitCost must not be negative: " + unitCost);
        }
        return unitCost;
    }

    private static AdjustmentReason requireValidReason(AdjustmentReason reasonCode, MovementType type) {
        boolean adjustment = type == MovementType.ADJUSTMENT_IN || type == MovementType.ADJUSTMENT_OUT;
        if (!adjustment) {
            // Not a CHECK the database enforces (reason_code is simply unconstrained for these
            // types), but a non-adjustment movement citing a reason would be silently misleading —
            // the source document is already the reason.
            return null;
        }
        if (reasonCode == null) {
            throw new DomainException(ADJUSTMENT_REASON_INVALID_FOR_DIRECTION,
                    "a reason code is required for " + type);
        }
        Set<AdjustmentReason> allowed = type == MovementType.ADJUSTMENT_OUT ? OUT_REASONS : IN_REASONS;
        if (!allowed.contains(reasonCode)) {
            throw new DomainException(ADJUSTMENT_REASON_INVALID_FOR_DIRECTION,
                    reasonCode + " is not a valid reason for " + type);
        }
        return reasonCode;
    }

    public UUID getId() {
        return id;
    }

    /** {@code null} when the location had no org unit at the time. */
    public UUID getOrgUnitId() {
        return orgUnitId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public MovementType getMovementType() {
        return movementType;
    }

    public AdjustmentReason getReasonCode() {
        return reasonCode;
    }

    public String getReasonDetail() {
        return reasonDetail;
    }

    public String getSourceDocType() {
        return sourceDocType;
    }

    public UUID getSourceDocId() {
        return sourceDocId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
