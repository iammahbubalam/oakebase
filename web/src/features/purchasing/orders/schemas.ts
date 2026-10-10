import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import type { components } from "@/generated/schema";
import { PO_STATUS, type POStatus } from "./mappers";
import { QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";

type CreatePurchaseOrderRequest = components["schemas"]["CreatePurchaseOrderRequest"];

export const purchaseOrderLineSchema = z.object({
  id: z.string(), // Client-side temporary ID
  productId: z.string().check(z.minLength(1, "Select product.")),
  uomId: z.string().check(z.minLength(1, "Select UoM.")),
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
        "Enter valid cost.",
      ),
    ),
});

export const purchaseOrderFormSchema = z.object({
  branchId: z.string().check(z.minLength(1, "Select branch.")),
  supplierId: z.string().check(z.minLength(1, "Select supplier.")),
  occurredAt: requiredText(50, "Select date."),
  memo: optionalText(2000),
  lines: z.array(purchaseOrderLineSchema),
});

export type PurchaseOrderFormValues = z.infer<typeof purchaseOrderFormSchema>;

export const PO_FORM_FIELDS = ["branchId", "supplierId", "occurredAt", "memo", "lines"] as const;

export const PO_ERROR_FIELDS: Record<string, FieldErrorRule<PurchaseOrderFormValues>> = {
  "PURCHASING.PURCHASE_ORDER_NOT_DRAFT": {
    field: "branchId",
    message: "Purchase order is not in DRAFT status.",
  },
  "PURCHASING.VAT_REQUIRES_SUPPLIER_BIN": {
    field: "supplierId",
    message: "Supplier must have a BIN for tax-coded orders.",
  },
  "PRODUCT.CONVERSION_NOT_DEFINED": {
    field: "lines",
    message: "One or more products don't have valid unit conversions.",
  },
};

export function poFormDefaults(branchId: string, timeZone: string | null): PurchaseOrderFormValues {
  return {
    branchId,
    supplierId: "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [],
  };
}

export function toCreatePurchaseOrderRequest(
  values: PurchaseOrderFormValues,
  organizationId: string,
  timeZone: string | null,
): EveryField<CreatePurchaseOrderRequest> {
  return {
    organizationId,
    branchId: values.branchId,
    supplierId: values.supplierId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo || undefined,
    lines: values.lines.map((line) => ({
      productId: line.productId,
      uomId: line.uomId,
      quantity: line.quantity,
      unitCost: line.unitCost,
    })),
  };
}

const PO_STATUS_CODES = Object.keys(PO_STATUS) as [POStatus, ...POStatus[]];

/** The URL parameters of the purchase orders list (rule D4). */
export const PO_FILTERS = { status: z.optional(z.enum(PO_STATUS_CODES)) };
