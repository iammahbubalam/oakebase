import * as z from "zod/mini";
import { dateParam, idParam } from "@/lib/url/filter-fields";
import { ALL_REASONS } from "../adjustments/schemas";
import type { AdjustmentReasonCode } from "../adjustments/mappers";

/** The URL parameters of the movement ledger (rule D4): all optional, a malformed one reads as "not set". */
export const MOVEMENT_FILTERS = {
  warehouseId: idParam(),
  productId: idParam(),
  reasonCode: z.optional(z.enum(ALL_REASONS)),
  from: dateParam(),
  to: dateParam(),
};

export type MovementFilters = {
  warehouseId?: string;
  productId?: string;
  reasonCode?: AdjustmentReasonCode;
  from?: string;
  to?: string;
};
