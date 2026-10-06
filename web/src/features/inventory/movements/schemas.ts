import * as z from "zod/mini";
import { optionalText } from "@/data/forms/fields";

import { ALL_REASONS } from "../adjustments/schemas";

export const movementFiltersSchema = z.object({
  warehouseId: optionalText(50),
  productId: optionalText(50),
  reasonCode: z.string(),
  from: optionalText(50),
  to: optionalText(50),
});

export type MovementFilters = z.infer<typeof movementFiltersSchema>;
