import * as z from "zod/mini";
import { idParam } from "@/lib/url/filter-fields";

export const RESERVATION_STATUSES = ["ACTIVE", "CONSUMED", "RELEASED", "EXPIRED"] as const;

/** The URL parameters of the reservations list (rule D4): a malformed value reads as "not set". */
export const RESERVATION_FILTERS = {
  warehouseId: idParam(),
  productId: idParam(),
  status: z.optional(z.enum(RESERVATION_STATUSES)),
};

export type ReservationFilters = {
  warehouseId?: string;
  productId?: string;
  status?: (typeof RESERVATION_STATUSES)[number];
};
