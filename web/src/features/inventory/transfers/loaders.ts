import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { transfersKeys } from "./keys";
import { toTransferRow, type StockTransfer, type TransferRow } from "./mappers";
import type { TransferFilters } from "./schemas";

async function loadTransfersPage(
  organizationId: string,
  filters: TransferFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<TransferRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/stock-transfers", {
      params: { query: { organizationId, ...filters, cursor, limit } },
    }),
  );
  return { items: page.items.map(toTransferRow), nextCursor: page.nextCursor };
}

/** The transfers list's first page for these filters, prefetched under its key. */
export async function loadTransfersScreen(
  organizationId: string,
  filters: TransferFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, transfersKeys.list(organizationId, filters), (cursor, limit) =>
      loadTransfersPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One transfer; another organization's reads as not found here (rule F5). */
export async function loadTransfer(organizationId: string, id: string): Promise<StockTransfer> {
  const view = await unwrap(serverApi.GET("/api/v1/stock-transfers/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "INVENTORY.TRANSFER_NOT_FOUND", message: "Transfer not found" });
  }
  return view;
}
