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
  parseDecimal,
  trimDecimal,
} from "@/domain/decimal";
import type { components } from "@/generated/schema";

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const PAYMENT_FILTERS = {
  q: searchParam(),
  supplierId: idParam(),
  from: dateParam(),
  to: dateParam(),
};

type RecordSupplierPaymentRequest = components["schemas"]["RecordSupplierPaymentRequest"];

export const PAYMENT_METHODS = ["CASH", "BANK_TRANSFER", "MOBILE_BANKING", "CHEQUE"] as const;

const AMOUNT = /^[0-9]+(\.[0-9]{1,4})?$/;

/**
 * The payment form. `outstanding` is what the document still owes: a payment must be above zero and may
 * not exceed it (the backend's `ALLOCATION_EXCEEDS_REMAINING_BALANCE` is the same rule, checked against
 * the ledger).
 */
export function supplierPaymentFormSchema(outstanding: string) {
  return z
    .object({
      amount: z.string(),
      paymentMethod: z.enum(PAYMENT_METHODS),
      reference: optionalText(100),
      occurredAt: requiredText(50, "Enter when the payment was made."),
      memo: optionalText(500),
    })
    .check((ctx) => {
      const text = ctx.value.amount.trim();
      const fail = (message: string) =>
        ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["amount"] });
      if (!AMOUNT.test(text) || compareDecimals(text, "0", QUANTITY_SCALE) <= 0) {
        fail("Enter an amount above 0 (up to 4 decimals).");
      } else if (compareDecimals(text, outstanding, MONEY_SCALE) > 0) {
        fail(`At most ${trimDecimal(outstanding)} is still owed.`);
      }
    });
}

export type SupplierPaymentFormValues = z.infer<ReturnType<typeof supplierPaymentFormSchema>>;

export const PAYMENT_FORM_FIELDS = ["amount", "paymentMethod", "reference", "occurredAt", "memo"] as const;

export const PAYMENT_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierPaymentFormValues>> = {
  ...dateErrorFields<SupplierPaymentFormValues>("occurredAt"),
  "ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE": {
    field: "amount",
    message:
      "This is more than the document still owes — it may have been paid in the meantime. Reload to see the balance.",
  },
  "PURCHASING.PAID_DOCUMENT_NOT_FOUND": {
    field: "amount",
    message: "The document being paid was not found or is not available to you.",
  },
};

/** A fresh form: the whole outstanding amount, by bank transfer, now. */
export function paymentFormDefaults(outstanding: string, timeZone: string | null): SupplierPaymentFormValues {
  return {
    amount: trimDecimal(outstanding),
    paymentMethod: "BANK_TRANSFER",
    reference: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
  };
}

/** The request: supplier and the document come from the document being paid. */
export function toRecordSupplierPaymentRequest(
  values: SupplierPaymentFormValues,
  document: {
    type: "SUPPLIER_INVOICE" | "DIRECT_PURCHASE";
    id: string;
    supplierId: string;
  },
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordSupplierPaymentRequest> {
  return {
    organizationId,
    supplierId: document.supplierId,
    amount: formatDecimal(parseDecimal(values.amount.trim(), MONEY_SCALE), MONEY_SCALE),
    paymentMethod: values.paymentMethod,
    reference: values.reference?.trim() || undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    paidDocumentType: document.type,
    paidDocumentId: document.id,
    // This form pays the one bill it was opened from; settling several, or recording an advance, is a screen of its own.
    allocations: undefined,
  };
}
