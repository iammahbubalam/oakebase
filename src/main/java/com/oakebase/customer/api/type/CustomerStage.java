package com.oakebase.customer.api.type;

/**
 * Where a party sits in the relationship — independent of {@code status} (is this row usable at
 * all). A dead-end lead and an accidentally-archived customer are different facts.
 *
 * <p>Mutated only through {@code Customer}'s own commands ({@code qualify}/{@code convert}/
 * {@code deactivate}/{@code reactivate}) — never a raw setter, the same "state transitions are
 * commands, not a field assignment" rule every document in this codebase follows. See plan 07's
 * transition table.
 */
public enum CustomerStage {
    LEAD,
    PROSPECT,
    CUSTOMER,
    INACTIVE
}
