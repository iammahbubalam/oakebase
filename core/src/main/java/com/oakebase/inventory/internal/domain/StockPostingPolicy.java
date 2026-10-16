package com.oakebase.inventory.internal.domain;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;

import java.util.Optional;

/**
 * What a stock movement that {@code inventory} owns is worth in the books (core plan 26): the account <em>roles</em> to
 * debit and credit - never account ids, which belong to a chart and are resolved at posting time.
 *
 * <p>Only movements with no owning document module are inventory's: an adjustment up or down, which includes the
 * in-transit write-off. A goods receipt, a direct purchase or a delivery is posted by {@code purchasing} / {@code sales}
 * with its own counter-account (GRNI, AP, COGS), and a transfer moves value between two locations of one
 * organization-wide account, so none of those has a recipe here ({@link #recipeFor} is empty for them).
 *
 * <p>Pure on purpose - no Spring, no repository - so the whole table is testable in milliseconds. The {@code switch} over
 * {@link AdjustmentReason} has no {@code default}: a new reason without a decision about its accounting does not compile.
 */
public final class StockPostingPolicy {

    private StockPostingPolicy() {
    }

    /** The journal entry a movement of this kind calls for, and the {@code sourceDocType} it is posted under. */
    public record Recipe(AccountRole debit, AccountRole credit, String sourceDocType) {
    }

    /**
     * @param type   the movement's type
     * @param reason its reason code; required for the two adjustment types, ignored for every other
     * @return the recipe, or empty when another module posts this movement (or none needs to)
     */
    public static Optional<Recipe> recipeFor(MovementType type, AdjustmentReason reason) {
        return switch (type) {
            case ADJUSTMENT_IN -> Optional.of(gainOrOpening(reason));
            case ADJUSTMENT_OUT -> Optional.of(loss(reason));
            case RECEIPT, ISSUE, TRANSFER_IN, TRANSFER_OUT -> Optional.empty();
        };
    }

    private static Recipe gainOrOpening(AdjustmentReason reason) {
        return switch (reason) {
            case OPENING_BALANCE ->
                    new Recipe(AccountRole.INVENTORY, AccountRole.OPENING_BALANCE_EQUITY, SourceDocType.STOCK_ADJUSTMENT);
            case CUSTOMER_RETURN, RECOUNT, OTHER ->
                    new Recipe(AccountRole.INVENTORY, AccountRole.INVENTORY_GAIN, SourceDocType.STOCK_ADJUSTMENT);
            case WASTAGE, DAMAGE, PROCESS_LOSS, EXPIRY, THEFT, TRANSIT_LOSS ->
                    throw new IllegalArgumentException(reason + " is not valid on an ADJUSTMENT_IN");
        };
    }

    private static Recipe loss(AdjustmentReason reason) {
        return switch (reason) {
            case TRANSIT_LOSS -> new Recipe(AccountRole.INVENTORY_LOSS, AccountRole.INVENTORY, SourceDocType.TRANSIT_LOSS);
            case WASTAGE, DAMAGE, PROCESS_LOSS, EXPIRY, THEFT, RECOUNT, OTHER ->
                    new Recipe(AccountRole.INVENTORY_LOSS, AccountRole.INVENTORY, SourceDocType.STOCK_ADJUSTMENT);
            case OPENING_BALANCE, CUSTOMER_RETURN ->
                    throw new IllegalArgumentException(reason + " is not valid on an ADJUSTMENT_OUT");
        };
    }
}
