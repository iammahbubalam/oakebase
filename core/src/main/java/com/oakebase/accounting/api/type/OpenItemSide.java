package com.oakebase.accounting.api.type;

/** Which half of a match an open item is (core plan 43, X3): what is owed, or the money that closes it. */
public enum OpenItemSide {

    /** A customer's invoice, a supplier's bill - the thing owed. */
    BILL,
    /** A receipt, a payment, a credit note, an advance - money that is to be matched against a bill. Open means unmatched. */
    SETTLEMENT
}
