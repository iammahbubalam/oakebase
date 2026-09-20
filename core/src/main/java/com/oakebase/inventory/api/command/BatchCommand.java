package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.view.BatchView;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Plan 09's own named gap: {@code purchasing} receiving a batch-tracked product needs a way to
 * create a batch, and {@code BatchQuery} is read-only. Plan 12 is that real caller.
 *
 * <p>Deliberately does not check authorization — same contract as {@link StockLedger#post}: a
 * published {@code api} method is a module-to-module contract, called on behalf of a caller that
 * has already authorized its own action. The obvious alternative implementation — delegating to
 * the internal {@code BatchService.create}, which requires {@code INVENTORY.ADJUST} — was proven
 * during plan 12's design review to 403 a receiving clerk who correctly holds only
 * {@code PURCHASING.RECEIVE} and has never heard of {@code inventory}'s own permissions.
 */
public interface BatchCommand {

    /**
     * Idempotent on {@code (productId, batchNo)} via {@code INSERT ... ON CONFLICT DO NOTHING},
     * not a read-then-insert — proven during plan 12's design review to otherwise lose an entire
     * caller transaction (a whole goods receipt) to a duplicate-key error when two concurrent
     * callers name the same batch.
     *
     * <p>{@code expiresOn}, if {@code null}, is derived from {@code manufacturedOn} plus the
     * product's own {@code shelfLifeDays} (published by {@code ProductQuery}, and guaranteed
     * present for a batch-tracked product by {@code catalog}'s own
     * {@code product_shelf_life_required_if_tracked} CHECK) — left undeduced, a batch would sort
     * last in every FEFO comparison for having no expiry at all, the opposite of what a real
     * caller wants. Left {@code null} if {@code manufacturedOn} is also absent — there is nothing
     * to derive from.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.BATCH_ATTRIBUTES_MISMATCH} if a batch by this name already exists
     *         for this product with a <em>different</em> {@code manufacturedOn}/{@code expiresOn}
     *         — refused, not silently discarded, per the design review's finding that a second
     *         caller's different expiry vanishing unnoticed is a real, live bug, not a corner case
     */
    BatchView createIfAbsent(UUID productId, String batchNo, LocalDate manufacturedOn, LocalDate expiresOn);
}
