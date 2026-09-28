import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetched } from "@/data/query/hydrate";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { categoriesKeys } from "./keys";
import { toCategoryRow, type CategoryRow } from "./mappers";

async function loadCategoriesPage(
  organizationId: string,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<CategoryRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/categories", { params: { query: { organizationId, cursor, limit } } }),
  );
  return { items: page.items.map(toCategoryRow), nextCursor: page.nextCursor };
}

/** The categories list's first page, prefetched under the list key (no browser request for it). */
export async function loadCategoriesScreen(organizationId: string) {
  return prefetched((client) =>
    prefetchCursorList(client, categoriesKeys.list(organizationId), (cursor, limit) =>
      loadCategoriesPage(organizationId, cursor, limit),
    ),
  );
}
