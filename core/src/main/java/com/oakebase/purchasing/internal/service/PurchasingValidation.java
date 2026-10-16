package com.oakebase.purchasing.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.supplier.api.query.SupplierQuery;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.PRODUCT_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_INACTIVE;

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

    private final SupplierQuery suppliers;
    private final ProductQuery products;

    PurchasingValidation(SupplierQuery suppliers, ProductQuery products) {
        this.suppliers = suppliers;
        this.products = products;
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
