package com.oakebase.sales.internal.web.view;

import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.organization.api.view.LocationRef;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What is wanted on one day, by place and product, against what is on the shelf (core plan 30). Quantities are decimal
 * strings in the product's <strong>base unit</strong>. It is advice built from what is known now - {@code generatedAt} says
 * when - not a reservation: the real checks (availability, credit, reservation) stay at order confirmation.
 *
 * @param rows      one per place and product with anything wanted, ordered by place then product code
 * @param totals    the same figures summed over places, one per product; {@code shortfall} is the sum of the places' own
 *                  shortfalls - a surplus at one place never covers a shortage at another (that is a transfer decision)
 * @param preparable how many standing orders are due that day with no draft yet, within what the caller may read
 */
public record DemandResponse(
        LocalDate date,
        UUID organizationId,
        Instant generatedAt,
        List<Row> rows,
        List<Total> totals,
        Preparable preparable) {

    /**
     * @param subscription a due standing order nobody has prepared a draft for yet
     * @param drafted      orders in DRAFT for the day (a prepared standing order is counted here, once)
     * @param committed    confirmed and part-delivered orders for the day: what is still to go out; its stock is already reserved
     * @param needsStock   {@code subscription + drafted}: what still has to come off the shelf
     * @param available    on hand minus reserved at this place now, across the product's active batches (can be negative)
     * @param shortfall    {@code max(0, needsStock - max(available, 0))}
     */
    public record Row(LocationRef location, ProductSummary product, UomSummary baseUom,
                      BigDecimal subscription, BigDecimal drafted, BigDecimal committed, BigDecimal needsStock,
                      BigDecimal available, BigDecimal shortfall) {
    }

    public record Total(ProductSummary product, UomSummary baseUom,
                        BigDecimal subscription, BigDecimal drafted, BigDecimal committed, BigDecimal needsStock,
                        BigDecimal shortfall) {
    }

    public record Preparable(int templateCount) {
    }
}
