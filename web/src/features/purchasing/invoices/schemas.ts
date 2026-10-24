import { PAYMENT_STATUSES } from "@/domain/payment-status";
import * as z from "zod/mini";
import { dateParam, idParam, searchParam } from "@/lib/url/filter-fields";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput, todayDateString } from "@/domain/datetime";
import type { components } from "@/generated/schema";
import type { InvoiceableLine } from "./mappers";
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

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const INVOICE_FILTERS = {
  q: searchParam(),
  supplierId: idParam(),
  from: dateParam(),
  to: dateParam(),
  paymentStatus: z.optional(z.enum(PAYMENT_STATUSES)),
};

type RecordSupplierInvoiceRequest = components["schemas"]["RecordSupplierInvoiceRequest"];

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;

/** One row of the invoice form: what the supplier bills for one goods receipt line (text, as typed). */
const invoiceLineSchema = z.object({
  goodsReceiptLineId: z.string(),
  /** Empty or 0 means "this line is not on the invoice" — the row is not sent. */
  quantity: z.string(),
  unitCost: z
    .string()
    .check(
      z.refine(
        (v) => COST.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) >= 0,
        "Enter the cost per unit (up to 4 decimals).",
      ),
    ),
});

export type InvoiceLineValues = z.infer<typeof invoiceLineSchema>;

/**
 * The invoice form. `received` is, per row, the quantity of the receipt line: an invoice cannot bill more
 * than was received (the backend's `INVOICE_EXCEEDS_RECEIPT` also counts what earlier invoices billed).
 * At least one row must be billed, and the due date cannot precede the invoice date.
 */
export function invoiceFormSchema(received: readonly string[]) {
  return z
    .object({
      supplierInvoiceNo: requiredText(100, "Enter the number printed on the supplier's invoice."),
      invoiceDate: requiredText(10, "Enter the invoice date."),
      dueDate: optionalText(10),
      occurredAt: requiredText(50, "Enter when the invoice arrived."),
      memo: optionalText(500),
      lines: z.array(invoiceLineSchema),
    })
    .check((ctx) => {
      let any = false;
      ctx.value.lines.forEach((line, index) => {
        const text = line.quantity.trim();
        if (text === "") return;
        const fail = (message: string) =>
          ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["lines", index, "quantity"] });
        if (!QUANTITY.test(text)) return fail("Enter a quantity (up to 6 decimals).");
        if (compareDecimals(text, "0", QUANTITY_SCALE) === 0) return;
        const limit = received[index] ?? "0";
        if (compareDecimals(text, limit, QUANTITY_SCALE) > 0)
          return fail(`Only ${trimDecimal(limit)} is still unbilled.`);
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
      const { invoiceDate, dueDate } = ctx.value;
      if (dueDate && invoiceDate && dueDate < invoiceDate) {
        ctx.issues.push({
          code: "custom",
          message: "The due date cannot be before the invoice date.",
          input: ctx.value,
          path: ["dueDate"],
        });
      }
    });
}

export type SupplierInvoiceFormValues = z.infer<ReturnType<typeof invoiceFormSchema>>;

export const INVOICE_FORM_FIELDS = [
  "supplierInvoiceNo",
  "invoiceDate",
  "dueDate",
  "occurredAt",
  "memo",
  "lines",
] as const;

export const INVOICE_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierInvoiceFormValues>> = {
  ...dateErrorFields<SupplierInvoiceFormValues>("occurredAt"),
  "PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO": {
    field: "supplierInvoiceNo",
    message: "This supplier already has an invoice recorded under that number.",
  },
  "PURCHASING.INVOICE_EXCEEDS_RECEIPT": {
    field: "lines",
    message:
      "A line bills more than the receipt still has unbilled — an earlier invoice may already cover it.",
  },
  "PURCHASING.GRN_LINE_NOT_INVOICEABLE": {
    field: "lines",
    message: "This receipt was reversed, or is itself a reversal, and cannot be billed.",
  },
  "PURCHASING.GOODS_RECEIPT_ALREADY_INVOICED": {
    field: "lines",
    message: "This receipt has already been invoiced.",
  },
  "PURCHASING.DUE_DATE_UNRESOLVABLE": {
    field: "dueDate",
    message: "Enter a due date: this supplier has no payment terms to work one out from.",
  },
};

/** A fresh form: every receipt line on the invoice at what is still unbilled and the receipt's cost, dated today. */
export function invoiceFormDefaults(
  lines: readonly InvoiceableLine[],
  timeZone: string | null,
): SupplierInvoiceFormValues {
  return {
    supplierInvoiceNo: "",
    invoiceDate: todayDateString(timeZone),
    dueDate: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: lines.map((line) => ({
      goodsReceiptLineId: line.id,
      quantity: trimDecimal(line.quantity),
      unitCost: trimDecimal(line.unitCost),
    })),
  };
}

const billed = (line: InvoiceLineValues) =>
  QUANTITY.test(line.quantity.trim()) && compareDecimals(line.quantity.trim(), "0", QUANTITY_SCALE) > 0;

/** What one row bills, exact; `null` when the row is not billed or not a number yet. */
export function invoiceLineAmount(line: InvoiceLineValues): string | null {
  return billed(line) && COST.test(line.unitCost.trim())
    ? lineTotal(line.quantity.trim(), line.unitCost.trim())
    : null;
}

/** The invoice total over the rows being billed (no tax: VAT is deferred). */
export function invoiceFormTotal(lines: readonly InvoiceLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) => invoiceLineAmount(line) ?? []),
    MONEY_SCALE,
  );
}

/** The request: the supplier comes from the receipt; only billed rows are sent. */
export function toRecordSupplierInvoiceRequest(
  values: SupplierInvoiceFormValues,
  receipt: { supplierId: string },
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordSupplierInvoiceRequest> {
  return {
    organizationId,
    supplierId: receipt.supplierId,
    supplierInvoiceNo: values.supplierInvoiceNo.trim(),
    invoiceDate: values.invoiceDate.trim(),
    dueDate: values.dueDate?.trim() || undefined,
    // The invoice form takes a due date; paying by a payment term (instalments) is a screen of its own.
    paymentTermId: undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.flatMap((line) =>
      billed(line)
        ? [
            {
              goodsReceiptLineId: line.goodsReceiptLineId,
              quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
              unitCost: formatDecimal(parseDecimal(line.unitCost.trim(), MONEY_SCALE), MONEY_SCALE),
              taxCodeId: undefined,
            },
          ]
        : [],
    ),
  };
}
