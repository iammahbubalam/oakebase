import * as z from "zod/mini";
import { optionalText } from "@/data/forms/fields";

export const movementFiltersSchema = z.object({
  warehouseId: optionalText(50),
  productId: optionalText(50),
  reasonCode: optionalText(50),
  from: optionalText(50),
  to: optionalText(50),
});

export type MovementFilters = z.infer<typeof movementFiltersSchema>;
