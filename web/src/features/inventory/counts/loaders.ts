import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { countsKeys } from "./keys";
import { realBatchId, toCountRow, type CountRow, type StockCount } from "./mappers";
import type { CountFilters } from "./schemas";

async function loadCountsPage(
  organizationId: string,
  filters: CountFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<CountRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/stock-counts", {
      params: { query: { organizationId, ...filters, cursor, limit } },
    }),
  );
  return { items: page.items.map(toCountRow), nextCursor: page.nextCursor };
}

/** The counts list's first page for these filters, prefetched under its key. */
export async function loadCountsScreen(
  organizationId: string,
  filters: CountFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, countsKeys.list(organizationId, filters), (cursor, limit) =>
      loadCountsPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One count; another organization's reads as not found here (rule F5). */
export async function loadCount(organizationId: string, id: string): Promise<StockCount> {
  const view = await unwrap(serverApi.GET("/api/v1/stock-counts/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "INVENTORY.COUNT_NOT_FOUND", message: "Stock count not found" });
  }
  return view;
}

/**
 * Names for the batches on a sheet, by id (`BATCH-7` is the batch number the person knows). Read per product that has a batch on
 * the sheet, inactive ones included (a blocked batch can still have been counted). A product whose batches cannot be read simply
 * shows no batch name.
 */
export async function loadBatchLabels(count: StockCount): Promise<Map<string, string>> {
  const productIds = [...new Set(count.lines.filter((l) => realBatchId(l.batchId)).map((l) => l.productId))];
  const labels = new Map<string, string>();
  await Promise.all(
    productIds.map(async (productId) => {
      try {
        const page = await unwrap(
          serverApi.GET("/api/v1/inventory/batches", {
            params: { query: { productId, includeInactive: true, limit: 200 } },
          }),
        );
        for (const batch of page.items) labels.set(batch.id, batch.batchNo);
      } catch {
        /* no names for this product's batches */
      }
    }),
  );
  return labels;
}
