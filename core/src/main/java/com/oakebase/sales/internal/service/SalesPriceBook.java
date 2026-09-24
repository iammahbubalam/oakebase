package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.PriceQuery;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.PriceSource;
import com.oakebase.sales.internal.persistence.CustomerPriceRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.PRICE_REQUIRED;

/**
 * The one rule for what a line should cost when the caller names no price (plan 16): the customer's
 * own price for that product and unit, in force at the moment given; failing that, the product's
 * flat catalog price converted into the unit; failing that, nothing — the caller must type one.
 * There are no per-category prices: a customer's category is a label only (the human, 2026-09-24).
 * A price the caller does send always wins; this is only ever the default.
 */
@Component
class SalesPriceBook {

    private final CustomerPriceRepository customerPrices;
    private final PriceQuery catalogPrices;
    private final ProductQuery products;
    private final UomConverter uomConverter;

    SalesPriceBook(CustomerPriceRepository customerPrices, PriceQuery catalogPrices,
                   ProductQuery products, UomConverter uomConverter) {
        this.customerPrices = customerPrices;
        this.catalogPrices = catalogPrices;
        this.products = products;
        this.uomConverter = uomConverter;
    }

    record Suggestion(BigDecimal unitPrice, PriceSource source) {
    }

    Optional<Suggestion> suggest(UUID organizationId, UUID customerId, UUID productId, UUID uomId,
                                 Instant at) {
        Optional<Suggestion> own = customerPrices
                .findFirstByCustomerIdAndProductIdAndUomIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        customerId, productId, uomId, at)
                .map(price -> new Suggestion(price.getUnitPrice(), PriceSource.CUSTOMER));
        if (own.isPresent()) {
            return own;
        }
        return catalogPrices.find(organizationId, productId).flatMap(price -> products.baseUomOf(productId)
                .map(baseUom -> uomConverter.convert(productId, BigDecimal.ONE, price.price(), baseUom, uomId)
                        .unitCost())
                .map(unitPrice -> new Suggestion(unitPrice, PriceSource.CATALOG)));
    }

    /**
     * The moment a delivery on {@code day} takes its price from: the customer's price in force on
     * that day (the human, 2026-09-24). Asked ahead of the day, the day's first price; on the day,
     * the price in force {@code now} — so a change made that morning counts; asked afterwards, the
     * day's last price, never a later day's.
     */
    static Instant momentOn(LocalDate day, ZoneId zone, Instant now) {
        Instant dayStart = day.atStartOfDay(zone).toInstant();
        Instant dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().minus(1, ChronoUnit.MICROS);
        return now.isBefore(dayStart) ? dayStart : now.isAfter(dayEnd) ? dayEnd : now;
    }

    /** {@link #suggest}, or {@code SALES.PRICE_REQUIRED} when there is nothing to suggest. */
    BigDecimal require(UUID organizationId, UUID customerId, UUID productId, UUID uomId, Instant at) {
        return suggest(organizationId, customerId, productId, uomId, at)
                .map(Suggestion::unitPrice)
                .orElseThrow(() -> new DomainException(PRICE_REQUIRED,
                        "no price given for product " + productId + ", and the customer has no price "
                                + "for it and the catalog none either",
                        Map.of("productId", productId.toString(), "uomId", uomId.toString())));
    }
}
