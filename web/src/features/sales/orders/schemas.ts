import * as z from "zod/mini";

export const SO_STATUSES = [
  "DRAFT",
  "CONFIRMED",
  "PARTIALLY_DELIVERED",
  "DELIVERED",
  "CLOSED",
  "CANCELLED",
] as const;

export const salesOrderFiltersSchema = z.object({
  status: z.optional(z.enum(SO_STATUSES)),
  warehouseId: z.optional(z.string()),
  customerId: z.optional(z.string()),
  from: z.optional(z.string()),
  to: z.optional(z.string()),
});

export type SalesOrderFilters = z.infer<typeof salesOrderFiltersSchema>;
