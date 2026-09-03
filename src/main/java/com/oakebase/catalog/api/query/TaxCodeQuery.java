package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.TaxCodeView;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What other modules may ask about tax codes. Sales and purchasing snapshot the rate at document date. */
public interface TaxCodeQuery {

    Optional<TaxCodeView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<TaxCodeView> findAll();
}
