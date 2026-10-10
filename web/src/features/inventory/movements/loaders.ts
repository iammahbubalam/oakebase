import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { movementsKeys } from "./keys";
import { toMovementRow, type MovementRow } from "./mappers";
import type { MovementFilters } from "./schemas";

async function loadMovementsPage(
  organizationId: string,
  warehouseId: string,
  filters: MovementFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<MovementRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/inventory/movements", {
      params: {
        query: {
          warehouseId,
          productId: filters.productId,
          reasonCode: filters.reasonCode,
          from: filters.from,
          to: filters.to,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toMovementRow), nextCursor: page.nextCursor };
}

export async function loadMovementsScreen(
  organizationId: string,
  warehouseId: string,
  filters: MovementFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, movementsKeys.list(organizationId, warehouseId, filters), (cursor, limit) =>
      loadMovementsPage(organizationId, warehouseId, filters, cursor, limit),
    ),
  );
}
