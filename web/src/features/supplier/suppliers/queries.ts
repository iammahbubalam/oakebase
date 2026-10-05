import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSupplierRow, type SupplierRow } from "./mappers";
import type { SupplierFilters } from "./schemas";

export function fetchSuppliersPage(organizationId: string, filters: SupplierFilters): FetchPage<SupplierRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/suppliers", {
        params: { query: { organizationId, q: filters.q, cursor, limit } },
      }),
    );
    return { items: page.items.map(toSupplierRow), nextCursor: page.nextCursor };
  };
}
