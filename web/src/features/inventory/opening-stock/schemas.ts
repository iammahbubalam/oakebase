import * as z from "zod/mini";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { requiredText } from "@/data/forms/fields";
import { nowLocalInput } from "@/domain/datetime";
import { MONEY_SCALE, QUANTITY_SCALE, compareDecimals, lineTotal, sumDecimals } from "@/domain/decimal";
import { toAdjustStockRequest, type AdjustmentFormValues } from "../adjustments/schemas";

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;

/**
 * One product on the opening-stock sheet: what a place holds the day the books start. Unlike an adjustment, the cost is required —
 * it becomes the books' opening value of the stock, and a missing cost would open it at nothing.
 */
export const openingRowSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  /** For a batch-tracked product; "" otherwise. */
  batchId: z.string(),
  quantity: z
    .string()
    .check(
      z.refine(
        (v) => QUANTITY.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
        "Enter the quantity on hand (up to 6 decimals), above 0.",
      ),
    ),
  unitCost: z
    .string()
    .check(
      z.refine(
        (v) => COST.test(v.trim()),
        "Enter what one unit cost (up to 4 decimals). Use 0 if it was free.",
      ),
    ),
});
export type OpeningRowValues = z.infer<typeof openingRowSchema>;

export const openingStockSchema = z
  .object({
    locationId: z.string().check(z.minLength(1, "Choose the place.")),
    occurredAt: requiredText(50, "Enter the date the books start."),
    rows: z.array(openingRowSchema).check(z.minLength(1, "Add at least one product.")),
  })
  .check((ctx) => {
    const seen = new Set<string>();
    ctx.value.rows.forEach((row, index) => {
      const key = `${row.productId}|${row.batchId}`;
      if (row.productId && seen.has(key)) {
        ctx.issues.push({
          code: "custom",
          message: "This product (and batch) is already on the sheet.",
          input: ctx.value,
          path: ["rows", index, "productId"],
        });
      }
      seen.add(key);
    });
  });
export type OpeningStockValues = z.infer<typeof openingStockSchema>;

export const OPENING_STOCK_FIELDS = ["locationId", "occurredAt", "rows"] as const;

export const OPENING_STOCK_ERROR_FIELDS: Record<string, FieldErrorRule<OpeningStockValues>> = {
  ...dateErrorFields<OpeningStockValues>("occurredAt"),
  "INVENTORY.LOCATION_CANNOT_HOLD_STOCK": {
    field: "locationId",
    message: "This place is not set up to hold stock. Choose another, or ask its manager to switch it on.",
  },
  "INVENTORY.LOCATION_INACTIVE": {
    field: "locationId",
    message: "That place isn't available. Choose another.",
  },
  "INVENTORY.LOCATION_NOT_FOUND": {
    field: "locationId",
    message: "That place was not found, or is not available to you. Choose another.",
  },
};

export const EMPTY_OPENING_ROW: OpeningRowValues = { productId: "", batchId: "", quantity: "", unitCost: "" };

export function openingStockDefaults(timeZone: string | null, locationId = ""): OpeningStockValues {
  return { locationId, occurredAt: nowLocalInput(timeZone), rows: [{ ...EMPTY_OPENING_ROW }] };
}

/** One adjustment per row: stock in, reason "opening balance". The same request an adjustment form builds, so the rules are the same. */
export function toOpeningRequests(values: OpeningStockValues, timeZone: string | null) {
  return values.rows.map((row) => {
    const adjustment: AdjustmentFormValues = {
      locationId: values.locationId,
      productId: row.productId,
      batchId: row.batchId,
      direction: "INCREASE",
      quantity: row.quantity,
      unitCost: row.unitCost,
      reasonCode: "OPENING_BALANCE",
      reasonDetail: "",
      occurredAt: values.occurredAt,
    };
    return toAdjustStockRequest(adjustment, timeZone);
  });
}

/** What a row opens at, exact; `null` while the quantity or the cost is missing. */
export function openingRowValue(row: Pick<OpeningRowValues, "quantity" | "unitCost">): string | null {
  if (!QUANTITY.test(row.quantity.trim()) || !COST.test(row.unitCost.trim())) return null;
  return lineTotal(row.quantity.trim(), row.unitCost.trim());
}

/** The value the books will start with for this place: the sum of the rows that have a quantity and a cost. */
export function openingTotal(rows: readonly Pick<OpeningRowValues, "quantity" | "unitCost">[]): string {
  return sumDecimals(
    rows.flatMap((row) => openingRowValue(row) ?? []),
    MONEY_SCALE,
  );
}
