package com.oakebase.inventory.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.inventory.internal.domain.StockPostingPolicy;
import com.oakebase.inventory.internal.domain.StockPostingPolicy.Recipe;
import com.oakebase.organization.api.view.LocationView;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Posts the stock movements {@code inventory} owns to the general ledger (core plan 26) - in the caller's transaction,
 * so a movement and its journal entry commit together or not at all (rule 2).
 *
 * <p>Three jobs and no more: ask {@link StockPostingPolicy} what a movement is worth in the books, resolve the account
 * roles it names through {@link LedgerQuery}, and hand {@link PostingService} <strong>one</strong> balanced entry. Which
 * accounts, which signs and which source document are decided elsewhere; this class only assembles.
 *
 * <p>Takes a <em>list</em> of movements and writes one entry, with the amounts of equal recipes summed - a single
 * adjustment passes a list of one, and a stock-count document or a bulk opening-stock import passes many without writing
 * new posting code or taking the fiscal-period lock once per line.
 *
 * <p>The amount of each line is the movement's database-computed {@code total_cost}, read back after the flush: the
 * ledger and the books cannot differ by a rounding done twice.
 */
@Component
class StockJournal {

    private final PostingService posting;
    private final LedgerQuery ledger;

    StockJournal(PostingService posting, LedgerQuery ledger) {
        this.posting = posting;
        this.ledger = ledger;
    }

    /**
     * Posts one entry for movements saved and flushed in this transaction. Movements this module does not own (no
     * recipe) are ignored. All movements share the entry's place and date, so they must come from one command.
     *
     * <p>Nothing is posted when the total value is zero - an all-zero entry is refused by accounting and there is
     * nothing to move - but the fiscal calendar is still checked, so a closed period refuses a zero-value adjustment
     * exactly as it refuses any other (test 8).
     *
     * @param chargeTo the location the entry is tagged with: the movement's own location, except for the in-transit
     *                 write-off, whose movement sits at the system transit location accounting refuses as a tag
     */
    void post(List<StockMovement> movements, LocationView chargeTo) {
        post(movements, chargeTo, null);
    }

    /** The fiscal calendar's answer for a date, for a command that wrote nothing worth posting but must still respect a closed period. */
    void requireOpenPeriod(UUID organizationId, Instant occurredAt) {
        posting.requireOpenPeriod(organizationId, occurredAt);
    }

    /**
     * As {@link #post(List, LocationView)}, with the org unit the <em>document</em> was stamped with when it was opened
     * (rule 19) instead of whoever answers for the place now - a count opened before a reorganization keeps its unit.
     *
     * @param orgUnitStamp the document's stamp, or {@code null} for the place's current unit
     */
    void post(List<StockMovement> movements, LocationView chargeTo, @Nullable UUID orgUnitStamp) {
        Map<Recipe, BigDecimal> totals = new LinkedHashMap<>();
        StockMovement first = null;
        for (StockMovement movement : movements) {
            var recipe = StockPostingPolicy.recipeFor(movement.getMovementType(), movement.getReasonCode());
            if (recipe.isEmpty()) {
                continue;
            }
            first = first == null ? movement : first;
            totals.merge(recipe.get(), movement.getTotalCost().abs(), BigDecimal::add);
        }
        if (first == null) {
            return;
        }
        UUID organizationId = chargeTo.organizationId();
        Instant occurredAt = first.getOccurredAt();
        UUID sourceDocId = first.getSourceDocId();
        totals.values().removeIf(amount -> amount.signum() == 0);
        if (totals.isEmpty()) {
            posting.requireOpenPeriod(organizationId, occurredAt);
            return;
        }

        List<JournalLineCommand> lines = new ArrayList<>();
        for (Map.Entry<Recipe, BigDecimal> total : totals.entrySet()) {
            Recipe recipe = total.getKey();
            lines.add(line(ledger.requireAccountFor(organizationId, recipe.debit()), total.getValue(), BigDecimal.ZERO,
                    describe(recipe)));
            lines.add(line(ledger.requireAccountFor(organizationId, recipe.credit()), BigDecimal.ZERO, total.getValue(),
                    describe(recipe)));
        }
        Recipe sourceRecipe = totals.keySet().iterator().next();
        posting.post(new JournalCommand(organizationId, chargeTo.id(), orgUnitStamp != null ? orgUnitStamp : chargeTo.effectiveOrgUnitId(), occurredAt,
                sourceRecipe.sourceDocType(), sourceDocId, describe(sourceRecipe), lines));
    }

    private static JournalLineCommand line(UUID accountId, BigDecimal debit, BigDecimal credit, String description) {
        return new JournalLineCommand(accountId, debit, credit, null, null, null, null, description);
    }

    private static String describe(Recipe recipe) {
        return SourceDocType.TRANSIT_LOSS.equals(recipe.sourceDocType()) ? "Stock lost in transit" : "Stock adjustment";
    }
}
