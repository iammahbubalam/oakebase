package com.oakebase.accounting.api.type;

/**
 * Whom a receivable or payable line is with (core plan 43, X0 / X3): the kind half of the universal party reference
 * ({@code party_type} + {@code party_id}) on a journal line. Mirrors {@code journal_line_party_type_valid} and
 * {@code allocation_party_type_valid} in {@code V10__accounting.sql}; the three move together (plan 41 F2c adds the
 * related party).
 */
public enum PartyType {

    /** A buyer: owes the business, on the receivable control account. */
    CUSTOMER(AccountRole.AR_CONTROL),
    /** A seller: the business owes them, on the payable control account. */
    SUPPLIER(AccountRole.AP_CONTROL);

    private final AccountRole controlRole;

    PartyType(AccountRole controlRole) {
        this.controlRole = controlRole;
    }

    /** The control account role this kind of party's open items live on. */
    public AccountRole controlRole() {
        return controlRole;
    }

    /**
     * The side of the ledger on which a <em>bill</em> (the thing owed) sits for this kind of party: a customer's invoice
     * debits the receivable, a supplier's bill credits the payable. Money settling it sits on the other side.
     */
    public boolean billIsDebit() {
        return this == CUSTOMER;
    }
}
