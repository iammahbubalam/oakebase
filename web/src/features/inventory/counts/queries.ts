import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toCountRow, type CountRow } from "./mappers";
import type { CountFilters } from "./schemas";

export function fetchCountsPage(organizationId: string, filters: CountFilters): FetchPage<CountRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/stock-counts", {
        params: { query: { organizationId, ...filters, cursor, limit } },
      }),
    );
    return { items: page.items.map(toCountRow), nextCursor: page.nextCursor };
  };
}
