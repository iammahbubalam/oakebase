import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toCustomerReceiptRow, type CustomerReceiptRow } from "./mappers";
import type { CustomerReceiptFilters } from "./schemas";

export function fetchCustomerReceiptsPage(
  organizationId: string,
  filters?: CustomerReceiptFilters,
): FetchPage<CustomerReceiptRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/customer-receipts", {
        params: { query: { organizationId, ...filters, cursor, limit } },
      }),
    );
    return { items: page.items.map(toCustomerReceiptRow), nextCursor: page.nextCursor };
  };
}
