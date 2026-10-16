package com.oakebase.inventory;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.internal.domain.StockPostingPolicy;
import com.oakebase.inventory.internal.domain.StockPostingPolicy.Recipe;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Core plan 26: what an inventory-owned stock movement is worth in the books, as a table - no database, no Spring.
 * The reasons valid in each direction are the same sets the aggregate and the database CHECK enforce; this test fails if
 * the policy and those sets ever disagree.
 */
@DisplayName("stock posting policy")
class StockPostingPolicyTest {

    private static final Set<AdjustmentReason> IN_ONLY = EnumSet.of(AdjustmentReason.OPENING_BALANCE, AdjustmentReason.CUSTOMER_RETURN);
    private static final Set<AdjustmentReason> EITHER = EnumSet.of(AdjustmentReason.RECOUNT, AdjustmentReason.OTHER);

    @Test
    @DisplayName("an opening balance debits Inventory and credits Opening Balance Equity")
    void openingBalance() {
        Recipe recipe = StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_IN, AdjustmentReason.OPENING_BALANCE).orElseThrow();
        assertThat(recipe.debit()).isEqualTo(AccountRole.INVENTORY);
        assertThat(recipe.credit()).isEqualTo(AccountRole.OPENING_BALANCE_EQUITY);
        assertThat(recipe.sourceDocType()).as("its own type, so the back-dating window can exempt it").isEqualTo(SourceDocType.OPENING_STOCK);
    }

    @ParameterizedTest
    @EnumSource(value = AdjustmentReason.class, names = {"CUSTOMER_RETURN", "RECOUNT", "OTHER"})
    @DisplayName("any other stock found debits Inventory and credits Inventory Gain")
    void gain(AdjustmentReason reason) {
        Recipe recipe = StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_IN, reason).orElseThrow();
        assertThat(recipe.debit()).isEqualTo(AccountRole.INVENTORY);
        assertThat(recipe.credit()).isEqualTo(AccountRole.INVENTORY_GAIN);
    }

    @ParameterizedTest
    @EnumSource(value = AdjustmentReason.class, names = {"WASTAGE", "DAMAGE", "PROCESS_LOSS", "EXPIRY", "THEFT", "RECOUNT", "OTHER"})
    @DisplayName("stock lost debits Inventory Loss and credits Inventory")
    void loss(AdjustmentReason reason) {
        Recipe recipe = StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_OUT, reason).orElseThrow();
        assertThat(recipe.debit()).isEqualTo(AccountRole.INVENTORY_LOSS);
        assertThat(recipe.credit()).isEqualTo(AccountRole.INVENTORY);
        assertThat(recipe.sourceDocType()).isEqualTo(SourceDocType.STOCK_ADJUSTMENT);
    }

    @Test
    @DisplayName("stock lost in transit is the same loss under its own source type, so statements can tell them apart")
    void transitLoss() {
        Recipe recipe = StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_OUT, AdjustmentReason.TRANSIT_LOSS).orElseThrow();
        assertThat(recipe.debit()).isEqualTo(AccountRole.INVENTORY_LOSS);
        assertThat(recipe.credit()).isEqualTo(AccountRole.INVENTORY);
        assertThat(recipe.sourceDocType()).isEqualTo(SourceDocType.TRANSIT_LOSS);
    }

    @ParameterizedTest
    @EnumSource(value = MovementType.class, names = {"RECEIPT", "ISSUE", "TRANSFER_IN", "TRANSFER_OUT"})
    @DisplayName("movements another module posts, or that need no entry, have no recipe here")
    void notOurs(MovementType type) {
        assertThat(StockPostingPolicy.recipeFor(type, null)).isEmpty();
    }

    @Test
    @DisplayName("every reason the aggregate allows in a direction has a recipe, and none it forbids does")
    void agreesWithTheAggregate() {
        for (AdjustmentReason reason : AdjustmentReason.values()) {
            boolean validIn = IN_ONLY.contains(reason) || EITHER.contains(reason);
            boolean validOut = !IN_ONLY.contains(reason);
            if (validIn) {
                assertThat(StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_IN, reason)).as("IN " + reason).isPresent();
            } else {
                assertThatThrownBy(() -> StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_IN, reason))
                        .as("IN " + reason).isInstanceOf(IllegalArgumentException.class);
            }
            if (validOut) {
                assertThat(StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_OUT, reason)).as("OUT " + reason).isPresent();
            } else {
                assertThatThrownBy(() -> StockPostingPolicy.recipeFor(MovementType.ADJUSTMENT_OUT, reason))
                        .as("OUT " + reason).isInstanceOf(IllegalArgumentException.class);
            }
        }
    }
}
