import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { formatDecimal, parseDecimal, QUANTITY_SCALE, MONEY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

const filterText = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const DIRECT_PURCHASE_FILTERS = {
  supplierId: filterText(),
  warehouseId: filterText(),
  from: filterText(),
  to: filterText(),
};

type RecordDirectPurchaseRequest = components["schemas"]["RecordDirectPurchaseRequest"];

export const directPurchaseLineSchema = z.object({
  id: z.string(), // Client-side line ID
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
        "Enter valid unit cost.",
      ),
    ),
  batchNo: optionalText(100),
  manufacturedOn: optionalText(50),
  expiresOn: optionalText(50),
});

export const directPurchaseFormSchema = z.object({
  branchId: z.string().check(z.minLength(1, "Select branch.")),
  warehouseId: z.string().check(z.minLength(1, "Select receiving warehouse.")),
  supplierId: z.string().check(z.minLength(1, "Select supplier.")),
  occurredAt: requiredText(50, "Enter business date/time."),
  memo: optionalText(2000),
  lines: z.array(directPurchaseLineSchema),
});

export type DirectPurchaseFormValues = z.infer<typeof directPurchaseFormSchema>;

export const DIRECT_PURCHASE_FORM_FIELDS = [
  "branchId",
  "warehouseId",
  "supplierId",
  "occurredAt",
  "memo",
  "lines",
] as const;

export const DIRECT_PURCHASE_ERROR_FIELDS: Record<string, FieldErrorRule<DirectPurchaseFormValues>> = {
  "PURCHASING.DIRECT_PURCHASE_REQUIRES_ACTIVE_SUPPLIER": {
    field: "supplierId",
    message: "Direct purchase requires an active supplier.",
  },
  "INVENTORY.BATCH_REQUIRED": {
    field: "lines",
    message: "Batch number is required for batch-tracked products.",
  },
};

export function directPurchaseFormDefaults(
  branchId: string,
  warehouseId: string | undefined,
  supplierId: string | undefined,
  timeZone: string | null,
): DirectPurchaseFormValues {
  return {
    branchId,
    warehouseId: warehouseId ?? "",
    supplierId: supplierId ?? "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [],
  };
}

export function toRecordDirectPurchaseRequest(
  values: DirectPurchaseFormValues,
  organizationId: string,
  timeZone: string | null,
): EveryField<RecordDirectPurchaseRequest> {
  return {
    organizationId,
    branchId: values.branchId,
    warehouseId: values.warehouseId,
    supplierId: values.supplierId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((l) => ({
      productId: l.productId,
      uomId: l.uomId,
      quantity: formatDecimal(parseDecimal(l.quantity, QUANTITY_SCALE), QUANTITY_SCALE),
      unitCost: formatDecimal(parseDecimal(l.unitCost, MONEY_SCALE), MONEY_SCALE),
      batchNo: l.batchNo?.trim() || undefined,
      manufacturedOn: l.manufacturedOn?.trim() || undefined,
      expiresOn: l.expiresOn?.trim() || undefined,
    })),
  };
}
