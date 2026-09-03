package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.UomView;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about units of measure: lookup only, deliberately.
 *
 * <p>The per-product conversion factors this name might suggest live in {@code UomConversion} and
 * {@code UomConversionRepository}, entirely inside this module — nothing outside {@code catalog}
 * needs to convert a quantity yet, so no such method is published here. Add one when a real caller
 * (inventory or purchasing, converting a receipt from a supplier's unit to the base unit) needs it;
 * building it on spec now would be exactly the abstraction the guide says not to create before a
 * second implementation exists.
 */
public interface UomConverter {

    Optional<UomView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<UomView> findAll();
}
