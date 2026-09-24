package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.DeliverySlotKind;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.TEMPLATE_SCHEDULE_INVALID;

/**
 * One "what and when" of a {@link RecurringOrderTemplate} (plan 16): a value, not an entity. It has
 * no identity of its own and is never edited in place — editing a template replaces its slots
 * whole — so it lives in its template's element collection. That is also what keeps the template's
 * {@code @Version} honest: a change to an owned collection is a change to the template, so an edit
 * that touches only the slots still bumps the version and still answers {@code If-Match}.
 */
@Embeddable
public class DeliverySlot {

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private DeliverySlotKind kind;

    @Column(name = "weekday")
    private Short weekday;

    @Column(name = "month_day")
    private Short monthDay;

    @Column(name = "on_date")
    private LocalDate onDate;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false)
    private UUID uomId;

    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity;

    protected DeliverySlot() {
    }

    /**
     * @throws DomainException {@code SALES.TEMPLATE_SCHEDULE_INVALID} unless exactly the day field
     *         {@code kind} needs is set, in range
     */
    public DeliverySlot(DeliverySlotKind kind, Short weekday, Short monthDay, LocalDate onDate,
                        UUID productId, UUID uomId, BigDecimal quantity) {
        if (kind == null || !namesExactlyItsDay(kind, weekday, monthDay, onDate)) {
            throw new DomainException(TEMPLATE_SCHEDULE_INVALID,
                    "slot " + kind + " must name exactly the day its kind needs (weekday " + weekday
                            + ", month day " + monthDay + ", date " + onDate + ")");
        }
        this.kind = kind;
        this.weekday = weekday;
        this.monthDay = monthDay;
        this.onDate = onDate;
        this.productId = Objects.requireNonNull(productId, "productId");
        this.uomId = Objects.requireNonNull(uomId, "uomId");
        this.quantity = Amounts.requirePositive(quantity, "quantity");
    }

    private static boolean namesExactlyItsDay(DeliverySlotKind kind, Short weekday, Short monthDay,
                                              LocalDate onDate) {
        boolean hasWeekday = weekday != null;
        boolean hasMonthDay = monthDay != null;
        boolean hasDate = onDate != null;
        return switch (kind) {
            case DAILY -> !hasWeekday && !hasMonthDay && !hasDate;
            case WEEKDAY -> hasWeekday && weekday >= 1 && weekday <= 7 && !hasMonthDay && !hasDate;
            case MONTH_DAY -> hasMonthDay && monthDay >= 1 && monthDay <= 31 && !hasWeekday && !hasDate;
            case DATE -> hasDate && !hasWeekday && !hasMonthDay;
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

    /** Value equality — two slots saying the same thing are the same slot. */
    @Override
    public boolean equals(Object other) {
        return other instanceof DeliverySlot that && kind == that.kind
                && Objects.equals(weekday, that.weekday) && Objects.equals(monthDay, that.monthDay)
                && Objects.equals(onDate, that.onDate) && productId.equals(that.productId)
                && uomId.equals(that.uomId) && quantity.compareTo(that.quantity) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, weekday, monthDay, onDate, productId, uomId, quantity.stripTrailingZeros());
    }
}
