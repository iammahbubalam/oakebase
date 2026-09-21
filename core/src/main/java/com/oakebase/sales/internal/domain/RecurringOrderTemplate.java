package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.sales.api.type.Frequency;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_ARCHIVED;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_DAY_OF_WEEK_INVALID_FOR_FREQUENCY;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_ACTIVE;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_PAUSED;

/**
 * A saved prefill for a recurring customer — "5kg every Monday," "half-kg every day" (plan 14's own
 * "Why"). Mutable master data, not a ledger: no invariant here touches stock or accounting, and
 * nothing ever reads this row automatically. A human reads it back and feeds its fields into a
 * {@code quick-sale} or staged order call, by hand, each time — no scheduler, no cron, no workflow
 * engine (CLAUDE.md's own "Do not" list). {@code SalesOrder.sourceTemplateId} points back at a row
 * here for traceability only.
 */
@Entity
@Table(name = "recurring_order_template", schema = "sales")
public class RecurringOrderTemplate extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity;

    @Column(name = "unit_price")
    private BigDecimal unitPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false, length = 20)
    private Frequency frequency;

    @Column(name = "day_of_week")
    private Short dayOfWeek;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RecurringOrderTemplateStatus status = RecurringOrderTemplateStatus.ACTIVE;

    @Column(name = "memo", length = 500)
    private String memo;

    protected RecurringOrderTemplate() {
    }

    private RecurringOrderTemplate(UUID organizationId, UUID branchId, UUID warehouseId,
                                   UUID customerId, UUID productId, UUID uomId, BigDecimal quantity,
                                   BigDecimal unitPrice, Frequency frequency, Short dayOfWeek,
                                   String memo) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.productId = Objects.requireNonNull(productId, "productId");
        this.uomId = Objects.requireNonNull(uomId, "uomId");
        apply(quantity, unitPrice, frequency, dayOfWeek, memo);
    }

    public static RecurringOrderTemplate create(UUID organizationId, UUID branchId, UUID warehouseId,
                                                UUID customerId, UUID productId, UUID uomId,
                                                BigDecimal quantity, BigDecimal unitPrice,
                                                Frequency frequency, Short dayOfWeek, String memo) {
        return new RecurringOrderTemplate(organizationId, branchId, warehouseId, customerId,
                productId, uomId, quantity, unitPrice, frequency, dayOfWeek, memo);
    }

    /** Every editable field, replaced together — mirrors {@code Warehouse.update}'s full-replace
     *  shape. Refused once {@link #status} is {@code ARCHIVED} (terminal). */
    public void update(BigDecimal quantity, BigDecimal unitPrice, Frequency frequency,
                       Short dayOfWeek, String memo) {
        requireNotArchived();
        apply(quantity, unitPrice, frequency, dayOfWeek, memo);
    }

    private void apply(BigDecimal quantity, BigDecimal unitPrice, Frequency frequency,
                       Short dayOfWeek, String memo) {
        Objects.requireNonNull(frequency, "frequency");
        boolean weeklyNeedsDay = frequency == Frequency.WEEKLY
                && (dayOfWeek == null || dayOfWeek < 1 || dayOfWeek > 7);
        boolean dailyForbidsDay = frequency == Frequency.DAILY && dayOfWeek != null;
        if (weeklyNeedsDay || dailyForbidsDay) {
            throw new DomainException(RECURRING_ORDER_TEMPLATE_DAY_OF_WEEK_INVALID_FOR_FREQUENCY,
                    "frequency " + frequency + " with day of week " + dayOfWeek + " is invalid");
        }
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (unitPrice != null && unitPrice.signum() < 0) {
            throw new IllegalArgumentException("unitPrice must not be negative");
        }
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.frequency = frequency;
        this.dayOfWeek = dayOfWeek;
        this.memo = memo;
    }

    public void pause() {
        requireNotArchived();
        if (status != RecurringOrderTemplateStatus.ACTIVE) {
            throw new DomainException(RECURRING_ORDER_TEMPLATE_NOT_ACTIVE,
                    "recurring order template " + getId() + " is " + status + ", not ACTIVE");
        }
        status = RecurringOrderTemplateStatus.PAUSED;
    }

    public void resume() {
        requireNotArchived();
        if (status != RecurringOrderTemplateStatus.PAUSED) {
            throw new DomainException(RECURRING_ORDER_TEMPLATE_NOT_PAUSED,
                    "recurring order template " + getId() + " is " + status + ", not PAUSED");
        }
        status = RecurringOrderTemplateStatus.ACTIVE;
    }

    /** Terminal — an archived template is never reactivated; create a new one instead. */
    public void archive() {
        requireNotArchived();
        status = RecurringOrderTemplateStatus.ARCHIVED;
    }

    private void requireNotArchived() {
        if (status == RecurringOrderTemplateStatus.ARCHIVED) {
            throw new DomainException(RECURRING_ORDER_TEMPLATE_ARCHIVED,
                    "recurring order template " + getId() + " is archived");
        }
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getUomId() {
        return uomId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public Frequency getFrequency() {
        return frequency;
    }

    public Short getDayOfWeek() {
        return dayOfWeek;
    }

    public RecurringOrderTemplateStatus getStatus() {
        return status;
    }

    public String getMemo() {
        return memo;
    }
}
