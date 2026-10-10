import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { MONEY_SCALE, QUANTITY_SCALE, compareDecimals, formatDecimal, parseDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";

const filterText = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const PAYMENT_FILTERS = {
  supplierId: filterText(),
  branchId: filterText(),
  from: filterText(),
  to: filterText(),
};

type RecordSupplierPaymentRequest = components["schemas"]["RecordSupplierPaymentRequest"];

export const PAYMENT_METHODS = ["CASH", "BANK_TRANSFER", "MOBILE_BANKING", "CHEQUE"] as const;
export const PAID_DOCUMENT_TYPES = ["SUPPLIER_INVOICE", "DIRECT_PURCHASE"] as const;

export const supplierPaymentFormSchema = z.object({
  branchId: z.string().check(z.minLength(1, "Select branch.")),
  supplierId: z.string().check(z.minLength(1, "Select supplier.")),
  paidDocumentType: z.enum(PAID_DOCUMENT_TYPES),
  paidDocumentId: z.string().check(z.minLength(1, "Select document to pay.")),
  amount: z
    .string()
    .check(
      z.refine(
        (v) => /^[0-9]+(\.[0-9]{1,4})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
        "Enter a positive payment amount.",
      ),
    ),
  paymentMethod: z.enum(PAYMENT_METHODS),
  reference: optionalText(100),
  occurredAt: requiredText(50, "Enter business date/time."),
  memo: optionalText(2000),
});

export type SupplierPaymentFormValues = z.infer<typeof supplierPaymentFormSchema>;

export const PAYMENT_FORM_FIELDS = [
  "branchId",
  "supplierId",
  "paidDocumentType",
  "paidDocumentId",
  "amount",
  "paymentMethod",
  "reference",
  "occurredAt",
  "memo",
] as const;

export const PAYMENT_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierPaymentFormValues>> = {
  "ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE": {
    field: "amount",
    message: "Payment amount exceeds the remaining unallocated balance of this invoice.",
  },
  "PURCHASING.PAID_DOCUMENT_NOT_FOUND": {
    field: "paidDocumentId",
    message: "The selected document was not found or is not available to you.",
  },
};

export function paymentFormDefaults(
  branchId: string,
  supplierId: string | undefined,
  paidDocumentType: "SUPPLIER_INVOICE" | "DIRECT_PURCHASE" | undefined,
  paidDocumentId: string | undefined,
  suggestedAmount: string | undefined,
  timeZone: string | null,
): SupplierPaymentFormValues {
  return {
    branchId,
    supplierId: supplierId ?? "",
    paidDocumentType: paidDocumentType ?? "SUPPLIER_INVOICE",
    paidDocumentId: paidDocumentId ?? "",
    amount: suggestedAmount ?? "",
    paymentMethod: "BANK_TRANSFER",
    reference: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
  };
}

export function toRecordSupplierPaymentRequest(
  values: SupplierPaymentFormValues,
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordSupplierPaymentRequest> {
  return {
    organizationId,
    branchId: values.branchId,
    supplierId: values.supplierId,
    amount: formatDecimal(parseDecimal(values.amount, MONEY_SCALE), MONEY_SCALE),
    paymentMethod: values.paymentMethod,
    reference: values.reference?.trim() || undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    paidDocumentType: values.paidDocumentType,
    paidDocumentId: values.paidDocumentId,
  };
}
