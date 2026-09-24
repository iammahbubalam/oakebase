package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.BRANCH_INACTIVE;
import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_INACTIVE;
import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.PRODUCT_INACTIVE;
import static com.oakebase.sales.internal.error.SalesError.WAREHOUSE_INACTIVE;

/**
 * The invariants every posting site in this module shares — mirrors
 * {@code purchasing.PurchasingValidation} exactly, with {@code CustomerQuery} standing in for
 * {@code SupplierQuery}. Shared here, once, rather than duplicated across
 * {@code SalesOrderService}/{@code DeliveryService}/{@code SalesInvoiceService}/
 * {@code CustomerReceiptService}/{@code RecurringOrderTemplateService}.
 */
@Component
class SalesValidation {

    private final WarehouseQuery warehouses;
    private final CustomerQuery customers;
    private final ProductQuery products;
    private final BranchQuery branches;

    SalesValidation(WarehouseQuery warehouses, CustomerQuery customers, ProductQuery products,
                    BranchQuery branches) {
        this.warehouses = warehouses;
        this.customers = customers;
        this.products = products;
        this.branches = branches;
    }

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

    void requireActiveCustomerInOrg(UUID customerId, UUID organizationId) {
        boolean ok = customers.existsAndActive(customerId)
                && customers.organizationOf(customerId).map(organizationId::equals).orElse(false);
        if (!ok) {
            throw DomainException.conflict(CUSTOMER_INACTIVE,
                    "customer " + customerId + " does not exist, is archived, or belongs to "
                            + "another organization",
                    Map.of("customerId", customerId.toString()));
        }
    }

    /**
     * Existence and organization only — archived customers pass. For collecting on business already
     * done (billing what was delivered, receiving payment, printing a statement): archiving stops a
     * customer taking new orders, it never forgives what they owe. {@code customer} cannot see
     * sales or the ledger (it sits below both), so refusing the archive itself is not an option;
     * the split between this and {@link #requireActiveCustomerInOrg} is the fix instead.
     */
    void requireCustomerInOrg(UUID customerId, UUID organizationId) {
        boolean ok = customers.organizationOf(customerId).map(organizationId::equals).orElse(false);
        if (!ok) {
            throw DomainException.notFound(CUSTOMER_NOT_FOUND, "customer", customerId);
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
