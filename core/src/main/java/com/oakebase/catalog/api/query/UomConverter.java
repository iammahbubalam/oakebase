package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.catalog.api.view.UomView;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about units of measure.
 *
 * <p>{@link #convert} is plan 12's real caller ({@code purchasing}, converting a receipt from a
 * supplier's unit to the product's base unit) — the first draft of that plan proposed a
 * quantity-only method, which its own design review proved would silently inflate inventory by the
 * conversion factor (the cost never converted alongside it). {@link ConvertedLine} exists so the
 * two values move together, by construction, not by caller discipline.
 */
public interface UomConverter {

    Optional<UomView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<UomView> findAll();

    /**
     * {@code quantity}/{@code unitCost} in {@code fromUomId}, converted to {@code toUomId} — same
     * unit is a no-op, no lookup. Tries the stored direction first
     * ({@code fromUomId -> toUomId}), then the inverse row with the factor inverted, so only one
     * direction needs to be seeded per pair.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code PRODUCT.CONVERSION_NOT_DEFINED} if neither direction has a conversion row for
     *         this product
     */
    ConvertedLine convert(UUID productId, BigDecimal quantity, BigDecimal unitCost,
                         UUID fromUomId, UUID toUomId);

    /**
     * {@link #convert} for many quantities of one product between one pair of units, looking the conversion up <strong>once</strong>
     * (core plan 30) - each answer is exactly what {@code convert(productId, quantity, ..., fromUomId, toUomId).quantity()} would
     * give, rounded the same way. What a caller summing many entered quantities needs instead of a lookup per quantity.
     * The same unit on both sides returns each quantity unchanged without a lookup; an empty collection asks the database nothing.
     *
     * @return each distinct quantity mapped to its converted value
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code PRODUCT.CONVERSION_NOT_DEFINED} if neither direction has a conversion row for this product
     */
    Map<BigDecimal, BigDecimal> convertAll(UUID productId, Collection<BigDecimal> quantities, UUID fromUomId, UUID toUomId);
}
