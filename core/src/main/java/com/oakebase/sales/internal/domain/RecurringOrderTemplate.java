package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_ARCHIVED;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_ACTIVE;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_PAUSED;
import static com.oakebase.sales.internal.error.SalesError.TEMPLATE_SCHEDULE_INVALID;

/**
 * One customer's delivery schedule (plan 16): what they usually take and when, as
 * {@link DeliverySlot slots} — "Monday 5 L, Thursday 3 L" is one template. One live
 * template per customer (the human, 2026-09-24; a partial unique index backs it).
 *
 * <p>Mutable master data, not a ledger, and never a scheduler: nothing creates an order from this
 * by itself. {@link #slotsDueOn} answers "what is due on this date", staff choose which of those to
 * prepare as unpriced DRAFT orders, and confirming each is still their call (CLAUDE.md's "Do not":
 * no workflow engine). {@code SalesOrder.sourceTemplateId} points back here.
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

    @Column(name = "every_n_weeks", nullable = false)
    private short everyNWeeks = 1;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on")
    private LocalDate endsOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RecurringOrderTemplateStatus status = RecurringOrderTemplateStatus.ACTIVE;

    @Column(name = "memo", length = 500)
    private String memo;

    /** Owned values, not child entities: changing them is changing this template, so the version
     *  moves with them ({@link DeliverySlot}'s javadoc). */
    @ElementCollection
    @CollectionTable(name = "recurring_order_template_slot", schema = "sales",
            joinColumns = @JoinColumn(name = "template_id"))
    @OrderColumn(name = "position")
    private List<DeliverySlot> slots = new ArrayList<>();

    protected RecurringOrderTemplate() {
    }

    private RecurringOrderTemplate(UUID organizationId, UUID branchId, UUID warehouseId,
                                   UUID customerId) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
    }

    public static RecurringOrderTemplate create(UUID organizationId, UUID branchId, UUID warehouseId,
                                                UUID customerId, int everyNWeeks, LocalDate startsOn,
                                                LocalDate endsOn, String memo,
                                                List<DeliverySlot> slots) {
        RecurringOrderTemplate template = new RecurringOrderTemplate(organizationId, branchId,
                warehouseId, customerId);
        template.apply(everyNWeeks, startsOn, endsOn, memo, slots);
        return template;
    }

    /** Every editable field, replaced together — the slots too, wholesale (a slot is never edited in
     *  place). Refused once {@link #status} is {@code ARCHIVED} (terminal). */
    public void update(int everyNWeeks, LocalDate startsOn, LocalDate endsOn, String memo,
                       List<DeliverySlot> slots) {
        requireNotArchived();
        apply(everyNWeeks, startsOn, endsOn, memo, slots);
    }

    private void apply(int everyNWeeks, LocalDate startsOn, LocalDate endsOn, String memo,
                       List<DeliverySlot> newSlots) {
        Objects.requireNonNull(startsOn, "startsOn");
        if (newSlots == null || newSlots.isEmpty() || everyNWeeks < 1 || everyNWeeks > 52
                || (endsOn != null && endsOn.isBefore(startsOn))) {
            throw new DomainException(TEMPLATE_SCHEDULE_INVALID,
                    "a delivery template needs at least one slot, every-N-weeks 1-52 (was " + everyNWeeks
                            + ") and an end date not before its start (" + startsOn + " .. " + endsOn + ")");
        }
        this.everyNWeeks = (short) everyNWeeks;
        this.startsOn = startsOn;
        this.endsOn = endsOn;
        this.memo = memo;
        this.slots.clear();
        this.slots.addAll(newSlots);
    }

    /**
     * The one schedule rule: the slots due on {@code date}. Nothing when the template is not
     * {@code ACTIVE} or {@code date} is outside {@code startsOn..endsOn}. A {@code DAILY}/
     * {@code WEEKDAY} slot also skips the weeks its every-N-weeks cadence skips — weeks counted
     * Monday to Sunday from {@code startsOn}'s own week, so "every other week, Monday and Thursday"
     * keeps both days in the same week.
     */
    public List<DeliverySlot> slotsDueOn(LocalDate date) {
        Objects.requireNonNull(date, "date");
        if (status != RecurringOrderTemplateStatus.ACTIVE || date.isBefore(startsOn)
                || (endsOn != null && date.isAfter(endsOn))) {
            return List.of();
        }
        boolean cadenceWeek = weeksSinceStart(date) % everyNWeeks == 0;
        return slots.stream()
                .filter(slot -> slot.fallsOn(date))
                .filter(slot -> cadenceWeek || !slot.followsWeeklyCadence())
                .toList();
    }

    private long weeksSinceStart(LocalDate date) {
        LocalDate firstMonday = startsOn.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return ChronoUnit.WEEKS.between(firstMonday, date);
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

    public int getEveryNWeeks() {
        return everyNWeeks;
    }

    public LocalDate getStartsOn() {
        return startsOn;
    }

    public LocalDate getEndsOn() {
        return endsOn;
    }

    public List<DeliverySlot> getSlots() {
        return List.copyOf(slots);
    }

    public RecurringOrderTemplateStatus getStatus() {
        return status;
    }

    public String getMemo() {
        return memo;
    }
}
