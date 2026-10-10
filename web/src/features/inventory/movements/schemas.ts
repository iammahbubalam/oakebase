import * as z from "zod/mini";
import { ALL_REASONS } from "../adjustments/schemas";
import type { AdjustmentReasonCode } from "../adjustments/mappers";

const text = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of the movement ledger (rule D4): all optional, a malformed one reads as "not set". */
export const MOVEMENT_FILTERS = {
  warehouseId: text(),
  productId: text(),
  reasonCode: z.optional(z.enum(ALL_REASONS)),
  from: text(),
  to: text(),
};

export type MovementFilters = {
  warehouseId?: string;
  productId?: string;
  reasonCode?: AdjustmentReasonCode;
  from?: string;
  to?: string;
};
