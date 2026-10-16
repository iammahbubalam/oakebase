import * as z from "zod/mini";
import type { EveryField } from "@/data/forms/fields";
import type { components } from "@/generated/schema";

type UpdateLocationSettingRequest = components["schemas"]["UpdateLocationSettingRequest"];

export const stockRulesFormSchema = z.object({ allowNegativeStock: z.boolean() });
export type StockRulesFormValues = z.infer<typeof stockRulesFormSchema>;
export const STOCK_RULES_FORM_FIELDS = ["allowNegativeStock"] as const;

export function toUpdateStockRulesRequest(
  values: StockRulesFormValues,
): EveryField<UpdateLocationSettingRequest> {
  return { allowNegativeStock: values.allowNegativeStock };
}
