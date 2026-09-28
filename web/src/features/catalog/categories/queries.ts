import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toCategoryRow, type CategoryRow } from "./mappers";

/** One page of categories from the browser, mapped exactly like the server's. */
export function fetchCategoriesPage(organizationId: string): FetchPage<CategoryRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/categories", { params: { query: { organizationId, cursor, limit } } }),
    );
    return { items: page.items.map(toCategoryRow), nextCursor: page.nextCursor };
  };
}
