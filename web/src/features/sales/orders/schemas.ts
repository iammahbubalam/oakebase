import * as z from "zod/mini";

export const SO_STATUSES = [
  "DRAFT",
  "CONFIRMED",
  "PARTIALLY_DELIVERED",
  "DELIVERED",
  "CLOSED",
  "CANCELLED",
] as const;

const text = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(64)));

/** The URL parameters of the sales orders list (rule D4). A malformed value reads as "not set". */
export const SALES_ORDER_FILTERS = {
  status: z.optional(z.enum(SO_STATUSES)),
  warehouseId: text(),
  customerId: text(),
  from: text(),
  to: text(),
};

export type SalesOrderFilters = {
  status?: (typeof SO_STATUSES)[number];
  warehouseId?: string;
  customerId?: string;
  from?: string;
  to?: string;
};
