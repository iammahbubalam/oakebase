package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.jspecify.annotations.Nullable;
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
    private final AuthorizationService authorization;

    SalesLabels(CustomerQuery customers, ProductQuery products, UomQuery uoms, LocationQuery locations,
                AuthorizationService authorization) {
        this.authorization = authorization;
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
        private final Set<UUID> deliveryPointOrganizations = new HashSet<>();
        private boolean baseUnits;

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

        /**
         * Also resolve where to deliver to each requested customer (core plan 31) - one more query for the whole page, and
         * only for a caller who may read customers in <em>every</em> organization named here: a map point is address data, and
         * the address is {@code CUSTOMER.READ}'s, so holding {@code SALES.READ} alone never reveals it. Name the organization of
         * each document on the page; if the page ever mixed organizations, one the caller may not read customers in withholds
         * the points of the whole page rather than letting the last organization named decide. Opt-in: only the responses that
         * show a point ask, so the others keep their query count.
         */
        Request deliveryPoints(UUID organizationId) {
            deliveryPointOrganizations.add(organizationId);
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

        private boolean mayReadCustomerPoints() {
            return !deliveryPointOrganizations.isEmpty() && deliveryPointOrganizations.stream()
                    .allMatch(organization -> authorization.hasCode("CUSTOMER.READ", ScopeRef.organization(organization)));
        }

        Labels resolve() {
            Map<UUID, UUID> baseUomOf = baseUnits ? products.baseUomsOf(productIds) : Map.of();
            Set<UUID> allUoms = new HashSet<>(uomIds);
            allUoms.addAll(baseUomOf.values());
            return new Labels(customers.summariesOf(customerIds), products.summariesOf(productIds),
                    uoms.summariesOf(allUoms), locations.refsOf(locationIds),
                    mayReadCustomerPoints() ? customers.deliveryPointsOf(customerIds) : Map.of(), baseUomOf);
        }
    }

    record Labels(Map<UUID, CustomerSummary> customers, Map<UUID, ProductSummary> products,
                  Map<UUID, UomSummary> uoms, Map<UUID, LocationRef> locations,
                  Map<UUID, DeliveryPointView> points, Map<UUID, UUID> baseUomOf) {

        CustomerSummary customer(UUID id) {
            return require(customers, id, "customer");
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

        /** Where to deliver to this customer, or {@code null} when no address has a map point (or none was asked for). */
        @Nullable DeliveryPointView deliveryPoint(UUID customerId) {
            return points.get(customerId);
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
