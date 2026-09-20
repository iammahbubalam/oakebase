package com.oakebase.purchasing.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.supplier.api.query.SupplierQuery;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.BRANCH_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.PRODUCT_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.WAREHOUSE_INACTIVE;

/**
 * The invariants every posting site in this module shares — genuinely its own, the same reasoning
 * {@code StockLedger.post} already gives for re-checking a batch/product even though a caller has
 * authorized its own document: a published contract from another module trusts nothing it can
 * cheaply re-verify. Shared here, once, rather than duplicated across
 * {@code PurchaseOrderService}/{@code GoodsReceiptService}/{@code SupplierInvoiceService}/
 * {@code SupplierPaymentService}/{@code DirectPurchaseService}.
 */
@Component
class PurchasingValidation {

    private final WarehouseQuery warehouses;
    private final SupplierQuery suppliers;
    private final ProductQuery products;
    private final BranchQuery branches;

    PurchasingValidation(WarehouseQuery warehouses, SupplierQuery suppliers, ProductQuery products,
                        BranchQuery branches) {
        this.warehouses = warehouses;
        this.suppliers = suppliers;
        this.products = products;
        this.branches = branches;
    }

    /** Every document in this module carries a real {@code branch_id} — unlike {@code accounting},
     *  where it is optional, this is always validated. */
    void requireActiveBranchInOrg(UUID branchId, UUID organizationId) {
        boolean ok = branches.existsAndActive(branchId)
                && branches.findById(branchId).map(b -> organizationId.equals(b.organizationId())).orElse(false);
        if (!ok) {
            throw DomainException.conflict(BRANCH_INACTIVE,
                    "branch " + branchId + " does not exist, is archived, or belongs to another "
                            + "organization",
                    Map.of("branchId", branchId.toString()));
        }
    }

    /** @return the warehouse's organization, once confirmed active and matching. */
    UUID requireActiveWarehouseInOrg(UUID warehouseId, UUID organizationId) {
        UUID warehouseOrg = warehouses.organizationOf(warehouseId)
                .filter(id -> warehouses.existsAndActive(warehouseId))
                .orElseThrow(() -> DomainException.conflict(WAREHOUSE_INACTIVE,
                        "warehouse " + warehouseId + " does not exist or is archived",
                        Map.of("warehouseId", warehouseId.toString())));
        if (!warehouseOrg.equals(organizationId)) {
            throw DomainException.conflict(WAREHOUSE_INACTIVE,
                    "warehouse " + warehouseId + " does not belong to organization " + organizationId,
                    Map.of("warehouseId", warehouseId.toString()));
        }
        return warehouseOrg;
    }

    /** The first draft's stated invariant used {@code existsAndActive(id)} alone, which the design
     *  review found does not check organization at all — both checks are required. */
    void requireActiveSupplierInOrg(UUID supplierId, UUID organizationId) {
        boolean ok = suppliers.existsAndActive(supplierId)
                && suppliers.organizationOf(supplierId).map(organizationId::equals).orElse(false);
        if (!ok) {
            throw DomainException.conflict(SUPPLIER_INACTIVE,
                    "supplier " + supplierId + " does not exist, is archived, or belongs to "
                            + "another organization",
                    Map.of("supplierId", supplierId.toString()));
        }
    }

    void requireActiveProductInOrg(UUID productId, UUID organizationId) {
        boolean ok = products.existsAndActive(productId)
                && products.organizationOf(productId).map(organizationId::equals).orElse(false);
        if (!ok) {
            throw DomainException.conflict(PRODUCT_INACTIVE,
                    "product " + productId + " does not exist, is archived, or belongs to "
                            + "another organization",
                    Map.of("productId", productId.toString()));
        }
    }
}
