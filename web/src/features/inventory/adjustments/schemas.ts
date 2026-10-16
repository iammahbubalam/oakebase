import * as z from "zod/mini";
import { optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, toLocalInput } from "@/domain/datetime";
import { formatDecimal, parseDecimal, MONEY_SCALE, QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import { DECREASE_REASONS, INCREASE_REASONS, type AdjustmentReasonCode } from "./mappers";

type AdjustStockRequest = components["schemas"]["AdjustStockRequest"];

export const ALL_REASONS = [
  "OPENING_BALANCE",
  "CUSTOMER_RETURN",
  "RECOUNT",
  "WASTAGE",
  "DAMAGE",
  "PROCESS_LOSS",
  "EXPIRY",
  "THEFT",
  "TRANSIT_LOSS",
  "OTHER",
] as const;

export const adjustmentFormSchema = z
  .object({
    locationId: z.string().check(z.minLength(1, "Select a place.")),
    productId: z.string().check(z.minLength(1, "Select a product.")),
    batchId: optionalText(100),
    direction: z.enum(["INCREASE", "DECREASE"] as const),
    quantity: z
      .string()
      .check(
        z.refine(
          (v) =>
            /^[0-9]+(\.[0-9]{1,6})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
          "Enter a positive quantity greater than zero.",
        ),
      ),
    unitCost: z
      .string()
      .check(
        z.refine(
          (v) =>
            v.trim() === "" ||
            (/^[0-9]+(\.[0-9]{1,4})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) >= 0),
          "Enter a valid unit cost (0 or more).",
        ),
      ),
    reasonCode: z.enum(ALL_REASONS),
    reasonDetail: optionalText(500),
    occurredAt: requiredText(50, "Enter when the stock changed."),
  })
  .check(
    z.refine((v) => {
      if (v.direction === "INCREASE") {
        return INCREASE_REASONS.includes(v.reasonCode as AdjustmentReasonCode);
      }
      return DECREASE_REASONS.includes(v.reasonCode as AdjustmentReasonCode);
    }, "Selected reason is not valid for this adjustment direction."),
  );

export type AdjustmentFormValues = z.infer<typeof adjustmentFormSchema>;

export const ADJUSTMENT_FORM_FIELDS = [
  "locationId",
  "productId",
  "batchId",
  "direction",
  "quantity",
  "unitCost",
  "reasonCode",
  "reasonDetail",
  "occurredAt",
] as const;

export const ADJUSTMENT_ERROR_FIELDS: Record<string, FieldErrorRule<AdjustmentFormValues>> = {
  ...dateErrorFields<AdjustmentFormValues>("occurredAt"),
  "INVENTORY.BATCH_REQUIRED": {
    field: "batchId",
    message: "This product is batch-tracked. Select or create a batch.",
  },
  "INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION": {
    field: "reasonCode",
    message: "Selected reason is not valid for this adjustment direction.",
  },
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
  "INVENTORY.INSUFFICIENT_STOCK": {
    field: "quantity",
    message: "Insufficient stock available at this place for this adjustment.",
  },
};

export function adjustmentFormDefaults(
  timeZone: string | null,
  defaultLocationId?: string,
  defaultProductId?: string,
): AdjustmentFormValues {
  return {
    locationId: defaultLocationId ?? "",
    productId: defaultProductId ?? "",
    batchId: "",
    direction: "INCREASE",
    quantity: "",
    unitCost: "",
    reasonCode: "OPENING_BALANCE",
    reasonDetail: "",
    occurredAt: toLocalInput(new Date().toISOString(), timeZone ?? "UTC"),
  };
}

export function toAdjustStockRequest(
  values: AdjustmentFormValues,
  timeZone: string | null,
): EveryField<AdjustStockRequest> {
  const cleanQty = values.quantity.trim();
  const signedQty = values.direction === "DECREASE" ? `-${cleanQty}` : cleanQty;

  const cost = values.unitCost.trim();
  const formattedCost = cost ? formatDecimal(parseDecimal(cost, MONEY_SCALE), MONEY_SCALE) : "0.0000";

  return {
    locationId: values.locationId,
    productId: values.productId,
    batchId: orNone(values.batchId),
    quantity: formatDecimal(parseDecimal(signedQty, QUANTITY_SCALE), QUANTITY_SCALE),
    unitCost: formattedCost,
    reasonCode: values.reasonCode as AdjustmentReasonCode,
    reasonDetail: orNone(values.reasonDetail),
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
  };
}
