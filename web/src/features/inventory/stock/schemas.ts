import * as z from "zod/mini";

const text = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of stock on hand (rule D4). `includeEmpty` is "true" or not set. */
export const STOCK_FILTERS = {
  warehouseId: text(),
  productId: text(),
  batchId: text(),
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
