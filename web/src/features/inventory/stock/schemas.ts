import * as z from "zod/mini";
import { idParam } from "@/lib/url/filter-fields";

/** The URL parameters of stock on hand (rule D4). `includeEmpty` is "true" or not set. */
export const STOCK_FILTERS = {
  warehouseId: idParam(),
  productId: idParam(),
  batchId: idParam(),
  includeEmpty: z.optional(z.enum(["true"])),
};

export type StockFilters = {
  warehouseId?: string;
  productId?: string;
  batchId?: string;
  includeEmpty: boolean;
};

/** The parsed URL as the screen uses it: `includeEmpty` becomes a real boolean. */
export function toStockFilters(parsed: {
  warehouseId?: string;
  productId?: string;
  batchId?: string;
  includeEmpty?: "true";
}): StockFilters {
  return { ...parsed, includeEmpty: parsed.includeEmpty === "true" };
}
