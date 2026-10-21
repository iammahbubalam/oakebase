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

type RecordCustomerReceiptRequest = components["schemas"]["RecordCustomerReceiptRequest"];

/** The URL parameters of the customer receipts list (rule D4). A malformed value reads as "not set". */
export const CUSTOMER_RECEIPT_FILTERS = {
  q: searchParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  customerId: idParam(),
  from: dateParam(),
  to: dateParam(),
};

export type CustomerReceiptFilters = {
  locationId?: string;
  orgUnitId?: string;
  q?: string;
  customerId?: string;
  from?: string;
  to?: string;
};

export const RECEIPT_METHODS = ["CASH", "BANK_TRANSFER", "MOBILE_BANKING", "CHEQUE"] as const;

const AMOUNT = /^[0-9]+(\.[0-9]{1,4})?$/;

/**
 * The receipt form. `outstanding` is what the invoice still owes: an amount must be above zero and may not
 * exceed it (the backend's `ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE` is the same rule, against the ledger).
 */
export function customerReceiptFormSchema(outstanding: string) {
  return z
    .object({
      amount: z.string(),
      paymentMethod: z.enum(RECEIPT_METHODS),
      reference: optionalText(100),
      occurredAt: requiredText(50, "Enter when the money was received."),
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

export type CustomerReceiptFormValues = z.infer<ReturnType<typeof customerReceiptFormSchema>>;

export const CUSTOMER_RECEIPT_FORM_FIELDS = [
  "amount",
  "paymentMethod",
  "reference",
  "occurredAt",
  "memo",
] as const;

export const CUSTOMER_RECEIPT_ERROR_FIELDS: Record<string, FieldErrorRule<CustomerReceiptFormValues>> = {
  ...dateErrorFields<CustomerReceiptFormValues>("occurredAt"),
  "ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE": {
    field: "amount",
    message:
      "This is more than the invoice still owes — it may have been paid in the meantime. Reload to see the balance.",
  },
  "SALES.SALES_INVOICE_NOT_FOUND": {
    field: "amount",
    message: "The invoice being paid was not found or is not available to you.",
  },
};

/** A fresh form: the whole outstanding amount, by bank transfer, now. */
export function customerReceiptFormDefaults(
  outstanding: string,
  timeZone: string | null,
): CustomerReceiptFormValues {
  return {
    amount: trimDecimal(outstanding),
    paymentMethod: "BANK_TRANSFER",
    reference: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
  };
}

/** The request: customer, place and the invoice come from the invoice being paid. */
export function toRecordCustomerReceiptRequest(
  values: CustomerReceiptFormValues,
  invoice: { id: string; customerId: string; locationId: string },
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordCustomerReceiptRequest> {
  return {
    organizationId,
    locationId: invoice.locationId,
    customerId: invoice.customerId,
    amount: formatDecimal(parseDecimal(values.amount.trim(), MONEY_SCALE), MONEY_SCALE),
    paymentMethod: values.paymentMethod,
    reference: values.reference?.trim() || undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    paidDocumentType: "SALES_INVOICE",
    paidDocumentId: invoice.id,
    // This form pays the one invoice it was opened from; settling several, or recording an advance, is a screen of its own.
    allocations: undefined,
  };
}
