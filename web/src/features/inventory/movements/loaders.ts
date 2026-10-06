import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { movementsKeys } from "./keys";
import { toMovementRow, type MovementRow, type AdjustmentReasonCode } from "./mappers";
import type { MovementFilters } from "./schemas";

import { canReadInventory } from "./policies";
import { getSession } from "@/data/session/get-session";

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
          organizationId,
          warehouseId,
          productId: filters.productId,
          reasonCode: filters.reasonCode === "" ? undefined : (filters.reasonCode as AdjustmentReasonCode),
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
  const session = await getSession();
  if (session && !canReadInventory(session, organizationId)) {
    throw new Error("IDENTITY.NO_PERMISSION");
  }

  return prefetched((client) =>
    prefetchCursorList(
      client,
      movementsKeys.list(organizationId, warehouseId, filters),
      (cursor, limit) => loadMovementsPage(organizationId, warehouseId, filters, cursor, limit),
    ),
  );
}
