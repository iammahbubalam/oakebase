package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.view.LocationRef;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The codes and names a sales response shows beside the ids it references (core plan 18e / 19a) —
 * resolved for a whole response or page at once, one published lookup per referenced type, so a
 * 50-row page costs the same few queries as one document.
 *
 * <p>Current names, for display — not a snapshot of what they were when the document was recorded.
 * Every reference here is to master data that is archived, never deleted, so a missing id is a
 * data-integrity fault and fails loudly rather than rendering a blank.
 */
@Component
class SalesLabels {

    private final CustomerQuery customers;
    private final ProductQuery products;
    private final UomQuery uoms;
    private final LocationQuery locations;

    SalesLabels(CustomerQuery customers, ProductQuery products, UomQuery uoms, LocationQuery locations) {
        this.customers = customers;
        this.products = products;
        this.uoms = uoms;
        this.locations = locations;
    }

    Request request() {
        return new Request();
    }

    /** Collects the ids a response needs, then resolves them all in {@link #resolve()}. */
    final class Request {
        private final Set<UUID> customerIds = new HashSet<>();
        private final Set<UUID> productIds = new HashSet<>();
        private final Set<UUID> uomIds = new HashSet<>();
        private final Set<UUID> locationIds = new HashSet<>();

        Request customer(UUID id) {
            customerIds.add(id);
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

        Request location(UUID id) {
            locationIds.add(id);
            return this;
        }

        Labels resolve() {
            return new Labels(customers.summariesOf(customerIds), products.summariesOf(productIds),
                    uoms.summariesOf(uomIds), locations.refsOf(locationIds));
        }
    }

    record Labels(Map<UUID, CustomerSummary> customers, Map<UUID, ProductSummary> products,
                  Map<UUID, UomSummary> uoms, Map<UUID, LocationRef> locations) {

        CustomerSummary customer(UUID id) {
            return require(customers, id, "customer");
        }

        ProductSummary product(UUID id) {
            return require(products, id, "product");
        }

        UomSummary uom(UUID id) {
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
