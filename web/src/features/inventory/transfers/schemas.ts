import * as z from "zod/mini";
import { optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, toLocalInput } from "@/domain/datetime";
import { formatDecimal, parseDecimal, QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

type TransferStockRequest = components["schemas"]["TransferStockRequest"];

export const transferFormSchema = z
  .object({
    fromWarehouseId: z.string().check(z.minLength(1, "Select a source warehouse.")),
    toWarehouseId: z.string().check(z.minLength(1, "Select a destination warehouse.")),
    productId: z.string().check(z.minLength(1, "Select a product.")),
    batchId: optionalText(100),
    quantity: z
      .string()
      .check(
        z.refine(
          (v) =>
            /^[0-9]+(\.[0-9]{1,6})?$/.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
          "Enter a positive quantity greater than zero.",
        ),
      ),
    occurredAt: requiredText(50, "Enter when the stock moved."),
  })
  .check(
    z.refine((v) => v.fromWarehouseId !== v.toWarehouseId, {
      message: "Source and destination warehouses must be different.",
      path: ["toWarehouseId"],
    }),
  );

export type TransferFormValues = z.infer<typeof transferFormSchema>;

export const TRANSFER_FORM_FIELDS = [
  "fromWarehouseId",
  "toWarehouseId",
  "productId",
  "batchId",
  "quantity",
  "occurredAt",
] as const;

export const TRANSFER_ERROR_FIELDS: Record<string, FieldErrorRule<TransferFormValues>> = {
  "INVENTORY.BATCH_REQUIRED": {
    field: "batchId",
    message: "This product is batch-tracked. Select or create a batch.",
  },
  "INVENTORY.INSUFFICIENT_STOCK": {
    field: "quantity",
    message: "Insufficient stock available in this warehouse for this transfer.",
  },
};

export function transferFormDefaults(
  timeZone: string | null,
  defaultFromWarehouseId?: string,
  defaultToWarehouseId?: string,
  defaultProductId?: string,
): TransferFormValues {
  return {
    fromWarehouseId: defaultFromWarehouseId ?? "",
    toWarehouseId: defaultToWarehouseId ?? "",
    productId: defaultProductId ?? "",
    batchId: "",
    quantity: "",
    occurredAt: toLocalInput(new Date().toISOString(), timeZone ?? "UTC"),
  };
}

export function toTransferStockRequest(
  values: TransferFormValues,
  timeZone: string | null,
): EveryField<TransferStockRequest> {
  const cleanQty = values.quantity.trim();

  return {
    fromWarehouseId: values.fromWarehouseId,
    toWarehouseId: values.toWarehouseId,
    productId: values.productId,
    batchId: orNone(values.batchId),
    quantity: formatDecimal(parseDecimal(cleanQty, QUANTITY_SCALE), QUANTITY_SCALE),
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
  };
}
