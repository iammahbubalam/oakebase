import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetched } from "@/data/query/hydrate";
import { prefetchCursorList } from "@/data/query/cursor-list";
import { taxCodesKeys } from "./keys";
import { toTaxCodeRow } from "./mappers";

export async function loadTaxCodesScreen() {
  return prefetched((client) =>
    prefetchCursorList(client, taxCodesKeys.list(), async (cursor, limit) => {
      const page = await unwrap(serverApi.GET("/api/v1/tax-codes", { params: { query: { cursor, limit } } }));
      return { items: page.items.map(toTaxCodeRow), nextCursor: page.nextCursor };
    }),
  );
}
