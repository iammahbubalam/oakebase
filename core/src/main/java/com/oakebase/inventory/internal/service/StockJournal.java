package com.oakebase.inventory.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.catalog.api.query.ProductQuery;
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
 * <p>Three jobs and no more: ask {@link StockPostingPolicy} what a movement is worth in the books, ask
 * {@link AccountDetermination} which account each role means <em>for that movement</em>, and hand {@link PostingService}
 * <strong>one</strong> balanced entry. Which signs and which source document are decided elsewhere; this class only assembles.
 *
 * <p><strong>Account determination (core plan 43, X1c).</strong> The organization's posting rules may send a loss to a
 * different account by reason (theft or expiry), by product category, by place or by the org unit that answered for it; the
 * situation of each movement is its place, the document's org unit, its reason and its product's category. With no rule the
 * answer is the account mapped to the role, so the journals are exactly what they were before (the golden test
 * {@code StockPostingGoldenIT} holds that). The rule that chose an account is stamped on the line.
 *
 * <p>Takes a <em>list</em> of movements and writes one entry, with the amounts of equal postings summed - a single
 * adjustment passes a list of one, and a stock-count document or a bulk opening-stock import passes many without writing
 * new posting code or taking the fiscal-period lock once per line.
 *
 * <p>The amount of each line is the movement's database-computed {@code total_cost}, read back after the flush: the
 * ledger and the books cannot differ by a rounding done twice.
 */
@Component
class StockJournal {

    private final PostingService posting;
    private final AccountDetermination determination;
    private final ProductQuery products;

    StockJournal(PostingService posting, AccountDetermination determination, ProductQuery products) {
        this.posting = posting;
        this.determination = determination;
        this.products = products;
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
        List<StockMovement> owned = new ArrayList<>();
        for (StockMovement movement : movements) {
            if (StockPostingPolicy.recipeFor(movement.getMovementType(), movement.getReasonCode()).isPresent()) {
                owned.add(movement);
            }
        }
        if (owned.isEmpty()) {
            return;
        }
        UUID organizationId = chargeTo.organizationId();
        StockMovement first = owned.getFirst();
        Instant occurredAt = first.getOccurredAt();
        UUID sourceDocId = first.getSourceDocId();
        // The org unit the entry is stamped with is the one the rules are asked about (rule 19), never a fresh lookup.
        UUID orgUnit = orgUnitStamp != null ? orgUnitStamp : chargeTo.effectiveOrgUnitId();
        Map<UUID, UUID> categories = products.categoriesOf(owned.stream().map(StockMovement::getProductId).distinct().toList());

        // One pair of lines per distinct (recipe, debit account, credit account): equal postings are summed. With no rules
        // that is one pair per recipe, as it always was.
        Map<Posting, BigDecimal> totals = new LinkedHashMap<>();
        Map<Choice, Determination> chosen = new LinkedHashMap<>();
        for (StockMovement movement : owned) {
            Recipe recipe = StockPostingPolicy.recipeFor(movement.getMovementType(), movement.getReasonCode()).orElseThrow();
            PostingContext situation = new PostingContext(chargeTo.id(), orgUnit, categories.get(movement.getProductId()),
                    null, movement.getReasonCode().name());
            Determination debit = chosen.computeIfAbsent(new Choice(recipe.debit(), situation),
                    c -> determination.resolve(organizationId, c.role(), c.situation()));
            Determination credit = chosen.computeIfAbsent(new Choice(recipe.credit(), situation),
                    c -> determination.resolve(organizationId, c.role(), c.situation()));
            totals.merge(new Posting(recipe, debit, credit), movement.getTotalCost().abs(), BigDecimal::add);
        }
        totals.values().removeIf(amount -> amount.signum() == 0);
        if (totals.isEmpty()) {
            posting.requireOpenPeriod(organizationId, occurredAt);
            return;
        }

        List<JournalLineCommand> lines = new ArrayList<>();
        for (Map.Entry<Posting, BigDecimal> total : totals.entrySet()) {
            Posting entry = total.getKey();
            lines.add(line(entry.debit(), total.getValue(), BigDecimal.ZERO, describe(entry.recipe())));
            lines.add(line(entry.credit(), BigDecimal.ZERO, total.getValue(), describe(entry.recipe())));
        }
        Recipe sourceRecipe = totals.keySet().iterator().next().recipe();
        posting.post(new JournalCommand(organizationId, chargeTo.id(), orgUnit, occurredAt,
                sourceRecipe.sourceDocType(), sourceDocId, describe(sourceRecipe), lines));
    }

    /** A role asked about in a situation - asked once per distinct pair within a call, however many movements share it. */
    private record Choice(AccountRole role, PostingContext situation) {
    }

    /** What one group of movements posts: its recipe and the two accounts the rules chose, so equal postings are summed. */
    private record Posting(Recipe recipe, Determination debit, Determination credit) {
    }

    private static JournalLineCommand line(Determination account, BigDecimal debit, BigDecimal credit, String description) {
        return new JournalLineCommand(account.accountId(), debit, credit, null, null, null, null, description,
                account.ruleId());
    }

    private static String describe(Recipe recipe) {
        return SourceDocType.TRANSIT_LOSS.equals(recipe.sourceDocType()) ? "Stock lost in transit" : "Stock adjustment";
    }
}
