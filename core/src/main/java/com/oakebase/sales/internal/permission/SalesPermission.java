package com.oakebase.sales.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * {@code SELL} and {@code RECEIVE} are a deliberate segregation-of-duties split — the person who
 * records a sale should not, by default, be the same person who collects payment against it.
 * <strong>No same-person check exists anywhere, and none is planned</strong> — a solo owner-operator
 * holding every permission here must keep working exactly as well as a staffed business splitting
 * them across people (mirrors {@code purchasing.PurchasingPermission}'s own reasoning exactly).
 *
 * <p>Everything but {@code MANAGE_PRICES} is checked at {@code LOCATION} scope — a location is where a sale
 * is made (core plans 23 and 25), so a shop manager or cashier holds these at their own location and
 * nowhere else, while a grant at an org unit or the organization covers every location beneath it. {@code MANAGE_PRICES} is a
 * customer's price across the organization. {@code SELL} deliberately covers the entire
 * order→confirm→deliver→invoice chain, not one permission per document — plan 14's "one universal
 * system": the staged flow and the instant {@code QuickSaleService} orchestration walk through the
 * exact same aggregates, so splitting authorization by document would force a quick sale to require
 * four permissions for one action a single salesperson performs.
 */
public enum SalesPermission implements Permission {

    READ("SALES.READ",
            "View sales orders, deliveries, sales invoices, customer receipts and recurring order "
                    + "templates."),
    SELL("SALES.SELL",
            "The whole sale-making capability: record a sales order, confirm it, record a delivery "
                    + "or a sales invoice against it, or run a quick (instant) sale that does all of "
                    + "those in one call. Checked at the selling location, not the whole "
                    + "organization — a shop's cashier sells at their own shop only."),
    MANAGE("SALES.MANAGE",
            "Cancel or close a sales order — an administrative correction after the fact, distinct "
                    + "from the selling action itself."),
    RECEIVE("SALES.RECEIVE",
            "Record a payment received from a customer. Checked at the location that takes the money."),
    MANAGE_TEMPLATES("SALES.MANAGE_TEMPLATES",
            "Create, update, pause or archive a recurring order template."),
    MANAGE_PRICES("SALES.MANAGE_PRICES",
            "Set a customer's own selling price for a product, from a given moment on.");

    private final String code;
    private final String description;

    SalesPermission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String description() {
        return description;
    }
}
