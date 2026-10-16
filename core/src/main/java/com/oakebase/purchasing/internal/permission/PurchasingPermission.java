package com.oakebase.purchasing.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * {@code MANAGE}/{@code APPROVE} and {@code INVOICE}/{@code PAY} are two deliberate segregation-
 * of-duties splits — the person who requests a purchase should not, by default, be the same person
 * who approves spending it; the person recording what's owed should not, by default, also be the
 * one who can disburse it. <strong>No same-person check exists anywhere, and none is planned</strong>
 * — a solo owner-operator holding every permission here must keep working exactly as well as a
 * staffed business splitting them across people. Recorded here so a later slice does not "fix"
 * this into a lockout.
 *
 * <p>{@code RECEIVE}/{@code DIRECT_PURCHASE} are checked at the scope of the receiving location (a
 * warehouse, or a store taking goods straight in - core plans 23e and 25), not
 * {@code ORGANIZATION} — a storekeeper physically receiving goods is not an accountant posting
 * journal entries, which is the precedent the first draft of plan 12 copied and its design review
 * found wrong. Every other permission here is {@code ORGANIZATION}-scoped.
 */
public enum PurchasingPermission implements Permission {

    READ("PURCHASING.READ",
            "View purchase orders, goods receipts, supplier invoices, payments and direct purchases."),
    MANAGE("PURCHASING.MANAGE",
            "Create, cancel or close a purchase order while it is still in a DRAFT/PARTIALLY_RECEIVED "
                    + "state."),
    APPROVE("PURCHASING.APPROVE",
            "Approve a DRAFT purchase order, committing the business to buy."),
    RECEIVE("PURCHASING.RECEIVE",
            "Record a goods receipt against an approved purchase order, or reverse one. Checked at "
                    + "the receiving location, not the whole organization."),
    INVOICE("PURCHASING.INVOICE",
            "Record a supplier's invoice against goods already received."),
    PAY("PURCHASING.PAY",
            "Record a payment to a supplier."),
    DIRECT_PURCHASE("PURCHASING.DIRECT_PURCHASE",
            "Record an informal purchase with no purchase order, from a supplier the receiver deals "
                    + "with directly — a storekeeper buying milk off a farmer's cart. Creates a "
                    + "payable like any other purchase (plan 13); settling it is a separate "
                    + "PURCHASING.PAY act. Checked at the receiving location.");

    private final String code;
    private final String description;

    PurchasingPermission(String code, String description) {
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
