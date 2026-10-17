package com.oakebase.purchasing.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.supplier.api.query.SupplierQuery;
import com.oakebase.supplier.api.view.SupplierSummary;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The codes and names a purchasing response shows beside the ids it references (core plan 18e / 19a) —
 * resolved for a whole response or page at once, one published lookup per referenced type, so a
 * 50-row page costs the same few queries as one document.
 *
 * <p>Current names, for display — not a snapshot of what they were when the document was recorded.
 * Every reference here is to master data that is archived, never deleted, so a missing id is a
 * data-integrity fault and fails loudly rather than rendering a blank.
 */
@Component
class PurchasingLabels {

    private final SupplierQuery suppliers;
    private final ProductQuery products;
    private final UomQuery uoms;
    private final LocationQuery locations;

    PurchasingLabels(SupplierQuery suppliers, ProductQuery products, UomQuery uoms, LocationQuery locations) {
        this.suppliers = suppliers;
        this.products = products;
        this.uoms = uoms;
        this.locations = locations;
    }

    Request request() {
        return new Request();
    }

    /** Collects the ids a response needs, then resolves them all in {@link #resolve()}. */
    final class Request {
        private final Set<UUID> supplierIds = new HashSet<>();
        private final Set<UUID> productIds = new HashSet<>();
        private final Set<UUID> uomIds = new HashSet<>();
        private final Set<UUID> locationIds = new HashSet<>();
        private boolean baseUnits;

        Request supplier(UUID id) {
            supplierIds.add(id);
            return this;
        }

        Request product(UUID id) {
            productIds.add(id);
            return this;
        }

        Request uom(UUID id) {
            uomIds.add(id);
            return this;
        }

        /** The place the goods went to — a location, or a location that took them straight in. */
        Request location(UUID id) {
            locationIds.add(id);
            return this;
        }

        /**
         * Also resolve each requested product's <strong>base</strong> unit (core plan 34, F-010): a line's quantity is in the
         * base unit while its {@code uomCode} is the unit it was entered in, so a screen cannot label the quantity without
         * it. One more batched query for the whole page; opt-in so responses that do not show it keep their query count.
         */
        Request baseUnits() {
            baseUnits = true;
            return this;
        }

        Labels resolve() {
            Map<UUID, UUID> baseUomOf = baseUnits ? products.baseUomsOf(productIds) : Map.of();
            Set<UUID> allUoms = new HashSet<>(uomIds);
            allUoms.addAll(baseUomOf.values());
            return new Labels(suppliers.summariesOf(supplierIds), products.summariesOf(productIds),
                    uoms.summariesOf(allUoms), locations.refsOf(locationIds), baseUomOf);
        }
    }

    record Labels(Map<UUID, SupplierSummary> suppliers, Map<UUID, ProductSummary> products,
                  Map<UUID, UomSummary> uoms, Map<UUID, LocationRef> locations, Map<UUID, UUID> baseUomOf) {

        SupplierSummary supplier(UUID id) {
            return require(suppliers, id, "supplier");
        }

        ProductSummary product(UUID id) {
            return require(products, id, "product");
        }

        UomSummary uom(UUID id) {
            return require(uoms, id, "unit of measure");
        }

        /** The unit this product's quantities are held in; only for a request that asked for {@code baseUnits()}. */
        UomSummary baseUom(UUID productId) {
            UUID id = baseUomOf.get(productId);
            if (id == null) {
                throw new IllegalStateException("base unit of product " + productId + " was not resolved");
            }
            return require(uoms, id, "unit of measure");
        }

        LocationRef location(UUID id) {
            return require(locations, id, "location");
        }

        private static <T> T require(Map<UUID, T> found, UUID id, String what) {
            T summary = found.get(id);
            if (summary == null) {
                throw new IllegalStateException(what + " " + id + " is referenced but does not exist");
            }
            return summary;
        }
    }
}
