import { z } from "zod";
import { optionalText } from "@/data/forms/fields";

export const stockFiltersSchema = z.object({
  warehouseId: z.string().optional(),
  productId: z.string().optional(),
  batchId: z.string().optional(),
  includeEmpty: z.preprocess((val) => val === "true", z.boolean().default(false)),
});

export type StockFilters = z.infer<typeof stockFiltersSchema>;
