package com.oakebase.purchasing.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/** Everything this module can refuse, in one file. */
public enum PurchasingError implements ErrorCode {

    PURCHASE_ORDER_NOT_FOUND("PURCHASING.PURCHASE_ORDER_NOT_FOUND", Problem.NOT_FOUND,
            "No purchase order exists with that id, or it is outside your scope."),
    SUPPLIER_INACTIVE("PURCHASING.SUPPLIER_INACTIVE", Problem.CONFLICT,
            "The supplier does not exist, is archived, or belongs to another organization."),
    PURCHASE_ORDER_NOT_DRAFT("PURCHASING.PURCHASE_ORDER_NOT_DRAFT", Problem.CONFLICT,
            "This purchase order is no longer DRAFT."),
    PURCHASE_ORDER_NOT_APPROVED("PURCHASING.PURCHASE_ORDER_NOT_APPROVED", Problem.CONFLICT,
            "This purchase order is not in a receivable state (APPROVED or PARTIALLY_RECEIVED)."),
    PURCHASE_ORDER_ALREADY_CANCELLED("PURCHASING.PURCHASE_ORDER_ALREADY_CANCELLED", Problem.CONFLICT,
            "This purchase order is already cancelled."),
    PURCHASE_ORDER_ALREADY_CLOSED("PURCHASING.PURCHASE_ORDER_ALREADY_CLOSED", Problem.CONFLICT,
            "This purchase order is already closed."),
    CANNOT_CANCEL_PARTIALLY_RECEIVED("PURCHASING.CANNOT_CANCEL_PARTIALLY_RECEIVED", Problem.CONFLICT,
            "This purchase order already has receipts against it and cannot be cancelled — close "
                    + "it instead if no more is expected, or correct a receipt with a reversal."),
    CANNOT_CLOSE_NOTHING_RECEIVED("PURCHASING.CANNOT_CLOSE_NOTHING_RECEIVED", Problem.CONFLICT,
            "This purchase order has no receipts against it yet — cancel it instead."),
    OVER_RECEIPT("PURCHASING.OVER_RECEIPT", Problem.CONFLICT,
            "This receipt would take a line's total received quantity above what was ordered."),
    PO_LINE_NOT_FOUND("PURCHASING.PO_LINE_NOT_FOUND", Problem.NOT_FOUND,
            "No line with that id exists on this purchase order."),
    GRN_NOT_FOUND("PURCHASING.GRN_NOT_FOUND", Problem.NOT_FOUND,
            "No goods receipt exists with that id, or it is outside your scope."),
    GRN_LINE_NOT_FOUND("PURCHASING.GRN_LINE_NOT_FOUND", Problem.NOT_FOUND,
            "No line with that id exists on this goods receipt."),
    GOODS_RECEIPT_ALREADY_REVERSED("PURCHASING.GOODS_RECEIPT_ALREADY_REVERSED", Problem.CONFLICT,
            "This goods receipt has already been reversed."),
    CANNOT_REVERSE_A_REVERSAL("PURCHASING.CANNOT_REVERSE_A_REVERSAL", Problem.CONFLICT,
            "This goods receipt is itself a reversal and cannot be reversed."),
    GOODS_RECEIPT_ALREADY_INVOICED("PURCHASING.GOODS_RECEIPT_ALREADY_INVOICED", Problem.CONFLICT,
            "At least one line of this goods receipt has already been billed on a supplier invoice — "
                    + "reversing it now would leave GRNI and accounts payable dangling for goods that "
                    + "no longer exist. Correct the invoice first, or use a manual adjusting entry."),
    GRN_LINE_NOT_INVOICEABLE("PURCHASING.GRN_LINE_NOT_INVOICEABLE", Problem.CONFLICT,
            "This goods receipt line cannot be billed — its receipt has been reversed, or is itself a "
                    + "reversal, so the goods it represents went back to the supplier or never arrived."),
    SUPPLIER_INVOICE_NOT_FOUND("PURCHASING.SUPPLIER_INVOICE_NOT_FOUND", Problem.NOT_FOUND,
            "No supplier invoice exists with that id, or it is outside your scope."),
    INVOICE_EXCEEDS_RECEIPT("PURCHASING.INVOICE_EXCEEDS_RECEIPT", Problem.CONFLICT,
            "This invoice line bills more than its goods receipt line still has unbilled."),
    INVOICE_COST_MISMATCH("PURCHASING.INVOICE_COST_MISMATCH", Problem.CONFLICT,
            "This invoice line's unit cost does not match its goods receipt line's own unit cost — "
                    + "GRNI can only clear if the two agree. A genuine price change is a new "
                    + "document (a goods receipt reversal, or a manual adjusting entry), not this."),
    DUPLICATE_SUPPLIER_INVOICE_NO("PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO", Problem.CONFLICT,
            "This supplier already has an invoice recorded under that supplier invoice number."),
    DUE_DATE_AND_TERM_AMBIGUOUS("PURCHASING.DUE_DATE_AND_TERM_AMBIGUOUS", Problem.VALIDATION,
            "An invoice names its due date or a payment term, not both: a term sets the dates of its own instalments."),
    DUE_DATE_UNRESOLVABLE("PURCHASING.DUE_DATE_UNRESOLVABLE", Problem.VALIDATION,
            "No due date was given and this supplier has no payment terms configured to derive one "
                    + "from — supply a due date explicitly."),
    TAX_CODE_INACTIVE("PURCHASING.TAX_CODE_INACTIVE", Problem.CONFLICT,
            "The tax code does not exist or is archived."),
    VAT_REQUIRES_SUPPLIER_BIN("PURCHASING.VAT_REQUIRES_SUPPLIER_BIN", Problem.CONFLICT,
            "This supplier has no BIN on file — its purchases are not VAT-registered, so input VAT "
                    + "cannot be claimed on this invoice. Record the line with no tax code, or add "
                    + "the supplier's BIN first if this was an oversight."),
    PRICE_INCLUSIVE_TAX_NOT_SUPPORTED("PURCHASING.PRICE_INCLUSIVE_TAX_NOT_SUPPORTED", Problem.CONFLICT,
            "A price-inclusive tax code cannot be posted correctly on a supplier invoice yet — use "
                    + "an exclusive tax code, or record VAT via a manual adjusting entry."),
    SUPPLIER_PAYMENT_NOT_FOUND("PURCHASING.SUPPLIER_PAYMENT_NOT_FOUND", Problem.NOT_FOUND,
            "No supplier payment exists with that id, or it is outside your scope."),
    PAYMENT_ALLOCATION_AMBIGUOUS("PURCHASING.PAYMENT_ALLOCATION_AMBIGUOUS", Problem.VALIDATION,
            "A payment names the one document it pays (paidDocumentType and paidDocumentId, both) or a list of allocations, "
                    + "not both and not half of the pair. Send neither to record money paid ahead of any bill."),
    PAYMENT_ALLOCATIONS_EXCEED_AMOUNT("PURCHASING.PAYMENT_ALLOCATIONS_EXCEED_AMOUNT", Problem.UNPROCESSABLE,
            "The allocations add up to more than the payment carries - or, applying a payment later, to more than it still has "
                    + "unallocated. Nothing was matched."),
    PAYMENT_ALLOCATION_NOT_FOUND("PURCHASING.PAYMENT_ALLOCATION_NOT_FOUND", Problem.NOT_FOUND,
            "That payment has no such match in force - it never had one with that id, or it was already undone."),
    DIRECT_PURCHASE_NOT_FOUND("PURCHASING.DIRECT_PURCHASE_NOT_FOUND", Problem.NOT_FOUND,
            "No direct purchase exists with that id, or it is outside your scope."),
    PAID_DOCUMENT_NOT_FOUND("PURCHASING.PAID_DOCUMENT_NOT_FOUND", Problem.NOT_FOUND,
            "No payable document of that type exists with that id for this supplier, or it is "
                    + "outside your scope."),
    LOCATION_INACTIVE("PURCHASING.LOCATION_INACTIVE", Problem.CONFLICT,
            "The receiving location does not exist, is archived, is the system in-transit "
                    + "location, or belongs to another organization."),
    LOCATION_CANNOT_RECEIVE("PURCHASING.LOCATION_CANNOT_RECEIVE", Problem.CONFLICT,
            "This location is not set up to receive goods, so a goods receipt or a direct purchase cannot "
                    + "name it. Switch on \"receives goods\" for the location - a manager of its parent "
                    + "location or org unit can - or receive at another location."),
    LOCATION_NOT_FOUND("PURCHASING.LOCATION_NOT_FOUND", Problem.NOT_FOUND,
            "No location with that id is visible to you."),
    PRODUCT_INACTIVE("PURCHASING.PRODUCT_INACTIVE", Problem.CONFLICT,
            "The product does not exist, is archived, or belongs to another organization."),
    REQUIRED_ACCOUNT_NOT_CONFIGURED("PURCHASING.REQUIRED_ACCOUNT_NOT_CONFIGURED", Problem.CONFLICT,
            "This organization's chart of accounts has no active account mapped to a role this "
                    + "posting needs. Configure it before posting purchasing documents.");

    private final String code;
    private final Problem problem;
    private final String description;

    PurchasingError(String code, Problem problem, String description) {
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
