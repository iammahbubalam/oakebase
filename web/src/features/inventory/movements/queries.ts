import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toMovementRow, type MovementRow, type AdjustmentReasonCode } from "./mappers";
import type { MovementFilters } from "./schemas";

export function fetchMovementsPage(
  organizationId: string,
  warehouseId: string,
  filters: MovementFilters,
): FetchPage<MovementRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/inventory/movements", {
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
    return {
      items: page.items.map(toMovementRow),
      nextCursor: page.nextCursor,
    };
  };
}
