import { PAYMENT_STATUSES, type PaymentStatusFilter } from "@/domain/payment-status";
import * as z from "zod/mini";
import { dateParam, idParam, searchParam } from "@/lib/url/filter-fields";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import {
  MONEY_SCALE,
  QUANTITY_SCALE,
  compareDecimals,
  formatDecimal,
  lineTotal,
  parseDecimal,
  sumDecimals,
  trimDecimal,
} from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { InvoiceableLine } from "./mappers";

type RecordSalesInvoiceRequest = components["schemas"]["RecordSalesInvoiceRequest"];

/** The URL parameters of the sales invoices list (rule D4). A malformed value reads as "not set". */
export const SALES_INVOICE_FILTERS = {
  q: searchParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  customerId: idParam(),
  from: dateParam(),
  to: dateParam(),
  paymentStatus: z.optional(z.enum(PAYMENT_STATUSES)),
};

export type SalesInvoiceFilters = {
  locationId?: string;
  orgUnitId?: string;
  q?: string;
  customerId?: string;
  from?: string;
  to?: string;
  paymentStatus?: PaymentStatusFilter;
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const PRICE = /^[0-9]+(\.[0-9]{1,4})?$/;

/** One row of the invoice form: what is billed for one delivery line (text, as typed). Empty or 0 = not billed. */
const invoiceLineSchema = z.object({
  deliveryLineId: z.string(),
  quantity: z.string(),
  unitPrice: z.string(),
});

export type InvoiceLineValues = z.infer<typeof invoiceLineSchema>;

/**
 * The invoice form. `delivered` is, per row, the quantity of the delivery line: an invoice cannot bill more
 * than left (the backend's `INVOICE_EXCEEDS_DELIVERY` also counts what earlier invoices billed). A billed row
 * needs a price, and at least one row must be billed.
 */
export function salesInvoiceFormSchema(delivered: readonly string[]) {
  return z
    .object({
      occurredAt: requiredText(50, "Enter when the invoice is dated."),
      memo: optionalText(500),
      lines: z.array(invoiceLineSchema),
    })
    .check((ctx) => {
      let any = false;
      ctx.value.lines.forEach((line, index) => {
        const text = line.quantity.trim();
        if (text === "") return;
        const fail = (field: "quantity" | "unitPrice", message: string) =>
          ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["lines", index, field] });
        if (!QUANTITY.test(text)) return fail("quantity", "Enter a quantity (up to 6 decimals).");
        if (compareDecimals(text, "0", QUANTITY_SCALE) === 0) return;
        const limit = delivered[index] ?? "0";
        if (compareDecimals(text, limit, QUANTITY_SCALE) > 0)
          return fail("quantity", `Only ${trimDecimal(limit)} is still unbilled.`);
        if (!PRICE.test(line.unitPrice.trim()))
          return fail("unitPrice", "Enter the price per unit (up to 4 decimals).");
        any = true;
      });
      if (!any && !ctx.issues.some((issue) => issue.path?.[0] === "lines")) {
        ctx.issues.push({
          code: "custom",
          message: "Bill at least one line.",
          input: ctx.value,
          path: ["lines"],
        });
      }
    });
}

export type SalesInvoiceFormValues = z.infer<ReturnType<typeof salesInvoiceFormSchema>>;

export const SALES_INVOICE_FORM_FIELDS = ["occurredAt", "memo", "lines"] as const;

export const SALES_INVOICE_ERROR_FIELDS: Record<string, FieldErrorRule<SalesInvoiceFormValues>> = {
  ...dateErrorFields<SalesInvoiceFormValues>("occurredAt"),
  "SALES.INVOICE_EXCEEDS_DELIVERY": {
    field: "lines",
    message:
      "A line bills more than the delivery still has unbilled — an earlier invoice may already cover it.",
  },
  "SALES.DELIVERY_ALREADY_INVOICED": { field: "lines", message: "This delivery has already been invoiced." },
  "SALES.DELIVERY_LINE_NOT_INVOICEABLE": {
    field: "lines",
    message: "This delivery was reversed, or is itself a reversal, and cannot be billed.",
  },
};

/** A fresh form: every delivery line at what is still unbilled and the order's price, dated now. */
export function salesInvoiceFormDefaults(
  lines: readonly InvoiceableLine[],
  timeZone: string | null,
): SalesInvoiceFormValues {
  return {
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: lines.map((line) => ({
      deliveryLineId: line.id,
      quantity: trimDecimal(line.quantity),
      unitPrice: trimDecimal(line.unitPrice),
    })),
  };
}

const billed = (line: InvoiceLineValues) =>
  QUANTITY.test(line.quantity.trim()) && compareDecimals(line.quantity.trim(), "0", QUANTITY_SCALE) > 0;

/** What one row bills, exact; `null` when it is not billed or not a number yet. */
export function salesInvoiceLineAmount(line: InvoiceLineValues): string | null {
  return billed(line) && PRICE.test(line.unitPrice.trim())
    ? lineTotal(line.quantity.trim(), line.unitPrice.trim())
    : null;
}

/** The invoice total over the rows being billed (no tax: VAT is deferred). */
export function salesInvoiceFormTotal(lines: readonly InvoiceLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) => salesInvoiceLineAmount(line) ?? []),
    MONEY_SCALE,
  );
}

/**
 * The request: customer and place come from the delivery; only billed rows are sent. A price the user did not change
 * is **not sent**: the backend then bills the order's own quote (3 dozen at 100 is 300.0000), whereas the pre-filled
 * price is the quote per *base* unit, rounded (36 x 8.3333 is 299.9988). A changed price is sent, per base unit.
 */
export function toRecordSalesInvoiceRequest(
  values: SalesInvoiceFormValues,
  delivery: { customerId: string; locationId: string; lines: readonly Pick<InvoiceableLine, "unitPrice">[] },
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordSalesInvoiceRequest> {
  return {
    organizationId,
    locationId: delivery.locationId,
    customerId: delivery.customerId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    // Falls due on the customer's own net days; choosing a payment term (instalments) is a screen of its own.
    paymentTermId: undefined,
    lines: values.lines.flatMap((line, index) => {
      if (!billed(line)) return [];
      const price = formatDecimal(parseDecimal(line.unitPrice.trim(), MONEY_SCALE), MONEY_SCALE);
      const quoted = delivery.lines[index]?.unitPrice;
      const unchanged = quoted !== undefined && compareDecimals(price, quoted, MONEY_SCALE) === 0;
      return [
        {
          deliveryLineId: line.deliveryLineId,
          quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
          ...(unchanged ? {} : { unitPrice: price }),
        },
      ];
    }),
  };
}
