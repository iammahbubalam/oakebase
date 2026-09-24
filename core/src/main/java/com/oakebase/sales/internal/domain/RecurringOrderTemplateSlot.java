package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.DeliverySlotKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.TEMPLATE_SCHEDULE_INVALID;

/**
 * One "what and when" of a {@link RecurringOrderTemplate}. Immutable once written: editing a
 * template replaces its slots wholesale, so a slot never changes in place and needs no version of
 * its own — the template's covers it.
 */
@Entity
@Table(name = "recurring_order_template_slot", schema = "sales")
public class RecurringOrderTemplateSlot {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false, updatable = false)
    private RecurringOrderTemplate template;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20, updatable = false)
    private DeliverySlotKind kind;

    @Column(name = "weekday", updatable = false)
    private Short weekday;

    @Column(name = "month_day", updatable = false)
    private Short monthDay;

    @Column(name = "on_date", updatable = false)
    private LocalDate onDate;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    protected RecurringOrderTemplateSlot() {
    }

    RecurringOrderTemplateSlot(RecurringOrderTemplate template, DeliverySlotSpec spec) {
        Objects.requireNonNull(spec, "slot");
        if (spec.kind() == null || !namesExactlyItsDay(spec)) {
            throw new DomainException(TEMPLATE_SCHEDULE_INVALID,
                    "slot " + spec.kind() + " must name exactly the day its kind needs (weekday "
                            + spec.weekday() + ", month day " + spec.monthDay() + ", date " + spec.onDate() + ")");
        }
        this.template = template;
        this.kind = spec.kind();
        this.weekday = spec.weekday();
        this.monthDay = spec.monthDay();
        this.onDate = spec.onDate();
        this.productId = Objects.requireNonNull(spec.productId(), "productId");
        this.uomId = Objects.requireNonNull(spec.uomId(), "uomId");
        this.quantity = Amounts.requirePositive(spec.quantity(), "quantity");
    }

    private static boolean namesExactlyItsDay(DeliverySlotSpec spec) {
        boolean weekday = spec.weekday() != null;
        boolean monthDay = spec.monthDay() != null;
        boolean date = spec.onDate() != null;
        return switch (spec.kind()) {
            case DAILY -> !weekday && !monthDay && !date;
            case WEEKDAY -> weekday && spec.weekday() >= 1 && spec.weekday() <= 7 && !monthDay && !date;
            case MONTH_DAY -> monthDay && spec.monthDay() >= 1 && spec.monthDay() <= 31 && !weekday && !date;
            case DATE -> date && !weekday && !monthDay;
        };
    }

    /** Whether this slot's day is {@code date}, ignoring the template's own window and cadence.
     *  A month day past the month's end falls on its last day — "the 31st" is 28 February. */
    boolean fallsOn(LocalDate date) {
        return switch (kind) {
            case DAILY -> true;
            case WEEKDAY -> date.getDayOfWeek().getValue() == weekday;
            case MONTH_DAY -> date.getDayOfMonth() == Math.min(monthDay, YearMonth.from(date).lengthOfMonth());
            case DATE -> date.equals(onDate);
        };
    }

    /** Whether the template's every-N-weeks cadence applies — a day of the month or a date is
     *  already specific, so only the recurring-within-a-week kinds skip weeks. */
    boolean followsWeeklyCadence() {
        return kind == DeliverySlotKind.DAILY || kind == DeliverySlotKind.WEEKDAY;
    }

    public UUID getId() {
        return id;
    }

    public DeliverySlotKind getKind() {
        return kind;
    }

    public Short getWeekday() {
        return weekday;
    }

    public Short getMonthDay() {
        return monthDay;
    }

    public LocalDate getOnDate() {
        return onDate;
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

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof RecurringOrderTemplateSlot that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return RecurringOrderTemplateSlot.class.hashCode();
    }
}
