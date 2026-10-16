package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.StockCountStatus;
import com.oakebase.platform.api.error.DomainException;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.COUNT_EMPTY;
import static com.oakebase.inventory.internal.error.InventoryError.COUNT_LINE_INVALID;
import static com.oakebase.inventory.internal.error.InventoryError.COUNT_NOT_DRAFT;

/**
 * A physical count of one location (core plan 28): what a person found on the shelf, to be turned into stock
 * adjustments and one journal entry. The aggregate owns the rules that make that safe - only a draft changes, a line is
 * counted or it is not (and an uncounted line is never a loss), nothing is posted twice - and nothing else: the book
 * quantity is replayed from the stock ledger by the service, because it is not this aggregate's to know.
 *
 * <p>{@code DRAFT -> POSTED} or {@code DRAFT -> CANCELLED}. A posted count is immutable: a mistake is corrected by
 * another count or an adjustment, never by editing history.
 */
@Entity
@Table(name = "stock_count", schema = "inventory")
public class StockCount extends AuditableEntity {

    /** The reasons a count line may give for a shortage ({@code RECOUNT} when none is given). */
    static final Set<AdjustmentReason> LINE_REASONS = Set.of(AdjustmentReason.RECOUNT, AdjustmentReason.OTHER,
            AdjustmentReason.WASTAGE, AdjustmentReason.DAMAGE, AdjustmentReason.PROCESS_LOSS, AdjustmentReason.EXPIRY,
            AdjustmentReason.THEFT);

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "count_no", nullable = false, length = 30, updatable = false)
    private String countNo;

    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    /** The org unit that answered for the location when the count was opened - stamped, never looked up (rule 19). */
    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private StockCountStatus status = StockCountStatus.DRAFT;

    /** When the shelf was looked at, in the business (rule 9). */
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500)
    private String memo;

    /** Touched whenever the sheet is replaced, so the version moves with the lines (see V18). */
    @Column(name = "sheet_edited_at")
    private Instant sheetEditedAt;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "posted_by")
    private UUID postedBy;

    @OneToMany(mappedBy = "stockCount", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<StockCountLine> lines = new ArrayList<>();

    protected StockCount() {
    }

    /** What a person enters for one item: counted may be null (not counted yet); the rest are optional. */
    public record LineSpec(UUID productId, UUID batchId, @Nullable BigDecimal countedQuantity,
                           @Nullable BigDecimal unitCost, @Nullable AdjustmentReason reason) {
    }

    /** What was booked for one line, frozen when the count is posted. */
    public record Booked(BigDecimal expectedQuantity, BigDecimal variance, BigDecimal unitCost) {
    }

    public static StockCount open(UUID organizationId, String countNo, UUID locationId, @Nullable UUID orgUnitId,
                                  Instant occurredAt, @Nullable String memo, List<LineSpec> specs) {
        StockCount count = new StockCount();
        count.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        count.countNo = Objects.requireNonNull(countNo, "countNo");
        count.locationId = Objects.requireNonNull(locationId, "locationId");
        count.orgUnitId = orgUnitId;
        count.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        count.memo = memo;
        count.setLines(specs);
        return count;
    }

    /** Most lines one count may carry; a bigger shelf is counted in zones (sub-locations). */
    public static final int MAX_LINES = 2000;

    /**
     * Replaces the whole sheet. Only a draft; one line per product and batch; nothing negative; a reason a count can give.
     *
     * @param countedAt when the shelf was actually looked at, or {@code null} to keep the date it has. A count opened
     *                  before it was done must be able to say when it was: the variance is measured against the books
     *                  as of this moment, so a date earlier than the real count would book sales as losses.
     */
    public void replaceLines(List<LineSpec> specs, @Nullable Instant countedAt) {
        requireDraft();
        setLines(specs);
        if (countedAt != null) {
            this.occurredAt = countedAt;
        }
        sheetEditedAt = Instant.now();
    }

    private void setLines(List<LineSpec> specs) {
        Objects.requireNonNull(specs, "specs");
        if (specs.size() > MAX_LINES) {
            throw new DomainException(COUNT_LINE_INVALID,
                    "a count holds at most " + MAX_LINES + " lines; count a big shelf in zones");
        }
        Set<String> seen = new HashSet<>();
        List<StockCountLine> next = new ArrayList<>();
        int lineNo = 1;
        for (LineSpec spec : specs) {
            if (!seen.add(spec.productId() + "/" + spec.batchId())) {
                throw new DomainException(COUNT_LINE_INVALID,
                        "product " + spec.productId() + " appears twice for the same batch; one line per product and batch");
            }
            if (spec.countedQuantity() != null && spec.countedQuantity().signum() < 0
                    || spec.unitCost() != null && spec.unitCost().signum() < 0) {
                throw new DomainException(COUNT_LINE_INVALID, "a counted quantity or a unit cost cannot be negative");
            }
            if (spec.reason() != null && !LINE_REASONS.contains(spec.reason())) {
                throw new DomainException(COUNT_LINE_INVALID, spec.reason() + " is not a reason a count can give");
            }
            next.add(new StockCountLine(this, lineNo++, spec.productId(), spec.batchId(), spec.countedQuantity(),
                    spec.unitCost(), spec.reason()));
        }
        lines.clear();
        lines.addAll(next);
    }

    /** The lines somebody counted - the ones that will be posted. Uncounted lines are skipped, never written off. */
    public List<StockCountLine> countedLines() {
        return lines.stream().filter(StockCountLine::isCounted).toList();
    }

    /**
     * Posts: freezes what was booked on each counted line and closes the count. The movements themselves are written
     * by the service in the ledger's lock order; this records the outcome.
     *
     * @param booked per counted line (by its id), what was booked
     */
    public void post(Instant at, UUID actor, Map<UUID, Booked> booked) {
        requireDraft();
        requireCounted();
        for (StockCountLine line : countedLines()) {
            line.freeze(Objects.requireNonNull(booked.get(line.getId()), "booked " + line.getId()));
        }
        status = StockCountStatus.POSTED;
        postedAt = Objects.requireNonNull(at, "at");
        postedBy = Objects.requireNonNull(actor, "actor");
    }

    /** At least one line has a counted quantity - a count of nothing cannot be posted. */
    public void requireCounted() {
        if (countedLines().isEmpty()) {
            throw new DomainException(COUNT_EMPTY, "stock count " + countNo + " has no counted line");
        }
    }

    public void cancel() {
        requireDraft();
        status = StockCountStatus.CANCELLED;
    }

    /** The aggregate is a draft, or the caller is told it is not (never silently re-applied). */
    public void requireDraft() {
        if (status != StockCountStatus.DRAFT) {
            throw new DomainException(COUNT_NOT_DRAFT, "stock count " + countNo + " is " + status + " and cannot be changed");
        }
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getCountNo() {
        return countNo;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public @Nullable UUID getOrgUnitId() {
        return orgUnitId;
    }

    public StockCountStatus getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public @Nullable String getMemo() {
        return memo;
    }

    public @Nullable Instant getPostedAt() {
        return postedAt;
    }

    public @Nullable UUID getPostedBy() {
        return postedBy;
    }

    public List<StockCountLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
