package com.oakebase.purchasing.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.organization.api.view.BranchSummary;
import com.oakebase.organization.api.view.WarehouseSummary;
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
    private final WarehouseQuery warehouses;
    private final BranchQuery branches;

    PurchasingLabels(SupplierQuery suppliers, ProductQuery products, UomQuery uoms, WarehouseQuery warehouses,
                BranchQuery branches) {
        this.suppliers = suppliers;
        this.products = products;
        this.uoms = uoms;
        this.warehouses = warehouses;
        this.branches = branches;
    }

    Request request() {
        return new Request();
    }

    /** Collects the ids a response needs, then resolves them all in {@link #resolve()}. */
    final class Request {
        private final Set<UUID> supplierIds = new HashSet<>();
        private final Set<UUID> productIds = new HashSet<>();
        private final Set<UUID> uomIds = new HashSet<>();
        private final Set<UUID> warehouseIds = new HashSet<>();
        private final Set<UUID> branchIds = new HashSet<>();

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

        Request warehouse(UUID id) {
            warehouseIds.add(id);
            return this;
        }

        Request branch(UUID id) {
            branchIds.add(id);
            return this;
        }

        Labels resolve() {
            return new Labels(suppliers.summariesOf(supplierIds), products.summariesOf(productIds),
                    uoms.summariesOf(uomIds), warehouses.summariesOf(warehouseIds), branches.summariesOf(branchIds));
        }
    }

    record Labels(Map<UUID, SupplierSummary> suppliers, Map<UUID, ProductSummary> products,
                  Map<UUID, UomSummary> uoms, Map<UUID, WarehouseSummary> warehouses,
                  Map<UUID, BranchSummary> branches) {

        SupplierSummary supplier(UUID id) {
            return require(suppliers, id, "supplier");
        }

        ProductSummary product(UUID id) {
            return require(products, id, "product");
        }

        UomSummary uom(UUID id) {
            return require(uoms, id, "unit of measure");
        }

        WarehouseSummary warehouse(UUID id) {
            return require(warehouses, id, "warehouse");
        }

        BranchSummary branch(UUID id) {
            return require(branches, id, "branch");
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
