import { describe, expect, it } from "vitest";
import { JOURNAL_ERROR_FIELDS, REVERSE_ERROR_FIELDS } from "./accounting/journal/schemas";
import { ADJUSTMENT_ERROR_FIELDS } from "./inventory/adjustments/schemas";
import {
  DISPATCH_ERROR_FIELDS,
  RECEIVE_ERROR_FIELDS as TRANSFER_RECEIVE,
  TRANSFER_ERROR_FIELDS,
} from "./inventory/transfers/schemas";
import { DIRECT_PURCHASE_ERROR_FIELDS } from "./purchasing/direct/schemas";
import { INVOICE_ERROR_FIELDS } from "./purchasing/invoices/schemas";
import { PO_ERROR_FIELDS } from "./purchasing/orders/schemas";
import { PAYMENT_ERROR_FIELDS } from "./purchasing/payments/schemas";
import { RECEIVE_ERROR_FIELDS as GOODS_RECEIVE } from "./purchasing/receipts/schemas";
import { DELIVER_ERROR_FIELDS } from "./sales/deliveries/schemas";
import { SALES_INVOICE_ERROR_FIELDS } from "./sales/invoices/schemas";
import { SALES_ORDER_ERROR_FIELDS } from "./sales/orders/schemas";
import { QUICK_SALE_ERROR_FIELDS } from "./sales/quick-sale/schemas";
import { CUSTOMER_RECEIPT_ERROR_FIELDS } from "./sales/receipts/schemas";

/**
 * Every form that records something on a business date (`occurredAt`) must show the four date refusals on that field (threads B-004,
 * B-005) — else the person sees a generic banner for a typo in the year. This list is the forms; a new one is added here.
 */
const FORMS = {
  "stock adjustment": ADJUSTMENT_ERROR_FIELDS,
  "transfer (open)": TRANSFER_ERROR_FIELDS,
  "transfer (dispatch)": DISPATCH_ERROR_FIELDS,
  "transfer (receive)": TRANSFER_RECEIVE,
  "journal entry": JOURNAL_ERROR_FIELDS,
  "journal reversal": REVERSE_ERROR_FIELDS,
  "sales order": SALES_ORDER_ERROR_FIELDS,
  "quick sale": QUICK_SALE_ERROR_FIELDS,
  delivery: DELIVER_ERROR_FIELDS,
  "sales invoice": SALES_INVOICE_ERROR_FIELDS,
  "customer receipt": CUSTOMER_RECEIPT_ERROR_FIELDS,
  "purchase order": PO_ERROR_FIELDS,
  "goods receipt": GOODS_RECEIVE,
  "direct purchase": DIRECT_PURCHASE_ERROR_FIELDS,
  "supplier invoice": INVOICE_ERROR_FIELDS,
  "supplier payment": PAYMENT_ERROR_FIELDS,
} as const;

const CODES = [
  "COMMON.DATE_TOO_FAR_AHEAD",
  "COMMON.DATE_TOO_FAR_BACK",
  "ACCOUNTING.PERIOD_CLOSED",
  "ACCOUNTING.NO_PERIOD_FOR_DATE",
];

describe("business-date refusals", () => {
  it.each(Object.entries(FORMS))("%s shows all four on its date field", (_name, table) => {
    for (const code of CODES)
      expect((table as Record<string, { field: string }>)[code]?.field).toBe("occurredAt");
  });
});
