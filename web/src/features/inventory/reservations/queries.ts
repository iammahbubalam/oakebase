import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toReservationRow, type ReservationRow } from "./mappers";
import type { ReservationFilters } from "./schemas";

export function fetchReservationsPage(
  warehouseId: string,
  filters: ReservationFilters,
): FetchPage<ReservationRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/inventory/reservations", {
        params: {
          query: { warehouseId, productId: filters.productId, status: filters.status, cursor, limit },
        },
      }),
    );
    return { items: page.items.map(toReservationRow), nextCursor: page.nextCursor };
  };
}
