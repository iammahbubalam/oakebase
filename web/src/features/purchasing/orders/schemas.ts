import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import type { components } from "@/generated/schema";
import { PO_STATUS, type POStatus } from "./mappers";
import {
  MONEY_SCALE,
  QUANTITY_SCALE,
  compareDecimals,
  formatDecimal,
  lineTotal,
  parseDecimal,
  sumDecimals,
} from "@/domain/decimal";

type CreatePurchaseOrderRequest = components["schemas"]["CreatePurchaseOrderRequest"];

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;

/** One product line as the user types it (every input is text). The unit is the product's base unit. */
export const purchaseOrderLineSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  /** The unit when it is not the product's base unit (a case, a box); "" means the base unit. */
  uomId: z.string(),
  quantity: z
    .string()
    .check(
      z.refine(
        (v) => QUANTITY.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
        "Enter a quantity above 0 (up to 6 decimals).",
      ),
    ),
  unitCost: z
    .string()
    .check(
      z.refine(
        (v) => COST.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) >= 0,
        "Enter the cost per unit (up to 4 decimals).",
      ),
    ),
});

export type PurchaseOrderLineValues = z.infer<typeof purchaseOrderLineSchema>;

export const purchaseOrderFormSchema = z.object({
  branchId: z.string().check(z.minLength(1, "Choose the branch.")),
  supplierId: z.string().check(z.minLength(1, "Choose the supplier.")),
  occurredAt: requiredText(50, "Enter the order date and time."),
  memo: optionalText(500),
  lines: z.array(purchaseOrderLineSchema).check(z.minLength(1, "Add at least one product.")),
});

export type PurchaseOrderFormValues = z.infer<typeof purchaseOrderFormSchema>;

export const PO_FORM_FIELDS = ["branchId", "supplierId", "occurredAt", "memo", "lines"] as const;

export const PO_ERROR_FIELDS: Record<string, FieldErrorRule<PurchaseOrderFormValues>> = {
  "PURCHASING.SUPPLIER_INACTIVE": {
    field: "supplierId",
    message: "This supplier is archived or no longer exists. Choose another.",
  },
  "PURCHASING.BRANCH_INACTIVE": {
    field: "branchId",
    message: "This branch is archived or no longer exists. Choose another.",
  },
  "PURCHASING.PRODUCT_INACTIVE": {
    field: "lines",
    message: "One of the products is archived or no longer exists. Remove it and try again.",
  },
  "PRODUCT.CONVERSION_NOT_DEFINED": {
    field: "lines",
    message: "A product has no conversion to the unit on this line.",
  },
};

export const EMPTY_PO_LINE: PurchaseOrderLineValues = {
  productId: "",
  uomId: "",
  quantity: "",
  unitCost: "",
};

export function poFormDefaults(
  branchId: string,
  timeZone: string | null,
  supplierId = "",
): PurchaseOrderFormValues {
  return {
    branchId,
    supplierId,
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [{ ...EMPTY_PO_LINE }],
  };
}

/** What one line is worth, exact; `null` while quantity or cost is not a valid number yet. */
export function purchaseOrderLineAmount(
  line: Pick<PurchaseOrderLineValues, "quantity" | "unitCost">,
): string | null {
  if (!QUANTITY.test(line.quantity.trim()) || !COST.test(line.unitCost.trim())) return null;
  return lineTotal(line.quantity.trim(), line.unitCost.trim());
}

/** The order's total over the lines that have a valid amount so far. */
export function purchaseOrderFormTotal(lines: readonly PurchaseOrderLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) => purchaseOrderLineAmount(line) ?? []),
    MONEY_SCALE,
  );
}

/**
 * The request body. Each line's unit is the one chosen, else its product's base unit (`uomOf`); quantities and costs are sent
 * at the backend's scale (6 and 4 decimals).
 */
export function toCreatePurchaseOrderRequest(
  values: PurchaseOrderFormValues,
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
): EveryField<CreatePurchaseOrderRequest> {
  return {
    organizationId,
    branchId: values.branchId,
    supplierId: values.supplierId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((line) => ({
      productId: line.productId,
      uomId: line.uomId || uomOf(line.productId),
      quantity: formatDecimal(parseDecimal(line.quantity, QUANTITY_SCALE), QUANTITY_SCALE),
      unitCost: formatDecimal(parseDecimal(line.unitCost, MONEY_SCALE), MONEY_SCALE),
      taxCodeId: undefined,
    })),
  };
}

const PO_STATUS_CODES = Object.keys(PO_STATUS) as [POStatus, ...POStatus[]];

/** The URL parameters of the purchase orders list (rule D4). */
export const PO_FILTERS = { status: z.optional(z.enum(PO_STATUS_CODES)) };
