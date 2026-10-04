import * as z from "zod/mini";
import { codeField, requiredText } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { WAREHOUSE_TYPES, type WarehouseType } from "./mappers";

const TYPES = Object.keys(WAREHOUSE_TYPES) as [WarehouseType, ...WarehouseType[]];

/** Mirrors `CreateWarehouseRequest`: code, name ≤ 200, a type, whether stock may go negative. */
export const warehouseFormSchema = z.object({
  code: codeField(),
  name: requiredText(200, "Enter a name."),
  type: z.enum(TYPES),
  allowNegativeStock: z.boolean(),
});

export type WarehouseFormValues = z.infer<typeof warehouseFormSchema>;

export const WAREHOUSE_FORM_FIELDS = ["code", "name", "type", "allowNegativeStock"] as const;

export const WAREHOUSE_ERROR_FIELDS: Record<string, FieldErrorRule<WarehouseFormValues>> = {
  "WAREHOUSE.CODE_TAKEN": {
    field: "code",
    message: "Another warehouse in this organization already uses this code.",
  },
};
