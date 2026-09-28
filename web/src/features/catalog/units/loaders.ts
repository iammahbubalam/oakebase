import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetched } from "@/data/query/hydrate";
import { prefetchCursorList } from "@/data/query/cursor-list";
import { unitsKeys } from "./keys";
import { toUnitRow } from "./mappers";

/** The units list's first page, prefetched under the list key. */
export async function loadUnitsScreen() {
  return prefetched((client) =>
    prefetchCursorList(client, unitsKeys.list(), async (cursor, limit) => {
      const page = await unwrap(serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit } } }));
      return { items: page.items.map(toUnitRow), nextCursor: page.nextCursor };
    }),
  );
}
