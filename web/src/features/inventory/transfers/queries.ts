import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toTransferRow, type TransferRow } from "./mappers";
import type { TransferFilters } from "./schemas";

export function fetchTransfersPage(organizationId: string, filters: TransferFilters): FetchPage<TransferRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/stock-transfers", {
        params: { query: { organizationId, ...filters, cursor, limit } },
      }),
    );
    return { items: page.items.map(toTransferRow), nextCursor: page.nextCursor };
  };
}
