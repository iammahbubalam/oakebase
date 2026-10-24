package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.LOCATION_CANNOT_SELL;
import static com.oakebase.sales.internal.error.SalesError.LOCATION_INACTIVE;
import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_INACTIVE;
import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.PRODUCT_INACTIVE;

/**
 * The invariants every posting site in this module shares — mirrors
 * {@code purchasing.PurchasingValidation} exactly, with {@code CustomerQuery} standing in for
 * {@code SupplierQuery}. Shared here, once, rather than duplicated across
 * {@code SalesOrderService}/{@code DeliveryService}/{@code SalesInvoiceService}/
 * {@code CustomerReceiptService}/{@code RecurringOrderTemplateService}.
 */
@Component
class SalesValidation {

    private final CustomerQuery customers;
    private final ProductQuery products;
    private final LocationQuery locations;

    SalesValidation(CustomerQuery customers, ProductQuery products,
                    LocationQuery locations) {
        this.customers = customers;
        this.products = products;
        this.locations = locations;
    }

    /**
     * The location a document names must exist in this organization, be active and be an ordinary location (not
     * the system "In transit" one). Returned so the caller can stamp the org unit that answers for it (rule 19).
     * For documents of an order that already exists - a delivery, an invoice, a receipt; whether the location may
     * start <em>new</em> sales is {@link #requireSellingLocation}'s question.
     */
    LocationView requireActiveLocation(UUID locationId, UUID organizationId) {
        return locations.findById(locationId)
                .filter(location -> location.status().isActive() && !location.isSystem())
                .filter(location -> organizationId.equals(location.organizationId()))
                .orElseThrow(() -> DomainException.conflict(LOCATION_INACTIVE,
                        "location " + locationId + " does not exist, is archived, or belongs to another "
                                + "organization",
                        Map.of("locationId", locationId.toString())));
    }

    /**
     * As {@link #requireActiveLocation}, and the location must also be <em>able</em> to sell (rule 18: the
     * location able, then the person allowed). Asked when a sale <em>starts</em> - a new order, a quick sale, a
     * delivery template - and not again for what follows from an existing order, so switching "sells" off never
     * strands an order that is already taken.
     */
    LocationView requireSellingLocation(UUID locationId, UUID organizationId) {
        LocationView location = requireActiveLocation(locationId, organizationId);
        if (!location.can(LocationCapability.SELL)) {
            throw DomainException.conflict(LOCATION_CANNOT_SELL,
                    location.name() + " (" + location.code() + ") is not set up to sell. Switch on \"sells\" for "
                            + "it in Locations, or sell from another location.",
                    Map.of("locationId", locationId.toString()));
        }
        // A sale starting here makes the location "in use": hold it against a concurrent archive (core plan 25).
        if (!locations.holdActive(locationId)) {
            throw DomainException.conflict(LOCATION_INACTIVE, "location " + locationId + " was archived meanwhile",
                    Map.of("locationId", locationId.toString()));
        }
        return location;
    }

    /** The org unit that answers for the location now, or {@code null}: the stamp a new document records. */
    @org.jspecify.annotations.Nullable
    UUID orgUnitOf(UUID locationId) {
        return locations.findById(locationId).map(LocationView::effectiveOrgUnitId).orElse(null);
    }

    /** The customer's own net days, or {@code null} - the due date of an invoice that names no payment term (core plan 43, X3e). */
    @org.jspecify.annotations.Nullable
    Integer paymentTermsDaysOf(UUID customerId) {
        return customers.findById(customerId).map(com.oakebase.customer.api.view.CustomerView::paymentTermsDays).orElse(null);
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
