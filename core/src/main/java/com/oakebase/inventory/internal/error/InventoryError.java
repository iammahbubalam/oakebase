package com.oakebase.inventory.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file. Not published in {@code api} — other modules
 * call the query interfaces, which return {@code Optional}/{@code BigDecimal}; only HTTP clients
 * see these codes.
 *
 * <p>Plan 09 listed {@code NEGATIVE_STOCK_DENIED} as a code distinct from
 * {@code INSUFFICIENT_STOCK} and this file collapsed the two, because at that point nothing wrote
 * {@code quantity_reserved} and "available" could not differ from "on hand". Plan 11 made the two
 * genuinely differ, and the pair stays collapsed deliberately: both conditions are still a caller
 * asking for stock it cannot have, and {@code INSUFFICIENT_STOCK}'s details payload
 * ({@code onHand}/{@code reserved}/{@code available}/{@code requested}) is what tells them apart —
 * a detail key, not a second code. Recorded in {@code docs/core/PROGRESS.md}'s decision log.
 */
public enum InventoryError implements ErrorCode {

    MOVEMENT_INVALID_TYPE_FOR_ENDPOINT("INVENTORY.MOVEMENT_INVALID_TYPE_FOR_ENDPOINT", Problem.VALIDATION,
            "This endpoint does not accept that movement type. StockLedger.post is RECEIPT or ISSUE "
                    + "only; adjustments and transfers have their own endpoints."),
    WAREHOUSE_NOT_FOUND("INVENTORY.WAREHOUSE_NOT_FOUND", Problem.NOT_FOUND,
            "No warehouse exists with that id, or it is outside your scope. Both are reported the "
                    + "same way so the response cannot be used to probe for existence."),
    WAREHOUSE_INACTIVE("INVENTORY.WAREHOUSE_INACTIVE", Problem.CONFLICT,
            "The warehouse does not exist or is archived."),
    PRODUCT_INACTIVE("INVENTORY.PRODUCT_INACTIVE", Problem.CONFLICT,
            "The product does not exist or is archived."),

    INSUFFICIENT_STOCK("INVENTORY.INSUFFICIENT_STOCK", Problem.CONFLICT,
            "There is not enough stock to cover this — the warehouse does not have enough on "
                    + "hand, enough of it is already held by other confirmed orders, or stock held "
                    + "for this order was lost after it was reserved. See the onHand/reserved/"
                    + "available/requested details for the breakdown."),
    SAME_WAREHOUSE_TRANSFER("INVENTORY.SAME_WAREHOUSE_TRANSFER", Problem.VALIDATION,
            "Source and destination warehouse must be different; a transfer to the same warehouse "
                    + "moves nothing."),
    ADJUSTMENT_REASON_INVALID_FOR_DIRECTION("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION",
            Problem.VALIDATION,
            "This reason code does not belong to the direction the quantity's sign implies — for "
                    + "example WASTAGE on a positive quantity, or OPENING_BALANCE on a negative one."),

    BATCH_NOT_FOUND("INVENTORY.BATCH_NOT_FOUND", Problem.NOT_FOUND,
            "No batch exists with that id, or it is outside your scope."),
    BATCH_NO_TAKEN("INVENTORY.BATCH_NO_TAKEN", Problem.CONFLICT,
            "Another batch for this product already uses this batch number."),
    BATCH_REQUIRED("INVENTORY.BATCH_REQUIRED", Problem.VALIDATION,
            "This product is batch-tracked; every movement against it must name a real batch."),
    BATCH_NOT_ACTIVE("INVENTORY.BATCH_NOT_ACTIVE", Problem.CONFLICT,
            "This batch is expired or blocked and cannot be issued from."),
    BATCH_EXPIRED("INVENTORY.BATCH_EXPIRED", Problem.CONFLICT,
            "This batch has expired. EXPIRED is terminal — it cannot be blocked or reactivated."),
    BATCH_ALREADY_ACTIVE("INVENTORY.BATCH_ALREADY_ACTIVE", Problem.CONFLICT,
            "This batch is already active."),

    RESERVATION_NOT_FOUND("INVENTORY.RESERVATION_NOT_FOUND", Problem.NOT_FOUND,
            "No reservation exists with that id, or it is outside your scope."),
    RESERVATION_NOT_ACTIVE("INVENTORY.RESERVATION_NOT_ACTIVE", Problem.CONFLICT,
            "This reservation is no longer active and cannot be consumed or released. A release on "
                    + "an already-released or already-expired reservation is not this error — it "
                    + "is a no-op."),
    RESERVATION_QUANTITY_EXCEEDS_HELD("INVENTORY.RESERVATION_QUANTITY_EXCEEDS_HELD", Problem.VALIDATION,
            "This would consume more than the reservation still holds."),
    RESERVATION_EXPIRES_AT_NOT_FUTURE("INVENTORY.RESERVATION_EXPIRES_AT_NOT_FUTURE", Problem.VALIDATION,
            "expiresAt must be strictly in the future."),
    RESERVATION_ALREADY_HELD("INVENTORY.RESERVATION_ALREADY_HELD", Problem.CONFLICT,
            "There is already an active hold for this order line — a replayed reserve() call, not "
                    + "a new request."),
    RESERVATION_CONCURRENTLY_MODIFIED("INVENTORY.RESERVATION_CONCURRENTLY_MODIFIED", Problem.CONFLICT,
            "Another request changed this reservation at the same moment. Reload it and retry."),
    BATCH_ATTRIBUTES_MISMATCH("INVENTORY.BATCH_ATTRIBUTES_MISMATCH", Problem.CONFLICT,
            "A batch with this number already exists for this product, with a different "
                    + "manufactured/expiry date than the one just supplied.");

    private final String code;
    private final Problem problem;
    private final String description;

    InventoryError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
