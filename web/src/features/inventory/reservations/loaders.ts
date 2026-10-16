import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { reservationsKeys } from "./keys";
import { toReservationRow, type ReservationRow } from "./mappers";
import type { ReservationFilters } from "./schemas";

async function loadReservationsPage(
  locationId: string,
  filters: ReservationFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<ReservationRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/inventory/reservations", {
      params: {
        query: { locationId, productId: filters.productId, status: filters.status, cursor, limit },
      },
    }),
  );
  return { items: page.items.map(toReservationRow), nextCursor: page.nextCursor };
}

/** The reservations list's first page for one place, prefetched under its key. */
export async function loadReservationsScreen(
  organizationId: string,
  locationId: string,
  filters: ReservationFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, reservationsKeys.list(organizationId, locationId, filters), (cursor, limit) =>
      loadReservationsPage(locationId, filters, cursor, limit),
    ),
  );
}
