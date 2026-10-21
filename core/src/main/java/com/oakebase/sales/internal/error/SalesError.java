package com.oakebase.sales.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/** Everything this module can refuse, in one file. */
public enum SalesError implements ErrorCode {

    SALES_ORDER_NOT_FOUND("SALES.SALES_ORDER_NOT_FOUND", Problem.NOT_FOUND,
            "No sales order exists with that id, or it is outside your scope."),
    CUSTOMER_INACTIVE("SALES.CUSTOMER_INACTIVE", Problem.CONFLICT,
            "The customer does not exist, is archived, or belongs to another organization."),
    CUSTOMER_NOT_FOUND("SALES.CUSTOMER_NOT_FOUND", Problem.NOT_FOUND,
            "No customer exists with that id in this organization."),
    SALES_ORDER_NOT_DRAFT("SALES.SALES_ORDER_NOT_DRAFT", Problem.CONFLICT,
            "This sales order is no longer DRAFT."),
    SALES_ORDER_NOT_CONFIRMED("SALES.SALES_ORDER_NOT_CONFIRMED", Problem.CONFLICT,
            "This sales order is not in a deliverable state (CONFIRMED or PARTIALLY_DELIVERED)."),
    SALES_ORDER_ALREADY_CANCELLED("SALES.SALES_ORDER_ALREADY_CANCELLED", Problem.CONFLICT,
            "This sales order is already cancelled."),
    SALES_ORDER_ALREADY_CLOSED("SALES.SALES_ORDER_ALREADY_CLOSED", Problem.CONFLICT,
            "This sales order is already closed."),
    CANNOT_CANCEL_PARTIALLY_DELIVERED("SALES.CANNOT_CANCEL_PARTIALLY_DELIVERED", Problem.CONFLICT,
            "This sales order already has deliveries against it and cannot be cancelled — close "
                    + "it instead if no more is expected, or correct a delivery with a reversal."),
    CANNOT_CLOSE_NOTHING_DELIVERED("SALES.CANNOT_CLOSE_NOTHING_DELIVERED", Problem.CONFLICT,
            "This sales order has no deliveries against it yet — cancel it instead."),
    CREDIT_LIMIT_EXCEEDED("SALES.CREDIT_LIMIT_EXCEEDED", Problem.CONFLICT,
            "Confirming this order would take the customer's outstanding receivable past their "
                    + "configured credit limit."),
    OVER_DELIVERY("SALES.OVER_DELIVERY", Problem.CONFLICT,
            "This delivery would take a line's total delivered quantity above what was ordered."),
    SALES_ORDER_LINE_NOT_FOUND("SALES.SALES_ORDER_LINE_NOT_FOUND", Problem.NOT_FOUND,
            "No line with that id exists on this sales order."),
    DELIVERY_NOT_FOUND("SALES.DELIVERY_NOT_FOUND", Problem.NOT_FOUND,
            "No delivery exists with that id, or it is outside your scope."),
    DELIVERY_LINE_NOT_FOUND("SALES.DELIVERY_LINE_NOT_FOUND", Problem.NOT_FOUND,
            "No line with that id exists on this delivery."),
    DELIVERY_ALREADY_REVERSED("SALES.DELIVERY_ALREADY_REVERSED", Problem.CONFLICT,
            "This delivery has already been reversed."),
    CANNOT_REVERSE_A_REVERSAL("SALES.CANNOT_REVERSE_A_REVERSAL", Problem.CONFLICT,
            "This delivery is itself a reversal and cannot be reversed."),
    DELIVERY_ALREADY_INVOICED("SALES.DELIVERY_ALREADY_INVOICED", Problem.CONFLICT,
            "At least one line of this delivery has already been billed on a sales invoice — "
                    + "reversing it now would leave COGS and accounts receivable dangling for goods "
                    + "that no longer exist. There is no invoice correction path yet (credit notes are "
                    + "deferred); correct the ledger with a manual adjusting journal entry."),
    DELIVERY_RESERVATION_INSUFFICIENT("SALES.DELIVERY_RESERVATION_INSUFFICIENT", Problem.CONFLICT,
            "This order line does not have enough actively reserved stock to cover the requested "
                    + "delivery quantity."),
    SALES_INVOICE_NOT_FOUND("SALES.SALES_INVOICE_NOT_FOUND", Problem.NOT_FOUND,
            "No sales invoice exists with that id, or it is outside your scope."),
    INVOICE_EXCEEDS_DELIVERY("SALES.INVOICE_EXCEEDS_DELIVERY", Problem.CONFLICT,
            "This invoice line bills more than its delivery line still has unbilled."),
    DELIVERY_LINE_NOT_INVOICEABLE("SALES.DELIVERY_LINE_NOT_INVOICEABLE", Problem.CONFLICT,
            "This delivery line cannot be billed — its delivery has been reversed, or is itself a "
                    + "reversal, so the goods it represents either came back or never actually left."),
    CUSTOMER_RECEIPT_NOT_FOUND("SALES.CUSTOMER_RECEIPT_NOT_FOUND", Problem.NOT_FOUND,
            "No customer receipt exists with that id, or it is outside your scope."),
    PAID_DOCUMENT_NOT_FOUND("SALES.PAID_DOCUMENT_NOT_FOUND", Problem.NOT_FOUND,
            "No payable document exists with that id for this customer, or it is outside your scope."),
    PAID_DOCUMENT_NOT_PAYABLE("SALES.PAID_DOCUMENT_NOT_PAYABLE", Problem.CONFLICT,
            "This customer's document has a total of zero, so there is nothing on it to pay."),
    RECEIPT_ALLOCATION_AMBIGUOUS("SALES.RECEIPT_ALLOCATION_AMBIGUOUS", Problem.VALIDATION,
            "A receipt names the one document it pays (paidDocumentType and paidDocumentId, both) or a list of allocations, "
                    + "not both and not half of the pair. Send neither to record money received ahead of any invoice."),
    RECEIPT_ALLOCATIONS_EXCEED_AMOUNT("SALES.RECEIPT_ALLOCATIONS_EXCEED_AMOUNT", Problem.UNPROCESSABLE,
            "The allocations add up to more than the receipt carries - or, applying a receipt later, to more than it still has "
                    + "unallocated. Nothing was matched."),
    RECEIPT_ALLOCATION_NOT_FOUND("SALES.RECEIPT_ALLOCATION_NOT_FOUND", Problem.NOT_FOUND,
            "That receipt has no such match in force - it never had one with that id, or it was already undone."),
    RECURRING_ORDER_TEMPLATE_NOT_FOUND("SALES.RECURRING_ORDER_TEMPLATE_NOT_FOUND", Problem.NOT_FOUND,
            "No recurring order template exists with that id, or it is outside your scope."),
    RECURRING_ORDER_TEMPLATE_ARCHIVED("SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED", Problem.CONFLICT,
            "This recurring order template is archived and can no longer be edited or reused — "
                    + "create a new one instead."),
    RECURRING_ORDER_TEMPLATE_NOT_ACTIVE("SALES.RECURRING_ORDER_TEMPLATE_NOT_ACTIVE", Problem.CONFLICT,
            "This recurring order template is not ACTIVE, so it cannot be paused."),
    RECURRING_ORDER_TEMPLATE_NOT_PAUSED("SALES.RECURRING_ORDER_TEMPLATE_NOT_PAUSED", Problem.CONFLICT,
            "This recurring order template is not PAUSED, so it cannot be resumed."),
    DELIVERY_DATE_INVALID("SALES.DELIVERY_DATE_INVALID", Problem.UNPROCESSABLE,
            "The delivery day cannot be before the day the order is taken, and cannot be more than a year after it. "
                    + "Check the day; a typo in the year is the usual cause."),
    TEMPLATE_SCHEDULE_INVALID("SALES.TEMPLATE_SCHEDULE_INVALID", Problem.VALIDATION,
            "A delivery template needs at least one slot; each slot names exactly the day its kind "
                    + "needs (WEEKDAY 1-7, MONTH_DAY 1-31, DATE a date, DAILY none); every-N-weeks is "
                    + "1-52 and the end date is not before the start date."),
    CUSTOMER_PRICE_EXISTS("SALES.CUSTOMER_PRICE_EXISTS", Problem.CONFLICT,
            "This customer already has a price for that product and unit from exactly that moment. "
                    + "Prices are history and never edited — set the corrected price from a later moment."),
    RECURRING_ORDER_TEMPLATE_EXISTS("SALES.RECURRING_ORDER_TEMPLATE_EXISTS", Problem.CONFLICT,
            "This customer already has a delivery template — edit it, or archive it first."),
    RECURRING_ORDER_TEMPLATE_NOT_DUE("SALES.RECURRING_ORDER_TEMPLATE_NOT_DUE", Problem.CONFLICT,
            "This delivery template has nothing due on that date (or is not ACTIVE), so there is no "
                    + "draft to prepare for it."),
    QUICK_SALE_PAYMENT_METHOD_REQUIRED("SALES.QUICK_SALE_PAYMENT_METHOD_REQUIRED", Problem.VALIDATION,
            "paymentMethod is required when amountPaidNow is given and positive."),
    UOM_INACTIVE("SALES.UOM_INACTIVE", Problem.CONFLICT,
            "The unit of measure does not exist or is archived."),
    PRICE_REQUIRED("SALES.PRICE_REQUIRED", Problem.VALIDATION,
            "No price was given for a line, and neither the customer nor the catalog has one to fill in."),
    QUANTITY_BELOW_BASE_UNIT_PRECISION("SALES.QUANTITY_BELOW_BASE_UNIT_PRECISION", Problem.VALIDATION,
            "The quantity rounds to zero when converted into the product's base unit."),
    QUICK_SALE_CUSTOMER_REQUIRED("SALES.QUICK_SALE_CUSTOMER_REQUIRED", Problem.VALIDATION,
            "A quick sale names its buyer by customerId or by newCustomer — exactly one of the two."),
    QUICK_SALE_NOTHING_TO_PAY("SALES.QUICK_SALE_NOTHING_TO_PAY", Problem.VALIDATION,
            "amountPaidNow is positive but the sale's invoice totals zero, so there is nothing to pay."),
    LOCATION_INACTIVE("SALES.LOCATION_INACTIVE", Problem.CONFLICT,
            "The location does not exist, is archived, or belongs to another organization."),
    LOCATION_CANNOT_SELL("SALES.LOCATION_CANNOT_SELL", Problem.CONFLICT,
            "This location is not set up to sell, so it cannot take a new order or a quick sale. Switch on "
                    + "\"sells\" for the location - a manager of its parent location or org unit can - or "
                    + "sell from another location. Deliveries, invoices and receipts of an order that already "
                    + "exists are not affected."),
    PRODUCT_INACTIVE("SALES.PRODUCT_INACTIVE", Problem.CONFLICT,
            "The product does not exist, is archived, or belongs to another organization."),
    REQUIRED_ACCOUNT_NOT_CONFIGURED("SALES.REQUIRED_ACCOUNT_NOT_CONFIGURED", Problem.CONFLICT,
            "This organization's chart of accounts has no active account mapped to a role this "
                    + "posting needs. Configure it before posting sales documents.");

    private final String code;
    private final Problem problem;
    private final String description;

    SalesError(String code, Problem problem, String description) {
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
