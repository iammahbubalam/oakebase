import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput, todayDateString } from "@/domain/datetime";
import type { components } from "@/generated/schema";
import { QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";

const filterText = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const INVOICE_FILTERS = {
  supplierId: filterText(),
  branchId: filterText(),
  from: filterText(),
  to: filterText(),
};

type RecordSupplierInvoiceRequest = components["schemas"]["RecordSupplierInvoiceRequest"];

export const supplierInvoiceLineSchema = z.object({
  goodsReceiptLineId: z.string().check(z.minLength(1, "Select goods receipt line.")),
  quantity: z
    .string()
    .check(
      z.refine(
        (v) => /^[0-9]+(\.[0-9]{1,6})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
        "Enter positive quantity.",
      ),
    ),
  unitCost: z
    .string()
    .check(
      z.refine(
        (v) =>
          /^[0-9]+(\.[0-9]{1,4})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) >= 0,
        "Enter valid unit cost.",
      ),
    ),
  taxCodeId: optionalText(100),
});

export const supplierInvoiceFormSchema = z.object({
  branchId: z.string().check(z.minLength(1, "Select branch.")),
  supplierId: z.string().check(z.minLength(1, "Select supplier.")),
  supplierInvoiceNo: requiredText(100, "Enter supplier's invoice number."),
  invoiceDate: requiredText(50, "Enter invoice date."),
  dueDate: optionalText(50),
  occurredAt: requiredText(50, "Enter business date/time."),
  memo: optionalText(2000),
  lines: z.array(supplierInvoiceLineSchema),
});

export type SupplierInvoiceFormValues = z.infer<typeof supplierInvoiceFormSchema>;

export const INVOICE_FORM_FIELDS = [
  "branchId",
  "supplierId",
  "supplierInvoiceNo",
  "invoiceDate",
  "dueDate",
  "occurredAt",
  "memo",
  "lines",
] as const;

export const INVOICE_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierInvoiceFormValues>> = {
  "PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO": {
    field: "supplierInvoiceNo",
    message: "This supplier invoice number has already been recorded for this supplier.",
  },
  "PURCHASING.INVOICE_EXCEEDS_RECEIPT": {
    field: "lines",
    message: "Invoiced quantity exceeds remaining unbilled quantity on the receipt.",
  },
  "PURCHASING.INVOICE_COST_MISMATCH": {
    field: "lines",
    message: "Invoice unit cost differs significantly from the purchase order.",
  },
  "PURCHASING.DUE_DATE_UNRESOLVABLE": {
    field: "dueDate",
    message: "Due date cannot be resolved. Please specify an explicit due date.",
  },
};

export function invoiceFormDefaults(
  branchId: string,
  supplierId: string | undefined,
  timeZone: string | null,
): SupplierInvoiceFormValues {
  const today = todayDateString(timeZone);
  return {
    branchId,
    supplierId: supplierId ?? "",
    supplierInvoiceNo: "",
    invoiceDate: today,
    dueDate: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [],
  };
}

export function toRecordSupplierInvoiceRequest(
  values: SupplierInvoiceFormValues,
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordSupplierInvoiceRequest> {
  return {
    organizationId,
    branchId: values.branchId,
    supplierId: values.supplierId,
    supplierInvoiceNo: values.supplierInvoiceNo.trim(),
    invoiceDate: values.invoiceDate.trim(),
    dueDate: values.dueDate?.trim() || undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((l) => ({
      goodsReceiptLineId: l.goodsReceiptLineId,
      quantity: l.quantity.trim(),
      unitCost: l.unitCost.trim(),
      taxCodeId: l.taxCodeId?.trim() || undefined,
    })),
  };
}
