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
    LOCATION_NOT_FOUND("INVENTORY.LOCATION_NOT_FOUND", Problem.NOT_FOUND,
            "No location exists with that id, or it is outside your scope. Both are reported the "
                    + "same way so the response cannot be used to probe for existence."),
    LOCATION_INACTIVE("INVENTORY.LOCATION_INACTIVE", Problem.CONFLICT,
            "The location does not exist, is archived, or is the system transit location, which holds stock only between a dispatch and its receiving."),
    LOCATION_CANNOT_HOLD_STOCK("INVENTORY.LOCATION_CANNOT_HOLD_STOCK", Problem.CONFLICT,
            "This location is not set up to hold stock, so stock cannot arrive there (a receipt, a "
                    + "positive adjustment or a transfer's destination). Switch on \"holds stock\" for the "
                    + "location - a manager of its parent location or org unit can - or choose another "
                    + "location. Stock can always leave a location, whatever its switches say."),
    PRODUCT_INACTIVE("INVENTORY.PRODUCT_INACTIVE", Problem.CONFLICT,
            "The product does not exist or is archived."),

    INSUFFICIENT_STOCK("INVENTORY.INSUFFICIENT_STOCK", Problem.CONFLICT,
            "There is not enough stock to cover this — the location does not have enough on "
                    + "hand, enough of it is already held by other confirmed orders, or stock held "
                    + "for this order was lost after it was reserved. See the onHand/reserved/"
                    + "available/requested details for the breakdown."),
    SAME_LOCATION_TRANSFER("INVENTORY.SAME_LOCATION_TRANSFER", Problem.VALIDATION,
            "Source and destination must be different; a transfer to the same location "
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
                    + "manufactured/expiry date than the one just supplied."),

    COUNT_NOT_FOUND("INVENTORY.COUNT_NOT_FOUND", Problem.NOT_FOUND,
            "No stock count exists with that id, or it is outside your scope. Both are reported the same way so the "
                    + "response cannot be used to probe for existence."),
    COUNT_NOT_DRAFT("INVENTORY.COUNT_NOT_DRAFT", Problem.CONFLICT,
            "This stock count is already posted or cancelled, so it can no longer be changed, posted or cancelled."),
    COUNT_EMPTY("INVENTORY.COUNT_EMPTY", Problem.UNPROCESSABLE,
            "No line of this count has a counted quantity yet. Enter what was counted (0 if there is none) before posting."),
    COUNT_UNIT_COST_REQUIRED("INVENTORY.COUNT_UNIT_COST_REQUIRED", Problem.UNPROCESSABLE,
            "More was found than the books hold, and the item has no average cost yet. Give the line a unit cost."),
    COUNT_LINE_INVALID("INVENTORY.COUNT_LINE_INVALID", Problem.UNPROCESSABLE,
            "A count line is not valid: the same product and batch appears twice, the counted quantity or cost is negative, "
                    + "or the reason is not one a count can give."),
    TRANSFER_NOT_FOUND("INVENTORY.TRANSFER_NOT_FOUND", Problem.NOT_FOUND,
            "No stock transfer exists with that id, or it is outside your scope. Both are reported the "
                    + "same way so the response cannot be used to probe for existence."),
    TRANSFER_NOT_REQUESTED("INVENTORY.TRANSFER_NOT_REQUESTED", Problem.CONFLICT,
            "This transfer is no longer only a request, so it can no longer be dispatched, rejected or "
                    + "cancelled."),
    TRANSFER_NOT_DISPATCHED("INVENTORY.TRANSFER_NOT_DISPATCHED", Problem.CONFLICT,
            "This transfer has not been dispatched, or has already been received, so there is nothing "
                    + "to receive."),
    TRANSFER_LINE_NOT_FOUND("INVENTORY.TRANSFER_LINE_NOT_FOUND", Problem.VALIDATION,
            "A dispatch or receipt line names a line number this transfer does not have."),
    TRANSFER_OVER_DISPATCH("INVENTORY.TRANSFER_OVER_DISPATCH", Problem.CONFLICT,
            "A dispatch sends more of a requested line than was asked for."),
    TRANSFER_OVER_RECEIPT("INVENTORY.TRANSFER_OVER_RECEIPT", Problem.CONFLICT,
            "A receipt confirms more of a line than was dispatched."),
    TRANSFER_DATE_ORDER("INVENTORY.TRANSFER_DATE_ORDER", Problem.VALIDATION,
            "A transfer cannot be dispatched before it was requested, nor received before it was dispatched."),
    TRANSFER_RECEIPT_MISMATCH("INVENTORY.TRANSFER_RECEIPT_MISMATCH", Problem.VALIDATION,
            "A receipt that lists lines must list every dispatched line exactly once. Omit the lines "
                    + "to receive everything in full."),
    TRANSIT_UNAVAILABLE("INVENTORY.TRANSIT_UNAVAILABLE", Problem.CONFLICT,
            "This organization has no system in-transit location, so stock cannot be dispatched. It is "
                    + "created with every organization; one made by hand needs it added.");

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
