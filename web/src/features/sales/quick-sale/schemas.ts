import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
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
import {
  EMPTY_SALES_LINE,
  salesOrderFormTotal,
  salesOrderLineSchema,
  type SalesOrderLineValues,
} from "../orders/schemas";

type QuickSaleRequest = components["schemas"]["QuickSaleRequest"];

export const CUSTOMER_MODES = ["EXISTING", "NEW"] as const;
export const PAY_MODES = ["FULL", "PART", "NONE"] as const;
export const PAYMENT_METHODS = ["CASH", "BANK_TRANSFER", "MOBILE_BANKING", "CHEQUE"] as const;
export const PRICE_CATEGORIES = ["RETAIL", "KHUCHRA", "BULK"] as const;

export const PAY_MODE_LABELS: Record<(typeof PAY_MODES)[number], string> = {
  FULL: "Paid in full now",
  PART: "Part paid now",
  NONE: "Not paid yet (on account)",
};

const AMOUNT = /^[0-9]+(\.[0-9]{1,4})?$/;

/**
 * A sale at the counter, as typed. Who bought it is either an existing customer or a new one (name and phone);
 * what was paid is nothing, everything, or a part. The rules that span fields live in the check below.
 */
export const quickSaleFormSchema = z
  .object({
    customerMode: z.enum(CUSTOMER_MODES),
    customerId: z.string(),
    newName: z.string(),
    newPhone: z.string(),
    newPriceCategory: z.enum(PRICE_CATEGORIES),
    warehouseId: z.string().check(z.minLength(1, "Choose the warehouse the goods are sold from.")),
    branchId: z.string().check(z.minLength(1, "Choose the branch.")),
    occurredAt: requiredText(50, "Enter the date and time of the sale."),
    memo: optionalText(500),
    lines: z.array(salesOrderLineSchema).check(z.minLength(1, "Add at least one product.")),
    payMode: z.enum(PAY_MODES),
    amountPaidNow: z.string(),
    paymentMethod: z.enum(PAYMENT_METHODS),
    reference: optionalText(100),
  })
  .check((ctx) => {
    const v = ctx.value;
    const fail = (path: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: v, path: [path] });
    if (v.customerMode === "EXISTING") {
      if (!v.customerId) fail("customerId", "Choose the customer.");
    } else {
      if (!v.newName.trim()) fail("newName", "Enter the customer's name.");
      if (!v.newPhone.trim()) fail("newPhone", "Enter the customer's phone number.");
    }
    if (v.payMode === "PART") {
      const text = v.amountPaidNow.trim();
      const total = salesOrderFormTotal(v.lines);
      if (!AMOUNT.test(text) || compareDecimals(text, "0", MONEY_SCALE) <= 0) {
        fail("amountPaidNow", "Enter the amount paid now (above 0, up to 4 decimals).");
      } else if (compareDecimals(text, total, MONEY_SCALE) > 0) {
        fail("amountPaidNow", `The sale is only ${trimDecimal(total)}.`);
      }
    }
  });

export type QuickSaleFormValues = z.infer<typeof quickSaleFormSchema>;

export const QUICK_SALE_FORM_FIELDS = [
  "customerId",
  "newName",
  "newPhone",
  "warehouseId",
  "branchId",
  "occurredAt",
  "memo",
  "lines",
  "amountPaidNow",
  "paymentMethod",
  "reference",
] as const;

export const QUICK_SALE_ERROR_FIELDS: Record<string, FieldErrorRule<QuickSaleFormValues>> = {
  "SALES.QUICK_SALE_CUSTOMER_REQUIRED": {
    field: "customerId",
    message: "Choose the customer or enter a new one.",
  },
  "SALES.QUICK_SALE_PAYMENT_METHOD_REQUIRED": { field: "paymentMethod", message: "Choose how it was paid." },
  "SALES.QUICK_SALE_NOTHING_TO_PAY": {
    field: "amountPaidNow",
    message: "The sale totals zero, so there is nothing to pay. Choose “Not paid yet”.",
  },
  "SALES.CUSTOMER_INACTIVE": {
    field: "customerId",
    message: "This customer is archived or no longer exists. Choose another.",
  },
  "SALES.WAREHOUSE_INACTIVE": {
    field: "warehouseId",
    message: "This warehouse is archived or no longer exists. Choose another.",
  },
  "SALES.BRANCH_INACTIVE": {
    field: "branchId",
    message: "This branch is archived or no longer exists. Choose another.",
  },
  "SALES.PRODUCT_INACTIVE": {
    field: "lines",
    message: "One of the products is archived or no longer exists. Remove it and try again.",
  },
  "SALES.PRICE_REQUIRED": { field: "lines", message: "A product has no price. Enter a price on that line." },
  "SALES.CREDIT_LIMIT_EXCEEDED": {
    field: "customerId",
    message:
      "This sale would take the customer past their credit limit. Take payment now or choose another customer.",
  },
  "INVENTORY.INSUFFICIENT_STOCK": {
    field: "lines",
    message: "There is not enough stock in this warehouse for one of the products.",
  },
};

export function quickSaleFormDefaults(
  defaults: { branchId: string; warehouseId: string },
  timeZone: string | null,
): QuickSaleFormValues {
  return {
    customerMode: "EXISTING",
    customerId: "",
    newName: "",
    newPhone: "",
    newPriceCategory: "RETAIL",
    warehouseId: defaults.warehouseId,
    branchId: defaults.branchId,
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [{ ...EMPTY_SALES_LINE }],
    payMode: "FULL",
    amountPaidNow: "",
    paymentMethod: "CASH",
    reference: "",
  };
}

/**
 * What the customer pays now, exact: the whole sale, the typed part, or nothing (`null`). A part that is not a valid
 * amount yet counts as nothing, so the live "Paid now" line never throws while the user is typing.
 */
export function amountPaidNow(
  payMode: (typeof PAY_MODES)[number],
  typed: string,
  lines: readonly SalesOrderLineValues[],
): string | null {
  if (payMode === "NONE") return null;
  if (payMode === "FULL") return salesOrderFormTotal(lines);
  const text = typed.trim();
  return AMOUNT.test(text) ? formatDecimal(parseDecimal(text, MONEY_SCALE), MONEY_SCALE) : null;
}

/**
 * The request. The buyer is either `customerId` or `newCustomer` (never both); every line carries the price on screen;
 * the payment is sent only when something is paid now.
 */
export function toQuickSaleRequest(
  values: QuickSaleFormValues,
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
): EveryField<QuickSaleRequest> {
  const paid = amountPaidNow(values.payMode, values.amountPaidNow, values.lines);
  const existing = values.customerMode === "EXISTING";
  return {
    organizationId,
    branchId: values.branchId,
    warehouseId: values.warehouseId,
    customerId: existing ? values.customerId : undefined,
    newCustomer: existing
      ? undefined
      : {
          name: values.newName.trim(),
          phone: values.newPhone.trim(),
          priceCategory: values.newPriceCategory,
        },
    sourceTemplateId: undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((line) => ({
      productId: line.productId,
      uomId: line.uomId || uomOf(line.productId),
      quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
      unitPrice: formatDecimal(parseDecimal(line.unitPrice.trim(), MONEY_SCALE), MONEY_SCALE),
    })),
    amountPaidNow: paid ?? undefined,
    paymentMethod: paid ? values.paymentMethod : undefined,
    reference: paid ? values.reference?.trim() || undefined : undefined,
  };
}
